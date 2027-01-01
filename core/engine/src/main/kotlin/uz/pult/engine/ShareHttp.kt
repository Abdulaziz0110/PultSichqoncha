package uz.pult.engine

import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder
import java.net.URLEncoder

/** One parsed HTTP request head. Header names are lower case. */
data class HttpHead(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>
) {
    fun cookie(name: String): String? {
        val line = headers["cookie"] ?: return null
        for (part in line.split(';')) {
            val pair = part.trim()
            if (pair.startsWith("$name=")) return pair.substring(name.length + 1)
        }
        return null
    }

    /** Body length, or -1 when the header is missing or wrong. */
    val contentLength: Long
        get() = headers["content-length"]?.trim()?.toLongOrNull()?.takeIf { it >= 0 } ?: -1L
}

/** First and last byte (inclusive) of a partial answer. */
data class ByteSpan(val first: Long, val last: Long) {
    val length: Long get() = last - first + 1
}

/** Small pure helpers of the file sharing HTTP server. */
object ShareHttp {
    private const val MAX_HEAD = 16 * 1024

    /** Reads up to the empty line; returns null when the connection ended or the head is too long or malformed. */
    fun readHead(input: InputStream): HttpHead? {
        val text = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return null
            if (b == '\r'.code) continue
            text.append(b.toChar())
            if (b == '\n'.code && (text.length == 1 || text[text.length - 2] == '\n')) break
            if (text.length > MAX_HEAD) return null
        }
        return parseHead(text.toString())
    }

    fun parseHead(text: String): HttpHead? {
        val lines = text.split('\n')
        val first = lines[0].trim().split(' ')
        if (first.size != 3 || !first[2].startsWith("HTTP/1.")) return null
        val target = first[1]
        if (!target.startsWith("/")) return null
        val path = decode(target.substringBefore('?')) ?: return null
        val headers = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val colon = lines[i].indexOf(':')
            if (colon > 0) headers[lines[i].substring(0, colon).trim().lowercase()] = lines[i].substring(colon + 1).trim()
        }
        return HttpHead(first[0], path, parseForm(target.substringAfter('?', "")), headers)
    }

    fun parseForm(text: String): Map<String, String> {
        val result = HashMap<String, String>()
        for (pair in text.split('&')) {
            if (pair.isEmpty()) continue
            val key = decode(pair.substringBefore('=').replace("+", "%20")) ?: continue
            val value = decode(pair.substringAfter('=', "").replace("+", "%20")) ?: continue
            result[key] = value
        }
        return result
    }

    private fun decode(value: String): String? = try {
        URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
    } catch (e: IllegalArgumentException) {
        null
    }

    /**
     * Parses "bytes=a-b", "bytes=a-" or "bytes=-n" for a file of [size] bytes. Returns null when the whole file must
     * be sent (no header, several ranges or a form that is not understood).
     */
    fun parseRange(header: String?, size: Long): ByteSpan? {
        if (header == null || size <= 0 || !header.startsWith("bytes=") || header.contains(',')) return null
        val spec = header.substring(6).trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return null
        val from = spec.substring(0, dash)
        val to = spec.substring(dash + 1)
        if (from.isEmpty()) {
            val tail = to.toLongOrNull() ?: return null
            if (tail <= 0) return null
            return ByteSpan(maxOf(0L, size - tail), size - 1)
        }
        val first = from.toLongOrNull() ?: return null
        val last = if (to.isEmpty()) size - 1 else to.toLongOrNull() ?: return null
        if (first < 0 || first > last || first >= size) return null
        return ByteSpan(first, minOf(last, size - 1))
    }

    fun escapeHtml(text: String): String {
        val sb = StringBuilder(text.length + 16)
        for (c in text) {
            when (c) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    /** Short name of a browser and its device for the question on the phone, for example "Chrome, Windows". */
    fun deviceName(userAgent: String): String {
        val ua = userAgent.lowercase()
        val system = when {
            "windows" in ua -> "Windows"
            "tizen" in ua || "web0s" in ua || "webos" in ua || "smart-tv" in ua || "smarttv" in ua -> "TV"
            "iphone" in ua -> "iPhone"
            "ipad" in ua -> "iPad"
            "android" in ua -> if ("mobile" in ua) "Android" else "Android TV / planshet"
            "mac os" in ua -> "Mac"
            "cros" in ua -> "Chromebook"
            "linux" in ua -> "Linux"
            else -> ""
        }
        val browser = when {
            "edg/" in ua || "edga/" in ua -> "Edge"
            "yabrowser" in ua -> "Yandex"
            "opr/" in ua || "opera" in ua -> "Opera"
            "samsungbrowser" in ua -> "Samsung Internet"
            "firefox" in ua || "fxios" in ua -> "Firefox"
            "chrome" in ua || "crios" in ua -> "Chrome"
            "safari" in ua -> "Safari"
            else -> ""
        }
        return listOf(browser, system).filter { it.isNotEmpty() }.joinToString(", ")
    }

    fun contentDisposition(name: String, attachment: Boolean): String {
        val plain = name.map { if (it.code in 32..126 && it != '"' && it != '\\' && it != '%') it else '_' }.joinToString("")
        val encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        return (if (attachment) "attachment" else "inline") + "; filename=\"" + plain + "\"; filename*=UTF-8''" + encoded
    }

    /** Types a browser may show directly; everything else (HTML, SVG, scripts) is only downloaded. */
    fun canShowInline(mime: String): Boolean {
        val type = mime.substringBefore(';').trim().lowercase()
        return when {
            type == "image/svg+xml" -> false
            type.startsWith("image/") || type.startsWith("video/") || type.startsWith("audio/") -> true
            else -> type == "application/pdf" || type == "text/plain"
        }
    }

    /** A received file name without folders or characters that file systems refuse. */
    fun safeFileName(name: String): String {
        val cleaned = name.map { if (it.code < 32 || it in "<>:\"/\\|?*") '_' else it }.joinToString("").trim(' ', '.')
        if (cleaned.isEmpty()) return "fayl"
        if (cleaned.length <= 120) return cleaned
        val ext = cleaned.substringAfterLast('.', "").take(10)
        return if (ext.isEmpty()) cleaned.take(120) else cleaned.take(119 - ext.length) + "." + ext
    }

    /** Name of the PC program that tells it the code and the phone address (see parse_launch_name in pult_server.py). */
    fun programName(code: String, phoneAddress: String): String = "PultServer-$code-$phoneAddress.exe"

    fun skipFully(input: InputStream, count: Long) {
        var left = count
        while (left > 0) {
            val skipped = input.skip(left)
            if (skipped > 0) {
                left -= skipped
            } else {
                if (input.read() < 0) throw IOException("Unexpected end of file")
                left--
            }
        }
    }
}
