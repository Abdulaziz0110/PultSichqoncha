package uz.pult.engine.tv

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** A small WebSocket client (RFC 6455) for text messages: Samsung and LG TVs are controlled this way. */
class WebSocket private constructor(private val socket: Socket, private val input: InputStream) {
    private val random = SecureRandom()

    fun send(text: String) = frame(TEXT, text.toByteArray(Charsets.UTF_8))

    /** Returns the next text message, or null when the other side closed the connection. */
    @Throws(IOException::class)
    fun receive(): String? {
        val message = ByteArrayOutputStream()
        while (true) {
            val first = input.read()
            if (first < 0) return null
            val second = byte()
            var size = (second and 0x7F).toLong()
            if (size == 126L) size = (byte().toLong() shl 8) or byte().toLong()
            else if (size == 127L) size = (0 until 8).fold(0L) { sum, _ -> (sum shl 8) or byte().toLong() }
            if (size < 0 || size + message.size() > MAX_MESSAGE) throw IOException("Message too large")
            val mask = if (second and 0x80 != 0) ByteArray(4) { byte().toByte() } else null
            val data = ByteArray(size.toInt())
            var at = 0
            while (at < data.size) {
                val n = input.read(data, at, data.size - at)
                if (n < 0) throw EOFException()
                at += n
            }
            if (mask != null) for (i in data.indices) data[i] = (data[i].toInt() xor mask[i and 3].toInt()).toByte()
            when (first and 0x0F) {
                CONTINUATION, TEXT, BINARY -> {
                    message.write(data)
                    if (first and 0x80 != 0) return message.toString("UTF-8")
                }
                PING -> frame(PONG, data)
                CLOSE -> {
                    try {
                        frame(CLOSE, data.take(2).toByteArray())
                    } catch (e: IOException) {
                        // The other side is gone already.
                    }
                    return null
                }
            }
        }
    }

    private fun byte(): Int = input.read().also { if (it < 0) throw EOFException() }

    private fun frame(kind: Int, data: ByteArray) {
        val out = ByteArrayOutputStream(data.size + 14)
        out.write(0x80 or kind)
        when {
            data.size < 126 -> out.write(0x80 or data.size)
            data.size < 0x10000 -> {
                out.write(0x80 or 126)
                out.write(data.size shr 8)
                out.write(data.size and 0xFF)
            }
            else -> {
                out.write(0x80 or 127)
                for (shift in 56 downTo 0 step 8) out.write((data.size.toLong() shr shift).toInt() and 0xFF)
            }
        }
        val mask = ByteArray(4).also { random.nextBytes(it) }
        out.write(mask)
        for (i in data.indices) out.write(data[i].toInt() xor mask[i and 3].toInt())
        val bytes = out.toByteArray()
        synchronized(this) {
            socket.getOutputStream().apply {
                write(bytes)
                flush()
            }
        }
    }

    fun timeout(millis: Int) {
        socket.soTimeout = millis
    }

    fun close() {
        try {
            socket.close()
        } catch (e: IOException) {
            // Already closed.
        }
    }

    companion object {
        private const val CONTINUATION = 0
        private const val TEXT = 1
        private const val BINARY = 2
        private const val CLOSE = 8
        private const val PING = 9
        private const val PONG = 10
        private const val MAX_MESSAGE = 8 * 1024 * 1024
        private const val MAX_HEAD = 16 * 1024
        private const val ACCEPT_SUFFIX = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

        /** Opens "ws://" when [tls] is null, otherwise "wss://". [readMs] is the longest silence while connecting. */
        @Throws(IOException::class)
        fun connect(host: String, port: Int, path: String, tls: TvTls?, connectMs: Int, readMs: Int): WebSocket {
            val socket = tls?.connect(host, port, connectMs, readMs) ?: Socket().apply {
                connect(InetSocketAddress(host, port), connectMs)
                soTimeout = readMs
                tcpNoDelay = true
            }
            try {
                val key = Base64.getEncoder().encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) })
                val request = "GET $path HTTP/1.1\r\nHost: $host:$port\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                    "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n"
                socket.getOutputStream().apply {
                    write(request.toByteArray(Charsets.ISO_8859_1))
                    flush()
                }
                val input = BufferedInputStream(socket.getInputStream(), 16 * 1024)
                val head = readHead(input)
                val lines = head.split("\r\n")
                if (!lines[0].contains(" 101")) throw IOException("No WebSocket: " + lines[0].take(60))
                val accept = lines.firstOrNull { it.startsWith("sec-websocket-accept:", ignoreCase = true) }?.substringAfter(':')?.trim()
                val wanted = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + ACCEPT_SUFFIX).toByteArray()))
                if (accept != wanted) throw IOException("Wrong WebSocket answer")
                return WebSocket(socket, input)
            } catch (e: IOException) {
                socket.close()
                throw e
            }
        }

        private fun readHead(input: InputStream): String {
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) {
                val c = input.read()
                if (c < 0) throw EOFException()
                head.append(c.toChar())
                if (head.length > MAX_HEAD) throw IOException("Answer too long")
            }
            return head.toString()
        }
    }
}
