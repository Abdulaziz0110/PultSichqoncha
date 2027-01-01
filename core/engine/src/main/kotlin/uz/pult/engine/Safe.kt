package uz.pult.engine

import java.io.EOFException
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Key agreement X25519 (RFC 7748). Android offers it only since version 13, so it is calculated here. */
object Curve25519 {
    private val P: BigInteger = BigInteger.ONE.shiftLeft(255) - BigInteger.valueOf(19)
    private val A24: BigInteger = BigInteger.valueOf(121665)
    private val random = SecureRandom()
    private val base = ByteArray(32).also { it[0] = 9 }

    class Pair(val private: ByteArray, val public: ByteArray)

    fun newPair(): Pair {
        val private = ByteArray(32).also { random.nextBytes(it) }
        return Pair(private, agree(private, base))
    }

    fun publicOf(private: ByteArray): ByteArray = agree(private, base)

    fun agree(private: ByteArray, public: ByteArray): ByteArray {
        val k = private.copyOf()
        k[0] = (k[0].toInt() and 248).toByte()
        k[31] = ((k[31].toInt() and 127) or 64).toByte()
        val scalar = number(k)
        val x1 = number(public.copyOf().also { it[31] = (it[31].toInt() and 127).toByte() }).mod(P)
        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = x1
        var z3 = BigInteger.ONE
        var swapped = false
        for (t in 254 downTo 0) {
            val bit = scalar.testBit(t)
            if (bit != swapped) {
                x2 = x3.also { x3 = x2 }
                z2 = z3.also { z3 = z2 }
            }
            swapped = bit
            val a = (x2 + z2).mod(P)
            val b = (x2 - z2).mod(P)
            val aa = (a * a).mod(P)
            val bb = (b * b).mod(P)
            val e = (aa - bb).mod(P)
            val da = ((x3 - z3) * a).mod(P)
            val cb = ((x3 + z3) * b).mod(P)
            x3 = (da + cb).pow(2).mod(P)
            z3 = (x1 * (da - cb).pow(2)).mod(P)
            x2 = (aa * bb).mod(P)
            z2 = (e * (aa + A24 * e)).mod(P)
        }
        if (swapped) {
            x2 = x3
            z2 = z3
        }
        val result = (x2 * z2.modPow(P - BigInteger.valueOf(2), P)).mod(P).toByteArray()
        // Big-endian with a possible sign byte in front becomes 32 bytes little-endian.
        return ByteArray(32) { i -> if (i < result.size) result[result.size - 1 - i] else 0 }
    }

    private fun number(littleEndian: ByteArray): BigInteger = BigInteger(1, ByteArray(littleEndian.size) { littleEndian[littleEndian.size - 1 - it] })
}

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }

/** Null when [text] is not an even number of hexadecimal digits. */
fun hexBytes(text: String): ByteArray? {
    if (text.length % 2 != 0) return null
    return ByteArray(text.length / 2) { (text.substring(it * 2, it * 2 + 2).toIntOrNull(16) ?: return null).toByte() }
}

internal fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray =
    Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

/** One direction of a closed link (must match pult_safe.py): every piece gets the next number. */
class SafeBox(key: ByteArray, prefix: ByteArray) {
    private val key = SecretKeySpec(key, "AES")
    private val prefix = prefix.copyOf()
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    private var count = 0L

    private fun next(mode: Int): Cipher {
        val nonce = ByteArray(12)
        prefix.copyInto(nonce)
        for (i in 0 until 8) nonce[4 + i] = (count ushr (56 - 8 * i)).toByte()
        count++
        cipher.init(mode, key, GCMParameterSpec(TAG * 8, nonce))
        return cipher
    }

    /** Length and closed text, ready for the wire. */
    fun close(data: ByteArray, size: Int = data.size): ByteArray {
        val closed = next(Cipher.ENCRYPT_MODE).doFinal(data, 0, size)
        val out = ByteArray(4 + closed.size)
        for (i in 0 until 4) out[i] = (closed.size ushr (24 - 8 * i)).toByte()
        closed.copyInto(out, 4)
        return out
    }

    /** Throws [IOException] when the piece was changed on the way. */
    fun open(closed: ByteArray): ByteArray = try {
        next(Cipher.DECRYPT_MODE).doFinal(closed)
    } catch (e: GeneralSecurityException) {
        throw IOException("Changed on the way", e)
    }

    companion object {
        const val TAG = 16
        const val MAX_PIECE = 16 * 1024 * 1024

        /** Reads one closed piece; null at the end of the stream. */
        @Throws(IOException::class)
        fun read(input: InputStream, limit: Int = MAX_PIECE): ByteArray? {
            val head = ByteArray(4)
            if (!fill(input, head)) return null
            var size = 0
            for (b in head) size = (size shl 8) or (b.toInt() and 0xFF)
            if (size < TAG || size > limit) throw IOException("Wrong length")
            val data = ByteArray(size)
            if (!fill(input, data)) throw EOFException()
            return data
        }

        private fun fill(input: InputStream, data: ByteArray): Boolean {
            var at = 0
            while (at < data.size) {
                val n = input.read(data, at, data.size - at)
                if (n < 0) {
                    if (at == 0) return false
                    throw EOFException()
                }
                at += n
            }
            return true
        }
    }
}

