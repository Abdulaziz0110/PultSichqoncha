package uz.pult.engine.tv

import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlin.concurrent.thread

/** A server for WebSocket TVs; [onOpen] and [onText] decide what it answers. */
open class FakeSocketTv(identity: TvIdentity?, port: Int = 0) {
    class Peer(val socket: Socket, val path: String) {
        fun send(text: String) {
            val data = text.toByteArray()
            val head = when {
                data.size < 126 -> byteArrayOf(0x81.toByte(), data.size.toByte())
                data.size < 65536 -> byteArrayOf(0x81.toByte(), 126, (data.size shr 8).toByte(), data.size.toByte())
                else -> byteArrayOf(0x81.toByte(), 127, 0, 0, 0, 0, (data.size shr 24).toByte(), (data.size shr 16).toByte(), (data.size shr 8).toByte(), data.size.toByte())
            }
            synchronized(this) {
                socket.getOutputStream().write(head + data)
                socket.getOutputStream().flush()
            }
        }

        fun ping() = synchronized(this) {
            socket.getOutputStream().write(byteArrayOf(0x89.toByte(), 2, 7, 8))
            socket.getOutputStream().flush()
        }
    }

    private val server: ServerSocket = if (identity == null) ServerSocket(port, 8, InetAddress.getLoopbackAddress()) else {
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
        store.setKeyEntry("tv", identity.key, CharArray(0), arrayOf(identity.certificate))
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, CharArray(0)) }
        SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, SecureRandom()) }.serverSocketFactory.createServerSocket(port, 8, InetAddress.getLoopbackAddress())
    }
    val port: Int get() = server.localPort
    val done = LinkedBlockingQueue<String>()
    val peers = CopyOnWriteArrayList<Peer>()

    open fun onOpen(peer: Peer) = Unit
    open fun onText(peer: Peer, text: String) {
        done.add(text)
    }

    /** Answer to an ordinary HTTP request. */
    open fun page(path: String): String? = null

    fun start() = apply {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (e: IOException) {
                    break
                }
                thread(isDaemon = true) {
                    try {
                        serve(socket)
                    } catch (e: IOException) {
                        // The phone went away.
                    } finally {
                        socket.close()
                    }
                }
            }
        }
    }

    private fun serve(socket: Socket) {
        val input = socket.getInputStream()
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) head.append(input.read().also { if (it < 0) return }.toChar())
        val path = head.lines()[0].split(' ')[1]
        val key = head.lines().firstOrNull { it.startsWith("Sec-WebSocket-Key:", true) }?.substringAfter(':')?.trim()
        if (key == null) {
            val body = page(path)?.toByteArray()
            val status = if (body == null) "404 Not Found" else "200 OK"
            socket.getOutputStream().write("HTTP/1.1 $status\r\nContent-Length: ${body?.size ?: 0}\r\nConnection: close\r\n\r\n".toByteArray() + (body ?: ByteArray(0)))
            return
        }
        val accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))
        socket.getOutputStream().write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray())
        val peer = Peer(socket, path)
        peers.add(peer)
        onOpen(peer)
        while (true) {
            val (kind, data) = frame(input) ?: return
            when (kind) {
                1 -> onText(peer, String(data))
                8 -> return
                10 -> done.add("pong " + data.joinToString())
            }
        }
    }

    private fun frame(input: InputStream): Pair<Int, ByteArray>? {
        val first = input.read()
        if (first < 0) return null
        val second = input.read()
        check(second and 0x80 != 0) { "A client must mask its frames" }
        var size = second and 0x7F
        if (size == 126) size = (input.read() shl 8) or input.read()
        else if (size == 127) size = (0 until 8).fold(0) { sum, _ -> (sum shl 8) or input.read() }
        val mask = ByteArray(4) { input.read().toByte() }
        val data = ByteArray(size) { i -> (input.read() xor mask[i and 3].toInt()).toByte() }
        return (first and 0x0F) to data
    }

    fun close() {
        server.close()
        for (peer in peers) peer.socket.close()
    }
}

