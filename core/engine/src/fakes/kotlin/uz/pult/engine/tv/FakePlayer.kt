package uz.pult.engine.tv

import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/** A screen that plays what it is told (DLNA over HTTP). */
class FakePlayer(name: String = "Zaldagi TV") {
    private val server = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
    val calls = LinkedBlockingQueue<Pair<String, String>>()

    @Volatile
    var state = "PLAYING"

    val screen: Renderer = "http://127.0.0.1:${server.localPort}/av".let { Renderer(name, "127.0.0.1", it, it, "uuid:zal") }

    init {
        thread(isDaemon = true) {
            while (true) {
                val socket = try {
                    server.accept()
                } catch (e: SocketException) {
                    break
                }
                thread(isDaemon = true) { runCatching { socket.use { serve(it) } } }
            }
        }
    }

    private fun line(input: InputStream): String {
        val text = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0 || c == '\n'.code) return text.toString().trimEnd('\r')
            text.append(c.toChar())
        }
    }

    private fun serve(socket: Socket) {
        val input = socket.getInputStream().buffered()
        line(input)
        val head = generateSequence { line(input).ifEmpty { null } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        val body = String(ByteArray(head["content-length"]?.toInt() ?: 0).also { data -> var n = 0; while (n < data.size) n += input.read(data, n, data.size - n) })
        val action = head["soapaction"].orEmpty().trim('"').substringAfter('#')
        calls.add(action to body)
        when (action) {
            "Pause" -> state = "PAUSED_PLAYBACK"
            "Play" -> state = "PLAYING"
            "Stop" -> state = "STOPPED"
        }
        val answer = when (action) {
            "GetTransportInfo" -> "<CurrentTransportState>$state</CurrentTransportState>"
            "GetPositionInfo" -> "<TrackDuration>1:42:30</TrackDuration><RelTime>0:31:02</RelTime>"
            "GetVolume" -> "<CurrentVolume>23</CurrentVolume>"
            else -> ""
        }
        val reply = "<s:Envelope><s:Body><u:${action}Response>$answer</u:${action}Response></s:Body></s:Envelope>".toByteArray()
        socket.getOutputStream().apply {
            write("HTTP/1.1 200 OK\r\nContent-Type: text/xml\r\nContent-Length: ${reply.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(reply)
            flush()
        }
    }
}
