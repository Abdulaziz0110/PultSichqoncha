package uz.pult.engine.tv

import java.io.IOException
import java.net.InetAddress
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

/** An Android TV as the phone sees it: pairing with a code and the remote service. */
class FakeAndroidTv(private val identity: TvIdentity = TvIdentity.create(), pairingPort: Int = 0, remotePort: Int = 0) {
    private val known = CopyOnWriteArrayList<String>()
    private val pairing = server(pairingPort, anyone = true)
    private val remote = server(remotePort, anyone = false)
    val pairingPort: Int get() = pairing.localPort
    val remotePort: Int get() = remote.localPort

    /** Codes as they appear on the screen of the TV. */
    val codes = LinkedBlockingQueue<String>()

    /** What the remote did: "key 23 3", "link https://...", "text abc". */
    val done = LinkedBlockingQueue<String>()

    @Volatile
    private var link: SSLSocket? = null

    init {
        thread(isDaemon = true) { accept(pairing) { pair(it) } }
        thread(isDaemon = true) { accept(remote) { serve(it) } }
    }

    private fun server(port: Int, anyone: Boolean): SSLServerSocket {
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
        store.setKeyEntry("tv", identity.key, CharArray(0), arrayOf(identity.certificate))
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, CharArray(0)) }
        val trust = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String?) {
                if (!anyone && TvTls.fingerprint(chain[0]) !in known) throw CertificateException("Unknown phone")
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val context = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, arrayOf(trust), SecureRandom()) }
        return (context.serverSocketFactory.createServerSocket(port, 8, InetAddress.getLoopbackAddress()) as SSLServerSocket).apply { needClientAuth = true }
    }

    private fun accept(server: SSLServerSocket, block: (SSLSocket) -> Unit) {
        while (!server.isClosed) {
            val socket = try {
                server.accept() as SSLSocket
            } catch (e: IOException) {
                return
            }
            thread(isDaemon = true) {
                try {
                    block(socket)
                } catch (e: IOException) {
                    // The phone went away.
                } finally {
                    socket.close()
                }
            }
        }
    }

    private fun SSLSocket.say(build: ProtoWriter.() -> Unit) = ProtoStream.write(outputStream, ProtoWriter().apply(build).toByteArray())

    private fun pair(socket: SSLSocket) {
        val client = socket.session.peerCertificates[0] as X509Certificate
        fun answer(status: Int = 200, build: ProtoWriter.() -> Unit) = socket.say {
            number(1, 2).number(2, status)
            build()
        }
        var expected = ByteArray(0)
        while (true) {
            val message = ProtoMessage.parse(ProtoStream.read(socket.inputStream) ?: return)
            when {
                message.has(10) -> answer { message(11) { text(1, "Zal") } }
                message.has(20) -> answer {
                    message(20) {
                        message(1) { number(1, 3).number(2, 6) }
                        number(3, 2)
                    }
                }
                message.has(30) -> {
                    answer { message(31) {} }
                    val random = ByteArray(2).also { SecureRandom().nextBytes(it) }
                    val tail = random.joinToString("") { "%02X".format(it.toInt() and 0xFF) }
                    val code = (0..255).map { "%02X".format(it) + tail }.first { AndroidTvPairing.secretFor(client, identity.certificate, it) != null }
                    expected = AndroidTvPairing.secretFor(client, identity.certificate, code) ?: ByteArray(0)
                    codes.add(code)
                }
                message.has(40) -> {
                    val right = message.message(40).bytes(1).contentEquals(expected)
                    if (right) known.add(TvTls.fingerprint(client))
                    answer(if (right) 200 else 402) { if (right) message(41) { bytes(1, expected) } }
                    return
                }
            }
        }
    }

    private fun serve(socket: SSLSocket) {
        socket.startHandshake()
        link = socket
        socket.say {
            message(1) {
                number(1, 639)
                message(2) { text(1, "Artel TV").text(2, "Artel").number(3, 1).text(4, "12").text(5, "com.google.android.tv.remote.service").text(6, "5.2") }
            }
        }
        while (true) {
            val message = ProtoMessage.parse(ProtoStream.read(socket.inputStream) ?: return)
            when {
                message.has(1) -> socket.say { message(2) {} }
                message.has(2) -> {
                    socket.say { message(40) { number(1, 1) } }
                    volume(12, 50, false)
                    app("com.google.android.youtube.tv", "YouTube", 3, 7)
                    socket.say { message(8) { number(1, 99) } }
                }
                message.has(9) -> done.add("pong " + message.message(9).number(1))
                message.has(10) -> done.add("key " + message.message(10).number(1) + " " + message.message(10).number(2))
                message.has(90) -> done.add("link " + message.message(90).text(1))
                message.has(21) -> {
                    val edit = message.message(21)
                    done.add("text " + edit.number(1) + " " + edit.number(2) + " " + edit.message(3).message(2).text(3))
                }
            }
        }
    }

    fun volume(level: Int, max: Int, muted: Boolean) = link?.say { message(50) { number(6, max).number(7, level).number(8, if (muted) 1 else 0) } }

    fun app(id: String, label: String, counter: Int, field: Int) = link?.say {
        message(20) {
            message(1) { number(1, counter).text(10, label).text(12, id) }
            message(2) { number(1, field) }
        }
    }

    fun drop() = link?.close()

    fun forgetEveryone() = known.clear()

    fun close() {
        pairing.close()
        remote.close()
        link?.close()
    }
}