/** A Samsung TV of 2018 or newer: asks for permission once and hands out a token. */
class FakeSamsung(identity: TvIdentity?, port: Int = 0, private val allow: Boolean = true) : FakeSocketTv(identity, port) {
    override fun page(path: String): String? = if (path != "/api/v2/") null else
        """{"device":{"FrameTVSupport":"false","OS":"Tizen","TokenAuthSupport":"true","id":"uuid:1","modelName":"UE43","name":"[TV] Zaldagi \"katta\" TV","wifiMac":"aa:bb:cc:dd:ee:ff"},"id":"uuid:1","name":"[TV] Zal","version":"2.0.25"}"""

    override fun onOpen(peer: Peer) {
        if (!allow) {
            peer.send("""{"event":"ms.channel.unauthorized"}""")
            return
        }
        val token = if ("token=12345678" in peer.path) "" else ""","token":"12345678""""
        peer.send("""{"data":{"clients":[{"id":"x"}],"id":"x"$token},"event":"ms.channel.connect"}""")
    }

    override fun onText(peer: Peer, text: String) {
        super.onText(peer, text)
        if ("ed.installedApp.get" in text) {
            peer.send("""{"event":"ed.installedApp.get","from":"host","data":{"data":[{"appId":"111299001912","app_type":2,"name":"YouTube"},{"appId":"org.tizen.browser","app_type":4,"name":"Internet"}]}}""")
        }
    }
}

/** An LG TV: registration with a question, requests with answers and a second socket for keys. */
class FakeLg(identity: TvIdentity?, port: Int = 0, private val refusesSigned: Boolean = true) : FakeSocketTv(identity, port) {
    private val secure = identity != null

    @Suppress("UNCHECKED_CAST")
    override fun onText(peer: Peer, text: String) {
        super.onText(peer, text)
        if (peer.path != "/") return
        val message = Json.obj(text)
        val id = message["id"] ?: return
        fun answer(type: String, payload: Map<String, Any?>) = peer.send(Json.write(mapOf("type" to type, "id" to id, "payload" to payload)))
        when (message["type"]) {
            "hello" -> answer("hello", mapOf("deviceType" to "tv"))
            "register" -> {
                val payload = message["payload"] as Map<String, Any?>
                val manifest = payload["manifest"] as Map<String, Any?>
                when {
                    refusesSigned && "signed" in manifest -> peer.send("""{"type":"error","id":"$id","error":"403 cannot register"}""")
                    payload["client-key"] == "kalit1" -> answer("registered", mapOf("client-key" to "kalit1"))
                    else -> {
                        answer("response", mapOf("pairingType" to "PROMPT", "returnValue" to true))
                        answer("registered", mapOf("client-key" to "kalit1"))
                    }
                }
            }
            else -> when (message["uri"]) {
                "ssap://com.webos.service.networkinput/getPointerInputSocket" ->
                    answer("response", mapOf("returnValue" to true, "socketPath" to (if (secure) "wss" else "ws") + "://127.0.0.1:$port/resources/abc/netinput.pointer.sock"))
                "ssap://audio/getVolume" -> answer("response", mapOf("volumeStatus" to mapOf("volume" to 17, "muteStatus" to false, "maxVolume" to 100)))
                "ssap://com.webos.applicationManager/listLaunchPoints" ->
                    answer("response", mapOf("launchPoints" to listOf(mapOf("id" to "youtube.leanback.v4", "title" to "YouTube"), mapOf("id" to "netflix", "title" to "Netflix"))))
                "ssap://com.webos.applicationManager/getForegroundAppInfo" -> answer("response", mapOf("appId" to "netflix"))
                else -> answer("response", mapOf("returnValue" to true))
            }
        }
    }
}
