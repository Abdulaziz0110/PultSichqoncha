package uz.pult.engine.tv

import java.io.Closeable
import java.io.IOException
import java.math.BigInteger
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/** Introduces the phone to an Android TV: the TV shows six characters, the user types them on the phone. */
class AndroidTvPairing(
    private val host: String,
    private val port: Int,
    private val identity: TvIdentity,
    private val clientName: String
) : Closeable {
    private val tls = TvTls(identity, null)

    @Volatile
    private var socket: SSLSocket? = null

    /** Returns when the TV shows the code. */
    @Throws(IOException::class)
    fun start() {
        val link = tls.connect(host, port, CONNECT_MS, ANSWER_MS)
        socket = link
        send(link) { message(10) { text(1, "atvremote").text(2, clientName) } }
        expect(link, 11)
        send(link) {
            message(20) {
                message(1) { number(1, HEXADECIMAL).number(2, CODE_LENGTH) }
                number(3, ROLE_INPUT)
            }
        }
        expect(link, 20)
        send(link) {
            message(30) {
                message(1) { number(1, HEXADECIMAL).number(2, CODE_LENGTH) }
                number(2, ROLE_INPUT)
            }
        }
        expect(link, 31)
    }

    /** False when the code is wrong; the TV then closes its window and pairing must be started again. */
    @Throws(IOException::class)
    fun finish(code: String): Boolean {
        val link = socket ?: throw IOException("Not started")
        val shown = tls.peer ?: throw IOException("No certificate")
        val secret = secretFor(identity.certificate, shown, code) ?: return false
        send(link) { message(40) { bytes(1, secret) } }
        val answer = ProtoStream.read(link.inputStream)?.let { ProtoMessage.parse(it) } ?: throw IOException("Closed")
        return answer.number(2) == STATUS_OK && answer.has(41)
    }

    override fun close() {
        try {
            socket?.close()
        } catch (e: IOException) {
            // Already closed.
        }
    }

    private fun send(link: SSLSocket, build: ProtoWriter.() -> Unit) =
        ProtoStream.write(link.outputStream, ProtoWriter().number(1, 2).number(2, STATUS_OK).apply(build).toByteArray())

    private fun expect(link: SSLSocket, field: Int) {
        val answer = ProtoStream.read(link.inputStream)?.let { ProtoMessage.parse(it) } ?: throw IOException("Closed")
        if (answer.number(2) != STATUS_OK || !answer.has(field)) throw IOException("Unexpected answer " + answer.number(2))
    }

    companion object {
        const val CODE_LENGTH = 6
        private const val HEXADECIMAL = 3
        private const val ROLE_INPUT = 1
        private const val STATUS_OK = 200
        private const val CONNECT_MS = 4000
        private const val ANSWER_MS = 10_000

        /**
         * The code proves that both sides see the same certificates: its first byte is a check sum, the other two are
         * mixed into the hash. Returns null when the check sum does not fit.
         */
        fun secretFor(client: X509Certificate, server: X509Certificate, code: String): ByteArray? {
            if (code.length != CODE_LENGTH) return null
            val typed = ByteArray(CODE_LENGTH / 2) { (code.substring(it * 2, it * 2 + 2).toIntOrNull(16) ?: return null).toByte() }
            val hash = MessageDigest.getInstance("SHA-256")
            for (certificate in listOf(client, server)) {
                val key = certificate.publicKey as? RSAPublicKey ?: return null
                hash.update(unsigned(key.modulus))
                hash.update(unsigned(key.publicExponent))
            }
            hash.update(typed, 1, 2)
            return hash.digest().takeIf { it[0] == typed[0] }
        }

        private fun unsigned(value: BigInteger): ByteArray {
            val bytes = value.toByteArray()
            return if (bytes.size > 1 && bytes[0].toInt() == 0) bytes.copyOfRange(1, bytes.size) else bytes
        }
    }
}

