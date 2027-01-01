package uz.pult.engine

import java.util.Base64

/** What the PC program tells about the computer. */
data class PcInfo(
    val version: Int,
    val features: Set<String>,
    /** Battery percent, or null for a desktop computer. */
    val battery: Int? = null,
    val charging: Boolean = false,
    /** Hardware address of the network card, needed to switch the computer on over the network. */
    val mac: String? = null,
    val autostart: Boolean = false
) {
    val hasScreen: Boolean get() = "screen" in features
    val hasFiles: Boolean get() = "files" in features
    val hasVolume: Boolean get() = "volume" in features
    val hasWindows: Boolean get() = "windows" in features

    /** The program can replace itself with the newer one inside this app. */
    val canUpdate: Boolean get() = "update" in features
}

/** A window on the desktop of the computer. */
data class PcWindow(val id: Long, val title: String)

/** One line of the PC program after the handshake. */
sealed interface PcMessage {
    data object Pong : PcMessage
    data class Info(val info: PcInfo) : PcMessage
    data class Clipboard(val text: String) : PcMessage

    /** The user picked files on the computer: the phone must answer with an upload address. */
    data class UploadRequest(val number: Int) : PcMessage

    /** The screen looks the same as in the last picture. */
    data object SameFrame : PcMessage

    /** Windows does not allow pictures now (lock screen or a system window). */
    data object NoFrame : PcMessage

    class Frame(val width: Int, val height: Int, val jpeg: ByteArray) : PcMessage
    /** Volume of the computer 0..100, or null when it has no sound. */
    data class Volume(val level: Int?, val muted: Boolean) : PcMessage
    data class Windows(val windows: List<PcWindow>) : PcMessage
    /** The program took the new version (and starts again now), or could not. */
    data class Updated(val ok: Boolean) : PcMessage
}

/** Order of the values matters only for the names: [wire] is what the PC program understands. */
enum class PowerAction(val wire: String) {
    LOCK("lock"),
    SCREEN_OFF("screenoff"),
    SLEEP("sleep"),
    RESTART("restart"),
    SHUTDOWN("shutdown"),
    CANCEL("cancel")
}

/** Commands and answers added by version 3 of the PC program (see pult_server.py). */
object PcProtocol {
    const val GET_CLIPBOARD = "Y"
    const val GET_VOLUME = "L"
    const val GET_WINDOWS = "Q"

    /** Version of the PC program inside this app. */
    const val PROGRAM_VERSION = 4
    const val MAX_CLIPBOARD_CHARS = 50_000
    const val MAX_POSITION = 65_535
    const val MAX_POWER_DELAY = 24 * 3600

    private val url = Regex("^https?://[^\\s\"<>|^`\\\\]{1,1000}$", RegexOption.IGNORE_CASE)
    private val programName = Regex("^[A-Za-z0-9][A-Za-z0-9 ._:-]{0,59}$")

    /** Puts the cursor at a point of the main screen, both values 0..[MAX_POSITION]. */
    fun moveTo(x: Int, y: Int): String = "A ${x.coerceIn(0, MAX_POSITION)} ${y.coerceIn(0, MAX_POSITION)}"

    fun hold(usage: Int, down: Boolean): String = "H $usage ${if (down) 1 else 0}"

    fun run(target: String): String = "R " + NetProtocol.encodeBase64(target)

    fun power(action: PowerAction, seconds: Int): String = "W ${action.wire} ${seconds.coerceIn(0, MAX_POWER_DELAY)}"

    /** Asks for one picture of the screen; [fresh] when the phone shows none yet and "nothing changed" is no answer. */
    fun requestFrame(maxWidth: Int, quality: Int, fresh: Boolean): String =
        "V ${maxWidth.coerceIn(320, 2560)} ${quality.coerceIn(10, 95)} ${if (fresh) 1 else 0}"

    fun setClipboard(text: String): String = "X " + NetProtocol.encodeBase64(text.take(MAX_CLIPBOARD_CHARS))

    fun autostart(on: Boolean): String = if (on) "J 1" else "J 0"

    /** [key] closes the file; programs older than version 4 get none. */
    fun uploadTicket(number: Int, port: Int, path: String, key: String? = null): String =
        "U $number $port $path" + if (key == null) "" else " $key"

    fun setVolume(level: Int): String = "L " + level.coerceIn(0, 100)

    fun mute(on: Boolean): String = if (on) "L m 1" else "L m 0"

