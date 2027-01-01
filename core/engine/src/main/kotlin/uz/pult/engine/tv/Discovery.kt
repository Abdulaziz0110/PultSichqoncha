package uz.pult.engine.tv

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL

/** One device that answered a "who offers this service?" question. */
data class MdnsService(val instance: String, val host: String, val port: Int, val text: Map<String, String>)

/** Asks the local network for a service (multicast DNS, RFC 6762) and reads the answers. */
object Mdns {
    const val ANDROID_TV = "_androidtvremote2._tcp.local"
    private const val PORT = 5353
    private const val GROUP = "224.0.0.251"
    private const val PTR = 12
    private const val TXT = 16
    private const val SRV = 33
    private const val A = 1

    /** The question asks for an answer to this socket, so no multicast membership is needed. */
    fun question(service: String): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        for (label in service.split('.')) {
            out.write(label.length)
            out.write(label.toByteArray(Charsets.UTF_8))
        }
        out.write(0)
        out.write(byteArrayOf(0, PTR.toByte(), 0x80.toByte(), 1))
        return out.toByteArray()
    }

    private class Record(val name: String, val type: Int, val start: Int, val length: Int)

    /** Services named in one answer; [sender] is used when the answer contains no address. */
    fun parse(data: ByteArray, length: Int, service: String, sender: String): List<MdnsService> {
        val records = ArrayList<Record>()
        try {
            val reader = Reader(data, length)
            reader.at = 4
            val questions = reader.short()
            val total = reader.short() + reader.short() + reader.short()
            repeat(questions) {
                reader.name()
                reader.at += 4
            }
            repeat(minOf(total, 200)) {
                val name = reader.name()
                val type = reader.short()
                reader.at += 6
                val size = reader.short()
                if (size > length - reader.at) throw IOException("Broken record")
                records.add(Record(name, type, reader.at, size))
                reader.at += size
            }
            val result = ArrayList<MdnsService>()
            for (pointer in records.filter { it.type == PTR && it.name.equals(service, ignoreCase = true) }) {
                val full = Reader(data, length).apply { at = pointer.start }.name()
                val place = records.firstOrNull { it.type == SRV && it.name.equals(full, ignoreCase = true) }
                var port = 0
                var target = ""
                if (place != null) {
                    val r = Reader(data, length).apply { at = place.start + 4 }
                    port = r.short()
                    target = r.name()
                }
                val address = records.firstOrNull { it.type == A && it.length == 4 && (target.isEmpty() || it.name.equals(target, ignoreCase = true)) }
                val host = address?.let { a -> (0 until 4).joinToString(".") { (data[a.start + it].toInt() and 0xFF).toString() } } ?: sender
                val text = HashMap<String, String>()
                records.firstOrNull { it.type == TXT && it.name.equals(full, ignoreCase = true) }?.let { t ->
                    var at = t.start
                    while (at < t.start + t.length) {
                        val size = data[at].toInt() and 0xFF
                        val item = String(data, at + 1, minOf(size, t.start + t.length - at - 1), Charsets.UTF_8)
                        if ('=' in item) text[item.substringBefore('=')] = item.substringAfter('=')
                        at += size + 1
                    }
                }
                result.add(MdnsService(full.removeSuffix(".$service").replace("\\032", " ").replace("\\", ""), host, port, text))
            }
            return result
        } catch (e: IOException) {
            return emptyList()
        } catch (e: IndexOutOfBoundsException) {
            return emptyList()
        }
    }

    private class Reader(private val data: ByteArray, private val length: Int) {
        var at = 0

        fun byte(): Int {
            if (at >= length) throw IOException("Unexpected end")
            return data[at++].toInt() and 0xFF
        }

        fun short(): Int = (byte() shl 8) or byte()

        fun name(): String {
            val out = StringBuilder()
            var back = -1
            var jumps = 0
            while (true) {
                val size = byte()
                if (size == 0) break
                if (size and 0xC0 == 0xC0) {
                    val target = ((size and 0x3F) shl 8) or byte()
                    if (back < 0) back = at
                    if (++jumps > 20) throw IOException("Endless name")
                    at = target
                    continue
                }
                if (at + size > length) throw IOException("Unexpected end")
                if (out.isNotEmpty()) out.append('.')
                out.append(String(data, at, size, Charsets.UTF_8))
                at += size
            }
            if (back >= 0) at = back
            return out.toString()
        }
    }

    /** Listens for [millis] and returns every device once. */
    @Throws(IOException::class)
    fun search(service: String, millis: Int, group: InetSocketAddress = InetSocketAddress(GROUP, PORT), bind: InetAddress? = null): List<MdnsService> {
        val found = LinkedHashMap<String, MdnsService>()
        DatagramSocket(InetSocketAddress(bind, 0)).use { socket ->
            val question = question(service)
            askAndListen(socket, millis, { socket.send(DatagramPacket(question, question.size, group)) }) { packet ->
                for (answer in parse(packet.data, packet.length, service, packet.address.hostAddress ?: "")) found[answer.instance] = answer
            }
        }
        return found.values.toList()
    }
}

