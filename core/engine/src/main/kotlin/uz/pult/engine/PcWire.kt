package uz.pult.engine

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** One message from the PC program: a line of the protocol, or a picture of its screen. */
sealed interface PcPiece {
    data class Line(val text: String) : PcPiece
    class Picture(val width: Int, val height: Int, val jpeg: ByteArray) : PcPiece
}

/** The network link to a PC program: open lines first, closed pieces after both sides exchanged keys (version 4). */
class PcWire(input: InputStream, private val output: OutputStream) {
    private val input = BufferedInputStream(input, 64 * 1024)
    private var incoming: SafeBox? = null
    private var outgoing: SafeBox? = null

    val sealed: Boolean get() = outgoing != null

    fun seal(keys: SafeKeys) {
        incoming = keys.incoming
        outgoing = keys.outgoing
    }

    /** Null when the link was closed. */
    @Throws(IOException::class)
    fun read(): PcPiece? {
        val box = incoming ?: return openLine()?.let { PcPiece.Line(it) }
        while (true) {
            val data = box.open(SafeBox.read(input) ?: return null)
            when (data.firstOrNull()?.toInt()) {
                LINE -> return PcPiece.Line(String(data, 1, data.size - 1, Charsets.UTF_8))
                PICTURE -> if (data.size > 5) return PcPiece.Picture(short(data, 1), short(data, 3), data.copyOfRange(5, data.size))
                // Later versions may send more.
                else -> continue
            }
        }
    }

    /** The next line, without looking at pictures: for the handshake. */
    @Throws(IOException::class)
    fun readLine(): String? {
        while (true) {
            when (val piece = read() ?: return null) {
                is PcPiece.Line -> return piece.text
                is PcPiece.Picture -> continue
            }
        }
    }

    private fun openLine(): String? {
        val line = ByteArrayOutputStream(128)
        while (true) {
            val b = input.read()
            if (b < 0) {
                if (line.size() == 0) return null
                throw EOFException()
            }
            if (b == '\n'.code) return line.toString("UTF-8").trimEnd('\r')
            line.write(b)
            if (line.size() > MAX_OPEN_LINE) throw IOException("Line too long")
        }
    }

    @Throws(IOException::class)
    fun write(line: String) {
        val box = outgoing
        val data = if (box == null) (line + "\n").toByteArray(Charsets.UTF_8) else box.close(byteArrayOf(LINE.toByte()) + line.toByteArray(Charsets.UTF_8))
        output.write(data)
        output.flush()
    }

    private fun short(data: ByteArray, at: Int): Int = ((data[at].toInt() and 0xFF) shl 8) or (data[at + 1].toInt() and 0xFF)

    private companion object {
        const val LINE = 0
        const val PICTURE = 1

        /** An open picture of version 3 is one long line. */
        const val MAX_OPEN_LINE = 12 * 1024 * 1024
    }
}

/** What the phone knows about a computer it is allowed to use. */
object PcSecret {
    const val KEY_LENGTH = 12
    private const val LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun code(secret: String): String = secret.take(NetProtocol.CODE_LENGTH)

    /** Six digits, with or without the twelve letters that make the secret impossible to guess. */
    fun isValid(secret: String): Boolean {
        val key = secret.drop(NetProtocol.CODE_LENGTH)
        return NetProtocol.isValidCode(code(secret)) && (key.isEmpty() || (key.length == KEY_LENGTH && key.all { it in LETTERS }))
    }

    fun isLong(secret: String): Boolean = secret.length > NetProtocol.CODE_LENGTH && isValid(secret)

    fun newKey(random: java.security.SecureRandom): String = buildString { repeat(KEY_LENGTH) { append(LETTERS[random.nextInt(LETTERS.length)]) } }
}

/** How the two sides recognise each other. Version 4 first agrees on keys, so nothing useful can be overheard. */
object PcHandshake {
    enum class Refusal { WRONG_CODE, BAD_ANSWER, OLD_PROGRAM, BUSY }

