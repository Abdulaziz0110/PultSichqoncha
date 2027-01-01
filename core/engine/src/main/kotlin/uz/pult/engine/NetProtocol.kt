package uz.pult.engine

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class DiscoveryReply(val port: Int, val name: String)

data class HostPort(val host: String, val port: Int)

data class PcHello(val nonce: String, val name: String)

/**
 * Line based text protocol between the phone and the PC program (Wi-Fi / USB tethering).
 *
 * PC -> phone: "HELLO <nonce>", "OK <name-base64>" or "NO".
 * Phone -> PC: "AUTH <hmac>", "M dx dy", "S vertical horizontal", "B mask down(0/1)",
 * "K modifiers usage", "C usage", "T <text-base64>".
 * Discovery (UDP): phone sends "PULT?", PC answers "PULT! <tcp-port> <name-base64>".
 */
object NetProtocol {
    const val DISCOVERY_PORT = 47821
    const val TCP_PORT = 47822
    const val DISCOVERY_REQUEST = "PULT?"
    const val DISCOVERY_REPLY_PREFIX = "PULT!"

    /** Port the phone listens on for the PC program (TCP link and UDP search). */
    const val PHONE_PORT = 47823
    const val PHONE_DISCOVERY_REQUEST = "PULTPC?"
    const val PING = "P"
    const val REFUSED = "NO"
    const val BUSY = "BUSY"
    const val MAX_LINE = 4096
    const val TEXT_CHUNK_CHARS = 500
    const val CODE_LENGTH = 6

    /** RFCOMM service of the phone for the "Bluetooth + PC program" link (must match pult_server.py). */
    const val BT_SERVICE_UUID = "6f1c2a9e-4b7d-4c3a-9f52-7a1d3e8b5c41"
    const val BT_SERVICE_NAME = "PultSichqoncha"
    const val BT_READY = "READY"

    /** Greeting the PC program sends right after it opens the RFCOMM link: "PCBT <name-base64>". */
    fun pcGreeting(name: String): String = "PCBT " + encodeBase64(name)

    /** Returns the PC name of a "PCBT <name-base64>" line, or null when it is not a valid greeting. */
    fun parsePcGreeting(line: String?): String? {
        if (line == null) return null
        val parts = line.trim().split(' ')
        if (parts.isEmpty() || parts[0] != "PCBT") return null
        if (parts.size < 2) return DEFAULT_NAME
        val name = decodeBase64(parts[1]) ?: return DEFAULT_NAME
        return name.take(64).ifBlank { DEFAULT_NAME }
    }

    fun move(dx: Int, dy: Int): String = "M $dx $dy"

    fun scroll(vertical: Int, horizontal: Int): String = "S $vertical $horizontal"

    fun button(mask: Int, down: Boolean): String = "B $mask ${if (down) 1 else 0}"

    fun key(modifiers: Int, usage: Int): String = "K $modifiers $usage"

    fun consumer(usage: Int): String = "C $usage"

    /** Splits text into protocol lines; every line carries at most [TEXT_CHUNK_CHARS] characters. */
    fun textLines(text: String): List<String> {
        val lines = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            var end = minOf(start + TEXT_CHUNK_CHARS, text.length)
            if (end < text.length && Character.isHighSurrogate(text[end - 1])) {
                end--
            }
            lines.add("T " + encodeBase64(text.substring(start, end)))
            start = end
        }
        return lines
    }

    fun hmacHex(code: String, nonce: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(code.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val digest = mac.doFinal(nonce.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v shr 4])
            sb.append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    fun auth(code: String, nonce: String): String = "AUTH " + hmacHex(code, nonce)

    fun phoneDiscoveryReply(port: Int): String = "PULTPHONE! $port"

    /** First line of a link the PC program opened to the phone. */
    fun phoneGreeting(nonce: String): String = "PHONE $nonce"

    /**
     * Checks "PC <hmac(code, "pc:" + nonce)> <pc nonce> <name-base64>": only a computer that knows the code may
     * receive what is typed on the phone. Returns null when the line is wrong or the code differs.
     */
    fun parsePcHello(line: String?, code: String, nonce: String): PcHello? {
        if (line == null) return null
        val parts = line.trim().split(' ')
        if (parts.size !in 3..4 || parts[0] != "PC") return null
        if (!sameText(parts[1], hmacHex(code, "pc:$nonce"))) return null
        val pcNonce = parseHello("HELLO " + parts[2]) ?: return null
        val name = if (parts.size == 4) decodeBase64(parts[3]) ?: DEFAULT_NAME else DEFAULT_NAME
        return PcHello(pcNonce, name.take(64).ifBlank { DEFAULT_NAME })
    }

    /** Asks the PC program to download [path] from the phone's file server (and to open it when [open]). */
    fun fetch(port: Int, path: String, open: Boolean, name: String, key: String? = null): String =
        "G $port $path ${if (open) 1 else 0} " + encodeBase64(name.take(200)) + if (key == null) "" else " $key"

    /** Comparison whose time does not depend on where the texts differ. */
    fun sameText(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

    /** Returns the nonce of a "HELLO <nonce>" line, or null when the line is not a valid greeting. */
    fun parseHello(line: String?): String? {
        if (line == null) return null
        val parts = line.trim().split(' ')
        if (parts.size != 2 || parts[0] != "HELLO") return null
        val nonce = parts[1]
        if (nonce.length < 8 || nonce.length > 64) return null
        for (c in nonce) {
            if (!(c in '0'..'9' || c in 'a'..'f')) return null
        }
        return nonce
    }

    /** Returns the PC name of an "OK <name-base64>" line, or null when the PC did not accept the code. */
    fun parseOk(line: String?): String? {
        if (line == null) return null
        val parts = line.trim().split(' ')
        if (parts.isEmpty() || parts[0] != "OK") return null
        if (parts.size < 2) return DEFAULT_NAME
        return decodeBase64(parts[1]) ?: DEFAULT_NAME
    }

    fun parseDiscoveryReply(text: String): DiscoveryReply? {
        val parts = text.trim().split(' ')
        if (parts.size < 2 || parts[0] != DISCOVERY_REPLY_PREFIX) return null
        val port = parts[1].toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        val name = if (parts.size >= 3) decodeBase64(parts[2]) ?: DEFAULT_NAME else DEFAULT_NAME
        return DiscoveryReply(port, name)
    }

    fun encodeBase64(text: String): String =
        Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))

    fun decodeBase64(value: String): String? = try {
        String(Base64.getDecoder().decode(value), Charsets.UTF_8)
    } catch (e: IllegalArgumentException) {
        null
    }

    /** Parses "192.168.1.5" or "192.168.1.5:47822" (IPv4 or host name). */
    fun parseHostPort(text: String): HostPort? {
        val value = text.trim()
        if (value.isEmpty() || value.any { it.isWhitespace() }) return null
        val colons = value.count { it == ':' }
        if (colons == 0) return HostPort(value, TCP_PORT)
        if (colons > 1) return null
        val host = value.substringBefore(':')
        val port = value.substringAfter(':').toIntOrNull() ?: return null
        if (host.isEmpty() || port !in 1..65535) return null
        return HostPort(host, port)
    }

    fun isValidCode(code: String): Boolean =
        code.length == CODE_LENGTH && code.all { it in '0'..'9' }

    private const val DEFAULT_NAME = "PC"
    private const val HEX = "0123456789abcdef"
}
