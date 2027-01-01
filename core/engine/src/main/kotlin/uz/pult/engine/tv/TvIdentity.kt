package uz.pult.engine.tv

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * Key and self-signed certificate of this phone. Android TV recognises the phone by this certificate after the
 * pairing code was entered once, so it must stay the same.
 */
class TvIdentity(val key: PrivateKey, val certificate: X509Certificate) {

    /** Text for the settings file. */
    fun toText(): String = encode(key.encoded) + "." + encode(certificate.encoded)

    companion object {
        fun create(): TvIdentity {
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val serial = BigInteger(63, SecureRandom()).add(BigInteger.ONE)
            val algorithm = Der.sequence(Der.oid(1, 2, 840, 113549, 1, 1, 11), Der.NULL)
            val name = Der.sequence(Der.set(Der.sequence(Der.oid(2, 5, 4, 3), Der.utf8("Pult Sichqoncha"))))
            // The clock of a TV is often wrong after a power cut, so the certificate is valid "always".
            val validity = Der.sequence(Der.utcTime("150101000000Z"), Der.utcTime("491231235959Z"))
            val constraints = Der.sequence(Der.oid(2, 5, 29, 19), Der.TRUE, Der.octets(Der.sequence(Der.TRUE)))
            val body = Der.sequence(
                Der.tagged(0, Der.integer(BigInteger.valueOf(2))),
                Der.integer(serial), algorithm, name, validity, name,
                pair.public.encoded,
                Der.tagged(3, Der.sequence(constraints))
            )
            val signature = Signature.getInstance("SHA256withRSA").apply {
                initSign(pair.private)
                update(body)
            }.sign()
            return TvIdentity(pair.private, parseCertificate(Der.sequence(body, algorithm, Der.bits(signature))))
        }

        /** Returns null when the text is damaged. */
        fun fromText(text: String): TvIdentity? = try {
            val parts = text.split('.')
            val decoder = Base64.getDecoder()
            val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(decoder.decode(parts[0])))
            TvIdentity(key, parseCertificate(decoder.decode(parts[1])))
        } catch (e: java.security.GeneralSecurityException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        } catch (e: IndexOutOfBoundsException) {
            null
        }

        private fun parseCertificate(der: ByteArray): X509Certificate =
            CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate

        private fun encode(data: ByteArray): String = Base64.getEncoder().encodeToString(data)
    }
}

/** The parts of DER that a certificate consists of. */
private object Der {
    val NULL = byteArrayOf(5, 0)
    val TRUE = byteArrayOf(1, 1, -1)

    private fun block(tag: Int, vararg parts: ByteArray): ByteArray {
        val body = parts.fold(ByteArrayOutputStream()) { out, part -> out.apply { write(part) } }.toByteArray()
        val out = ByteArrayOutputStream()
        out.write(tag)
        when {
            body.size < 0x80 -> out.write(body.size)
            body.size < 0x100 -> {
                out.write(0x81)
                out.write(body.size)
            }
            else -> {
                out.write(0x82)
                out.write(body.size shr 8)
                out.write(body.size and 0xFF)
            }
        }
        out.write(body)
        return out.toByteArray()
    }

    fun sequence(vararg parts: ByteArray) = block(0x30, *parts)
    fun set(vararg parts: ByteArray) = block(0x31, *parts)
    fun tagged(number: Int, part: ByteArray) = block(0xA0 or number, part)
    fun integer(value: BigInteger) = block(0x02, value.toByteArray())
    fun octets(part: ByteArray) = block(0x04, part)
    fun bits(data: ByteArray) = block(0x03, byteArrayOf(0), data)
    fun utf8(text: String) = block(0x0C, text.toByteArray(Charsets.UTF_8))
    fun utcTime(text: String) = block(0x17, text.toByteArray(Charsets.US_ASCII))

    fun oid(vararg numbers: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(numbers[0] * 40 + numbers[1])
        for (i in 2 until numbers.size) {
            val groups = ArrayList<Int>()
            var rest = numbers[i]
            do {
                groups.add(rest and 0x7F)
                rest = rest shr 7
            } while (rest > 0)
            for (g in groups.indices.reversed()) out.write(groups[g] or (if (g > 0) 0x80 else 0))
        }
        return block(0x06, out.toByteArray())
    }
}

/** The certificate of the TV changed since it was paired: another device answers at its address. */
class WrongTvException : CertificateException("Another device answered")

/**
 * TLS for devices in the local network. Their certificates are self-signed, so no authority can vouch for them: the
 * certificate seen while pairing is remembered as [pin] and every later connection must show the same one.
 */
class TvTls(private val identity: TvIdentity?, private val pin: String?) {
    /** Certificate the other side showed. */
    @Volatile
    var peer: X509Certificate? = null
        private set

    /** True once the other side accepted the connection; what fails later is not a matter of reachability. */
    @Volatile
    var reached = false
        private set

    private val trust = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException()

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            val shown = chain?.firstOrNull() ?: throw CertificateException("No certificate")
            if (pin != null && !MessageDigest.isEqual(pin.toByteArray(), fingerprint(shown).toByteArray())) throw WrongTvException()
            peer = shown
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    fun connect(host: String, port: Int, connectMs: Int, readMs: Int): SSLSocket {
        val context = SSLContext.getInstance("TLS")
        val keys = identity?.let {
            val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
            store.setKeyEntry("pult", it.key, CharArray(0), arrayOf(it.certificate))
            KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, CharArray(0)) }.keyManagers
        }
        context.init(keys, arrayOf(trust), SecureRandom())
        val plain = Socket()
        try {
            plain.connect(InetSocketAddress(host, port), connectMs)
            reached = true
            plain.soTimeout = readMs
            plain.tcpNoDelay = true
            val secure = context.socketFactory.createSocket(plain, host, port, true) as SSLSocket
            secure.startHandshake()
            return secure
        } catch (e: java.io.IOException) {
            plain.close()
            throw e
        }
    }

    companion object {
        fun fingerprint(certificate: X509Certificate): String =
            MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
}