/** Sends the question several times (packets get lost on Wi-Fi) and hands out the answers until the time is over. */
private fun askAndListen(socket: DatagramSocket, millis: Int, ask: () -> Unit, onAnswer: (DatagramPacket) -> Unit) {
    val end = System.nanoTime() + millis * 1_000_000L
    val step = maxOf(millis / 3, 200)
    val buffer = ByteArray(9000)
    while (true) {
        val left = (end - System.nanoTime()) / 1_000_000
        if (left <= 0) return
        ask()
        val round = System.nanoTime() + minOf(step.toLong(), left) * 1_000_000
        while (true) {
            val wait = ((round - System.nanoTime()) / 1_000_000).toInt()
            if (wait <= 0) break
            socket.soTimeout = wait
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(packet)
            } catch (e: SocketTimeoutException) {
                break
            }
            onAnswer(packet)
        }
    }
}

/** A device that answered a UPnP search: [location] is the address of its description. */
data class SsdpDevice(val host: String, val location: String, val type: String, val server: String)

/** UPnP search: TVs of most makers and media players answer it. */
object Ssdp {
    const val RENDERER = "urn:schemas-upnp-org:service:AVTransport:1"
    const val LG = "urn:lge-com:service:webos-second-screen:1"
    const val SAMSUNG = "urn:samsung.com:device:RemoteControlReceiver:1"
    private val GROUP = InetSocketAddress("239.255.255.250", 1900)

    fun question(type: String): ByteArray =
        "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $type\r\n\r\n".toByteArray()

    fun parse(text: String, sender: String): SsdpDevice? {
        val lines = text.split("\r\n", "\n")
        if (!lines[0].startsWith("HTTP/1.1 200")) return null
        fun header(name: String) = lines.firstOrNull { it.startsWith("$name:", ignoreCase = true) }?.substringAfter(':')?.trim().orEmpty()
        return SsdpDevice(sender, header("LOCATION"), header("ST"), header("SERVER"))
    }

    @Throws(IOException::class)
    fun search(types: List<String>, millis: Int, group: InetSocketAddress = GROUP, bind: InetAddress? = null): List<SsdpDevice> {
        val found = LinkedHashMap<String, SsdpDevice>()
        DatagramSocket(InetSocketAddress(bind, 0)).use { socket ->
            val questions = types.map { question(it) }
            askAndListen(socket, millis, { for (q in questions) socket.send(DatagramPacket(q, q.size, group)) }) { packet ->
                val device = parse(String(packet.data, 0, packet.length, Charsets.UTF_8), packet.address.hostAddress ?: "")
                if (device != null && device.type in types) found[device.type + " " + device.host + " " + device.location] = device
            }
        }
        return found.values.toList()
    }
}

/** Small HTTP requests to devices in the local network. */
object LanHttp {
    private const val MAX_ANSWER = 512 * 1024

    @Throws(IOException::class)
    fun get(address: String, timeoutMs: Int = 2500): String = request(address, "GET", null, emptyMap(), timeoutMs)

    @Throws(IOException::class)
    fun request(address: String, method: String, body: String?, headers: Map<String, String>, timeoutMs: Int = 5000): String {
        val link = URL(address).openConnection() as HttpURLConnection
        try {
            link.connectTimeout = timeoutMs
            link.readTimeout = timeoutMs
            link.instanceFollowRedirects = false
            link.requestMethod = method
            for ((name, value) in headers) link.setRequestProperty(name, value)
            if (body != null) {
                link.doOutput = true
                link.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = link.responseCode
            val text = (if (code in 200..299) link.inputStream else link.errorStream)?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (out.size() < MAX_ANSWER) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                }
                out.toString("UTF-8")
            }.orEmpty()
            if (code !in 200..299) throw HttpError(code, text)
            return text
        } finally {
            link.disconnect()
        }
    }
}

class HttpError(val code: Int, val body: String) : IOException("HTTP $code")