/** What the phone and the computer calculate from their key pairs (must match pult_safe.py). */
class SafeKeys(private: ByteArray, pcPublic: ByteArray, phonePublic: ByteArray, pc: Boolean) {
    val incoming: SafeBox
    val outgoing: SafeBox
    private val binding: String

    /** Only for tests: the key of the direction from the phone to the computer. */
    internal val phoneKey: ByteArray

    init {
        val shared = Curve25519.agree(private, if (pc) phonePublic else pcPublic)
        if (shared.all { it.toInt() == 0 }) throw IOException("Empty key")
        val seed = MessageDigest.getInstance("SHA-256").digest("PULT4".toByteArray() + pcPublic + phonePublic)
        val root = hmacSha256(seed, shared)
        val material = expand(root, "pult-4 keys", 72)
        phoneKey = material.copyOfRange(0, 32)
        val phone = SafeBox(phoneKey, material.copyOfRange(64, 68))
        val computer = SafeBox(material.copyOfRange(32, 64), material.copyOfRange(68, 72))
        incoming = if (pc) phone else computer
        outgoing = if (pc) computer else phone
        binding = expand(root, "pult-4 auth", 32).toHex()
    }

    /** Shows that this side knows [secret] without telling it; useless in any other connection. */
    fun proof(secret: String, role: String): String = hmacSha256(secret.toByteArray(Charsets.UTF_8), (role + binding).toByteArray()).toHex()

    fun proves(secret: String, role: String, text: String): Boolean = NetProtocol.sameText(proof(secret, role), text)

    private companion object {
        fun expand(key: ByteArray, label: String, size: Int): ByteArray {
            var out = ByteArray(0)
            var block = ByteArray(0)
            var number = 1
            while (out.size < size) {
                block = hmacSha256(key, block + label.toByteArray() + byteArrayOf(number.toByte()))
                out += block
                number++
            }
            return out.copyOf(size)
        }
    }
}

/** Files between the phone and the PC program travel over HTTP, closed with a key that came over the closed link. */
object SafeFile {
    const val CHUNK = 256 * 1024
    private val random = SecureRandom()

    fun newKey(): String = ByteArray(32).also { random.nextBytes(it) }.toHex()

    private fun box(key: String): SafeBox = SafeBox(hexBytes(key)?.takeIf { it.size == 32 } ?: throw IOException("Wrong key"), "file".toByteArray())

    /** Length of a file of [size] bytes after closing: an empty last piece marks the end. */
    fun sealedSize(size: Long): Long = size + ((size + CHUNK - 1) / CHUNK + 1) * (4 + SafeBox.TAG)

    /** Key of one file of a batch. */
    fun keyOf(batch: String, number: String): String = hmacSha256(hexBytes(batch) ?: throw IOException("Wrong key"), number.toByteArray()).toHex()

    /** Everything written here goes closed into [output]; [Writer.finish] writes the mark of the end. */
    fun writer(output: OutputStream, key: String): Writer = Writer(output, box(key))

    class Writer internal constructor(output: OutputStream, private val box: SafeBox) : FilterOutputStream(output) {
        private val buffer = ByteArray(CHUNK)
        private var filled = 0

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            var from = off
            var left = len
            while (left > 0) {
                val n = minOf(left, CHUNK - filled)
                b.copyInto(buffer, filled, from, from + n)
                filled += n
                from += n
                left -= n
                if (filled == CHUNK) put()
            }
        }

        private fun put() {
            out.write(box.close(buffer, filled))
            filled = 0
        }

        fun finish() {
            if (filled > 0) put()
            out.write(box.close(ByteArray(0)))
            out.flush()
        }
    }

    /** The open content of a closed file; ends with an error when the file is cut or changed. */
    fun reader(input: InputStream, key: String): InputStream = Reader(input, box(key))

    private class Reader(private val input: InputStream, private val box: SafeBox) : InputStream() {
        private var piece = ByteArray(0)
        private var at = 0
        private var ended = false

        private fun more(): Boolean {
            while (at >= piece.size) {
                if (ended) return false
                piece = box.open(SafeBox.read(input, CHUNK + SafeBox.TAG) ?: throw EOFException())
                at = 0
                if (piece.isEmpty()) ended = true
            }
            return true
        }

        override fun read(): Int = if (more()) piece[at++].toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!more()) return -1
            val n = minOf(len, piece.size - at)
            piece.copyInto(b, off, at, at + n)
            at += n
            return n
        }

        override fun close() = input.close()
    }
}