/** Remote control of an Android TV or Google TV ("Android TV Remote Service", protocol version 2). */
class AndroidTv(
    private val host: String,
    private val port: Int,
    private val identity: TvIdentity,
    private val secret: TvSecret,
    private val onEvent: (TvEvent) -> Unit
) : TvRemote {
    override val abilities = setOf(TvAbility.TEXT, TvAbility.APPS, TvAbility.CHANNELS, TvAbility.LONG_PRESS)

    private val writer: ExecutorService = Executors.newSingleThreadExecutor { job -> Thread(job, "atv-write").apply { isDaemon = true } }

    @Volatile
    private var socket: SSLSocket? = null

    @Volatile
    private var closed = false
    private var features = ALL_FEATURES
    private var state = TvState()

    /** Numbers of the input field that is open on the TV; text without them is ignored by the TV. */
    @Volatile
    private var imeCounter = 0

    @Volatile
    private var fieldCounter = 0

    @Volatile
    private var fieldOpen = false

    fun start(): AndroidTv {
        thread(name = "atv-read", isDaemon = true) { run() }
        return this
    }

    private fun run() {
        var ready = false
        var reason = TvError.UNREACHABLE
        val tls = TvTls(identity, secret.pin.ifBlank { null })
        try {
            val link = tls.connect(host, port, CONNECT_MS, IDLE_MS)
            socket = link
            if (closed) return
            reason = TvError.NOT_PAIRED
            while (true) {
                val data = ProtoStream.read(link.inputStream) ?: break
                val answer = handle(ProtoMessage.parse(data))
                if (answer != null) ProtoStream.write(link.outputStream, answer)
                if (!ready && started) {
                    ready = true
                    reason = TvError.LOST
                    val shown = tls.peer?.let { TvTls.fingerprint(it) }.orEmpty()
                    if (secret.pin.isBlank() && shown.isNotEmpty()) onEvent(TvEvent.Paired(secret.copy(pin = shown)))
                    onEvent(TvEvent.Ready(model))
                    onEvent(TvEvent.State(state))
                }
            }
        } catch (e: SocketTimeoutException) {
            if (!ready) reason = TvError.UNREACHABLE
        } catch (e: IOException) {
            // A TV that does not know the certificate of this phone ends the handshake, in one way or another.
            if (!ready && tls.reached) {
                reason = if (generateSequence<Throwable>(e) { it.cause }.any { it is WrongTvException }) TvError.CHANGED else TvError.NOT_PAIRED
            }
        } finally {
            closeQuietly()
            writer.shutdownNow()
            if (!closed) onEvent(TvEvent.Closed(reason))
        }
    }

    private var started = false
    private var model: String? = null

    /** Returns the answer the TV expects, or null. */
    private fun handle(message: ProtoMessage): ByteArray? {
        when {
            message.has(CONFIGURE) -> {
                val configure = message.message(CONFIGURE)
                val device = configure.message(2)
                model = device.text(1).ifBlank { null }
                features = ALL_FEATURES and configure.number(1)
                return ProtoWriter().message(CONFIGURE) {
                    number(1, features)
                    message(2) { number(3, 1).text(4, "1").text(5, "atvremote").text(6, "1.0.0") }
                }.toByteArray()
            }
            message.has(SET_ACTIVE) -> return ProtoWriter().message(SET_ACTIVE) { number(1, features) }.toByteArray()
            message.has(PING) -> return ProtoWriter().message(PONG) { number(1, message.message(PING).number(1)) }.toByteArray()
            message.has(START) -> {
                started = true
                // A sleeping TV is connected as well: its power key must work.
                publish(state.copy(on = message.message(START).number(1) != 0))
            }
            message.has(VOLUME) -> {
                val volume = message.message(VOLUME)
                val max = volume.number(6)
                if (max > 0) publish(state.copy(volume = volume.number(7), volumeMax = max, muted = volume.number(8) != 0))
            }
            message.has(IME_KEY) -> {
                val inject = message.message(IME_KEY)
                val app = inject.message(1)
                imeCounter = app.number(1)
                fieldCounter = inject.message(2).number(1)
                fieldOpen = inject.has(2)
                val id = app.text(12)
                if (id.isNotBlank()) {
                    val known = state.apps.filter { it.id != id }
                    publish(state.copy(app = id, apps = listOf(TvApp(id, app.text(10).ifBlank { id }, MARKET + id)) + known))
                }
            }
            message.has(IME_SHOW) -> {
                fieldCounter = message.message(IME_SHOW).message(2).number(1)
                fieldOpen = true
            }
            message.has(IME_EDIT) -> {
                val edit = message.message(IME_EDIT)
                if (imeCounter == 0) imeCounter = edit.number(1)
                if (fieldCounter == 0) fieldCounter = edit.number(2)
                fieldOpen = true
            }
        }
        return null
    }

    private fun publish(next: TvState) {
        if (next == state) return
        state = next
        if (started) onEvent(TvEvent.State(next))
    }

    private fun send(build: ProtoWriter.() -> Unit) {
        val data = ProtoWriter().apply(build).toByteArray()
        try {
            writer.execute {
                val link = socket ?: return@execute
                try {
                    ProtoStream.write(link.outputStream, data)
                } catch (e: IOException) {
                    closeQuietly()
                }
            }
        } catch (e: RejectedExecutionException) {
            // The link is closed: the key goes nowhere.
        }
    }

    private fun key(code: Int, direction: Int) = send { message(KEY) { number(1, code).number(2, direction) } }

    override fun press(key: TvKey) {
        key(codeOf(key), SHORT)
    }

    override fun hold(key: TvKey, down: Boolean) {
        key(codeOf(key), if (down) START_LONG else END_LONG)
    }

    override fun text(text: String) {
        if (text.isEmpty()) return
        if (fieldOpen && imeCounter != 0) {
            send {
                message(IME_EDIT) {
                    number(1, imeCounter).number(2, fieldCounter)
                    message(3) {
                        number(1, 1)
                        message(2) { number(1, text.length).number(2, text.length).text(3, text) }
                    }
                }
            }
            return
        }
        for (c in text) charCode(c)?.let { key(it, SHORT) }
    }

    override fun launch(app: TvApp) = open(app.launch)

    override fun open(url: String) = send { message(APP_LINK) { text(1, url) } }

    override fun close() {
        closed = true
        closeQuietly()
        writer.shutdownNow()
    }

    private fun closeQuietly() {
        try {
            socket?.close()
        } catch (e: IOException) {
            // Already closed.
        }
    }

    companion object {
        const val REMOTE_PORT = 6466
        const val PAIRING_PORT = 6467

        /** Opens an installed app by its package name. */
        const val MARKET = "market://launch?id="

        private const val CONNECT_MS = 4000

        /** The TV asks "are you there?" every five seconds. */
        private const val IDLE_MS = 16_000

        private const val SHORT = 3
        private const val START_LONG = 1
        private const val END_LONG = 2

        // Features: ping, keys, text input, power state, volume level, app links.
        private const val ALL_FEATURES = 1 or 2 or 4 or 32 or 64 or 512

        private const val CONFIGURE = 1
        private const val SET_ACTIVE = 2
        private const val PING = 8
        private const val PONG = 9
        private const val KEY = 10
        private const val IME_KEY = 20
        private const val IME_EDIT = 21
        private const val IME_SHOW = 22
        private const val START = 40
        private const val VOLUME = 50
        private const val APP_LINK = 90

        /** Android key codes. */
        fun codeOf(key: TvKey): Int = when (key) {
            TvKey.POWER -> 26
            TvKey.HOME -> 3
            TvKey.BACK -> 4
            TvKey.MENU -> 82
            TvKey.INFO -> 165
            TvKey.GUIDE -> 172
            TvKey.INPUT -> 178
            TvKey.SETTINGS -> 176
            TvKey.EXIT -> 111
            TvKey.UP -> 19
            TvKey.DOWN -> 20
            TvKey.LEFT -> 21
            TvKey.RIGHT -> 22
            TvKey.OK -> 23
            TvKey.VOLUME_UP -> 24
            TvKey.VOLUME_DOWN -> 25
            TvKey.MUTE -> 164
            TvKey.CHANNEL_UP -> 166
            TvKey.CHANNEL_DOWN -> 167
            TvKey.PLAY_PAUSE -> 85
            TvKey.STOP -> 86
            TvKey.REWIND -> 89
            TvKey.FORWARD -> 90
            TvKey.PREVIOUS -> 88
            TvKey.NEXT -> 87
            TvKey.D0, TvKey.D1, TvKey.D2, TvKey.D3, TvKey.D4, TvKey.D5, TvKey.D6, TvKey.D7, TvKey.D8, TvKey.D9 -> 7 + key.ordinal - TvKey.D0.ordinal
            TvKey.RED -> 183
            TvKey.GREEN -> 184
            TvKey.YELLOW -> 185
            TvKey.BLUE -> 186
            TvKey.SUBTITLES -> 175
            TvKey.BACKSPACE -> 67
            TvKey.ENTER -> 66
        }

        internal fun charCode(c: Char): Int? = when (c.lowercaseChar()) {
            in 'a'..'z' -> 29 + (c.lowercaseChar() - 'a')
            in '0'..'9' -> 7 + (c - '0')
            ' ' -> 62
            '.' -> 56
            ',' -> 55
            '-' -> 69
            '@' -> 77
            '\'', '\u2018', '\u2019', '\u02BB' -> 75
            '/' -> 76
            '\n' -> 66
            else -> null
        }
    }
}