/** Looks for every kind of TV this app can control. */
object TvFinder {
    /** Blocks for about [millis]. */
    fun search(millis: Int = 2500): List<FoundTv> {
        val result = java.util.Collections.synchronizedList(ArrayList<FoundTv>())
        val jobs = listOf(
            kotlin.concurrent.thread(name = "find-android") {
                quietly { for (s in Mdns.search(Mdns.ANDROID_TV, millis)) androidTv(s)?.let { result.add(it) } }
            },
            kotlin.concurrent.thread(name = "find-ssdp") {
                quietly {
                    for (device in Ssdp.search(listOf(Ssdp.LG, Ssdp.SAMSUNG), millis)) {
                        val tv = if (device.type == Ssdp.LG) lg(device) else samsung(device.host)
                        if (tv != null) result.add(tv)
                    }
                }
            }
        )
        for (job in jobs) job.join(millis + 6000L)
        return synchronized(result) { result.distinctBy { it.kind to it.host } }
    }

    private inline fun quietly(block: () -> Unit) {
        try {
            block()
        } catch (e: IOException) {
            // No network or the address is taken: nothing is found this way.
        } catch (e: SecurityException) {
            // Local network access is not allowed.
        }
    }

    fun androidTv(service: MdnsService): FoundTv? {
        if (service.host.isBlank()) return null
        val port = if (service.port in 1..65535) service.port else AndroidTv.REMOTE_PORT
        return FoundTv(TvKind.ANDROID, service.instance.ifBlank { service.host }, service.host, port, "atv:" + service.text["bt"].orEmpty().ifBlank { service.instance })
    }

    private fun lg(device: SsdpDevice): FoundTv {
        val name = try {
            Xml.text(LanHttp.get(device.location), "friendlyName")
        } catch (e: IOException) {
            null
        }
        return FoundTv(TvKind.LG, name?.ifBlank { null } ?: "LG TV", device.host, LgTv.SECURE_PORT, "lg:" + device.host)
    }

    /** Asks [host] whether it is a Samsung TV with the network remote. */
    fun samsung(host: String, port: Int = SamsungTv.PLAIN_PORT): FoundTv? = try {
        val device = Json.obj(LanHttp.get("http://$host:$port/api/v2/")).obj("device")
        if (device.isEmpty()) null
        else FoundTv(
            TvKind.SAMSUNG, device.text("name").removePrefix("[TV] ").ifBlank { "Samsung TV" }, host, SamsungTv.SECURE_PORT,
            "samsung:" + device.text("wifiMac").ifBlank { device.text("id").ifBlank { host } }
        )
    } catch (e: IOException) {
        null
    }

    /** What answers at an address the user typed: the three kinds are tried one after another. */
    fun probe(host: String): FoundTv? {
        samsung(host)?.let { return it }
        for ((kind, port) in listOf(TvKind.ANDROID to AndroidTv.REMOTE_PORT, TvKind.LG to LgTv.SECURE_PORT, TvKind.LG to LgTv.PLAIN_PORT)) {
            try {
                java.net.Socket().use { it.connect(InetSocketAddress(host, port), 1500) }
                return FoundTv(kind, host, host, port, kind.name.lowercase() + ":" + host)
            } catch (e: IOException) {
                continue
            }
        }
        return null
    }
}

/** Takes single values out of the simple XML that UPnP devices send. */
internal object Xml {
    fun text(xml: String, tag: String): String? =
        Regex("<(?:[\\w.-]+:)?$tag(?:\\s[^>]*)?>(.*?)</(?:[\\w.-]+:)?$tag>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .find(xml)?.groupValues?.get(1)?.trim()?.let { unescape(it) }

    fun blocks(xml: String, tag: String): List<String> =
        Regex("<(?:[\\w.-]+:)?$tag(?:\\s[^>]*)?>(.*?)</(?:[\\w.-]+:)?$tag>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .findAll(xml).map { it.groupValues[1] }.toList()

    fun escape(text: String): String = buildString {
        for (c in text) append(
            when (c) {
                '&' -> "&amp;"
                '<' -> "&lt;"
                '>' -> "&gt;"
                '"' -> "&quot;"
                '\'' -> "&apos;"
                else -> c.toString()
            }
        )
    }

    private fun unescape(text: String): String =
        text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    /** Resolves a relative address of a device description. */
    fun resolve(base: String, path: String): String = try {
        URI(base).resolve(path).toString()
    } catch (e: IllegalArgumentException) {
        path
    } catch (e: java.net.URISyntaxException) {
        path
    }
}