    sealed interface Result {
        /** [secret] is what the phone should remember: it may have become longer than the one it used. */
        data class Done(val name: String, val secret: String) : Result
        data class Refused(val why: Refusal) : Result
    }

    private val PUBLIC = Regex("^[0-9a-f]{64}$")

    /**
     * The phone connected to the computer. With [mustSeal] a computer that was already used over a closed link may not
     * fall back to the open protocol.
     */
    @Throws(IOException::class)
    fun dial(wire: PcWire, secret: String, mustSeal: Boolean): Result {
        val nonce = NetProtocol.parseHello(wire.readLine()) ?: return Result.Refused(Refusal.BAD_ANSWER)
        if (!PUBLIC.matches(nonce)) {
            if (mustSeal) return Result.Refused(Refusal.OLD_PROGRAM)
            wire.write(NetProtocol.auth(PcSecret.code(secret), nonce))
            val name = NetProtocol.parseOk(wire.readLine()) ?: return Result.Refused(Refusal.WRONG_CODE)
            return Result.Done(name, secret)
        }
        val pair = Curve25519.newPair()
        wire.write("SAFE " + pair.public.toHex())
        val keys = SafeKeys(pair.private, hexBytes(nonce) ?: return Result.Refused(Refusal.BAD_ANSWER), pair.public, pc = false)
        wire.seal(keys)
        wire.write("AUTH " + keys.proof(secret, "phone"))
        val answer = wire.readLine()?.split(' ') ?: return Result.Refused(Refusal.BAD_ANSWER)
        if (answer.size != 3 || answer[0] != "OK") return Result.Refused(Refusal.WRONG_CODE)
        // The computer has to know the secret as well: a stranger must not receive what is typed.
        if (!keys.proves(secret, "pc", answer[2])) return Result.Refused(Refusal.WRONG_CODE)
        val name = NetProtocol.parseOk("OK " + answer[1]) ?: return Result.Refused(Refusal.BAD_ANSWER)
        if (PcSecret.isLong(secret)) return Result.Done(name, secret)
        val key = wire.readLine()?.removePrefix("KEY ").orEmpty()
        return Result.Done(name, (secret + key).takeIf { PcSecret.isLong(it) } ?: secret)
    }

    /** The PC program connected to the phone. [nonce] is used for programs older than version 4. */
    @Throws(IOException::class)
    fun accept(wire: PcWire, secret: String, allowOpen: Boolean): Result {
        val pair = Curve25519.newPair()
        val greeting = pair.public.toHex()
        wire.write(NetProtocol.phoneGreeting(greeting))
        val first = wire.readLine()
        val parts = first?.split(' ').orEmpty()
        if (parts.size == 2 && parts[0] == "SAFE" && PUBLIC.matches(parts[1])) {
            val keys = SafeKeys(pair.private, hexBytes(parts[1]) ?: return Result.Refused(Refusal.BAD_ANSWER), pair.public, pc = false)
            wire.seal(keys)
            val hello = wire.readLine()?.split(' ').orEmpty()
            if (hello.size != 3 || hello[0] != "PC" || !keys.proves(secret, "pc", hello[1])) {
                wire.write(NetProtocol.REFUSED)
                return Result.Refused(Refusal.WRONG_CODE)
            }
            wire.write("AUTH " + keys.proof(secret, "phone"))
            if (NetProtocol.parseOk(wire.readLine()) == null) return Result.Refused(Refusal.BAD_ANSWER)
            return Result.Done((NetProtocol.decodeBase64(hello[2]) ?: "PC").take(64).ifBlank { "PC" }, secret)
        }
        val hello = NetProtocol.parsePcHello(first, PcSecret.code(secret), greeting)
        if (hello == null || !allowOpen) {
            wire.write(NetProtocol.REFUSED)
            return Result.Refused(if (hello == null) Refusal.WRONG_CODE else Refusal.OLD_PROGRAM)
        }
        wire.write(NetProtocol.auth(PcSecret.code(secret), hello.nonce))
        if (NetProtocol.parseOk(wire.readLine()) == null) return Result.Refused(Refusal.BAD_ANSWER)
        return Result.Done(hello.name, secret)
    }
}