    fun window(id: Long, close: Boolean): String = "Q $id " + if (close) "close" else "focus"

    /** Tells the program to replace itself with the file at [path]. */
    fun update(port: Int, path: String, sha256: String, key: String): String = "N $port $path $sha256 $key"

    /**
     * Turns what the user typed into something the computer can open: a web address gets "https://", a program name
     * stays as it is. Returns null for paths, command lines and other texts the PC program refuses.
     */
    fun normalizeTarget(text: String): String? {
        val value = text.trim()
        if (url.matches(value)) return value
        val looksLikeSite = !value.contains(' ') && !value.contains("://") &&
            Regex("^[^/:]+\\.[A-Za-z]{2,}(:\\d+)?(/.*)?$").matches(value) && !value.lowercase().endsWith(".exe")
        if (looksLikeSite) return "https://$value".takeIf { url.matches(it) }
        return value.takeIf { programName.matches(it) }
    }

    /** Parses a line from the PC; unknown and broken lines give null and are ignored. */
    fun parse(line: String): PcMessage? {
        val parts = line.trim().split(' ')
        return when (parts[0]) {
            NetProtocol.PING -> PcMessage.Pong
            "I" -> parts.getOrNull(1)?.let { NetProtocol.decodeBase64(it) }?.let { PcMessage.Info(parseInfo(it)) }
            "Y" -> PcMessage.Clipboard(parts.getOrNull(1)?.let { NetProtocol.decodeBase64(it) } ?: "")
            "U" -> parts.getOrNull(1)?.toIntOrNull()?.let { PcMessage.UploadRequest(it) }
            "F" -> parseFrame(parts)
            "L" -> if (parts.size == 3) PcMessage.Volume(parts[1].toIntOrNull()?.coerceIn(0, 100), parts[2] == "1") else null
            "Q" -> PcMessage.Windows(parseWindows(parts.getOrNull(1)?.let { NetProtocol.decodeBase64(it) }.orEmpty()))
            "N" -> PcMessage.Updated(parts.getOrNull(1) == "1")
            else -> null
        }
    }

    private fun parseWindows(text: String): List<PcWindow> = text.lines().mapNotNull { line ->
        val id = line.substringBefore('\t').toLongOrNull() ?: return@mapNotNull null
        PcWindow(id, line.substringAfter('\t', "").trim()).takeIf { it.title.isNotEmpty() }
    }

    private fun parseFrame(parts: List<String>): PcMessage? {
        if (parts.size != 4) return null
        if (parts[3] == "=") return PcMessage.SameFrame
        if (parts[3] == "-") return PcMessage.NoFrame
        val width = parts[1].toIntOrNull() ?: return null
        val height = parts[2].toIntOrNull() ?: return null
        if (width !in 1..MAX_SIDE || height !in 1..MAX_SIDE) return null
        return try {
            PcMessage.Frame(width, height, Base64.getDecoder().decode(parts[3]))
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private fun parseInfo(text: String): PcInfo {
        val values = text.lines().filter { it.contains('=') }.associate { it.substringBefore('=') to it.substringAfter('=') }
        return PcInfo(
            version = values["v"]?.toIntOrNull() ?: 0,
            features = values["can"].orEmpty().split(',').filter { it.isNotBlank() }.toSet(),
            battery = values["bat"]?.toIntOrNull()?.takeIf { it in 0..100 },
            charging = values["ac"] == "1",
            mac = values["mac"]?.takeIf { WakeOnLan.parseMac(it) != null },
            autostart = values["auto"] == "1"
        )
    }

    private const val MAX_SIDE = 10_000
}

/** Switches a sleeping or powered off computer on over the network ("magic packet"). */
object WakeOnLan {
    const val PORT = 9

    fun parseMac(text: String): ByteArray? {
        val parts = text.trim().split(':', '-')
        if (parts.size != 6) return null
        val bytes = ByteArray(6)
        for (i in 0 until 6) {
            if (parts[i].length != 2) return null
            bytes[i] = (parts[i].toIntOrNull(16) ?: return null).toByte()
        }
        return bytes
    }

    fun packet(mac: String): ByteArray? {
        val address = parseMac(mac) ?: return null
        val packet = ByteArray(6 + 16 * 6)
        for (i in 0 until 6) packet[i] = 0xFF.toByte()
        for (i in 0 until 16) address.copyInto(packet, 6 + i * 6)
        return packet
    }
}
