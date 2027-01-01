package uz.pult.engine.tv

import java.io.IOException
import java.net.URLEncoder
import java.util.Base64

/** Samsung TVs since 2016 (Tizen): keys, pointer, text and apps over a WebSocket. */
class SamsungTv(
    private val host: String,
    private val clientName: String,
    private val secret: TvSecret,
    private val securePort: Int = SECURE_PORT,
    private val plainPort: Int = PLAIN_PORT,
    onEvent: (TvEvent) -> Unit
) : SocketTv(onEvent) {
    override val abilities = setOf(TvAbility.POINTER, TvAbility.TEXT, TvAbility.APPS, TvAbility.CHANNELS, TvAbility.LONG_PRESS)

    private var asked = false
    private var typing = false

    override fun run() {
        val name = URLEncoder.encode(Base64.getEncoder().encodeToString(clientName.toByteArray(Charsets.UTF_8)), "UTF-8")
        val path = "/api/v2/channels/samsung.remote.control?name=$name"
        val tls = TvTls(null, secret.pin.ifBlank { null })
        val link = try {
            val token = if (secret.token.isBlank()) "" else "&token=" + URLEncoder.encode(secret.token, "UTF-8")
            WebSocket.connect(host, securePort, path + token, tls, CONNECT_MS, PERMISSION_MS)
        } catch (e: javax.net.ssl.SSLException) {
            throw e
        } catch (e: IOException) {
            // Models of 2016 and older firmware have no secure port.
            WebSocket.connect(host, plainPort, path, null, CONNECT_MS, PERMISSION_MS)
        }
        socket = link
        if (closed) return
        reason = TvError.REFUSED
        if (secret.token.isBlank()) event(TvEvent.NeedsPermission)
        var ready = false
        while (true) {
            val message = Json.obj(link.receive() ?: break)
            val data = message.obj("data")
            when (message.text("event")) {
                "ms.channel.connect" -> {
                    val token = data.text("token").ifBlank { data.int("token")?.toString().orEmpty() }
                    val shown = tls.peer?.let { TvTls.fingerprint(it) }.orEmpty()
                    val next = secret.copy(token = token.ifBlank { secret.token }, pin = shown)
                    if (next != secret) event(TvEvent.Paired(next))
                    ready = true
                    reason = TvError.LOST
                    link.timeout(0)
                    event(TvEvent.Ready(null))
                    if (!asked) {
                        asked = true
                        emit("ed.installedApp.get", null)
                    }
                }
                "ms.channel.unauthorized", "ms.channel.timeOut" -> {
                    reason = TvError.REFUSED
                    return
                }
                "ed.installedApp.get" -> {
                    val apps = data.objects("data").mapNotNull { app ->
                        val id = app.text("appId")
                        if (id.isBlank()) null else TvApp(id, app.text("name").ifBlank { id }, (app.int("app_type") ?: 2).toString() + ":" + id)
                    }
                    if (apps.isNotEmpty()) publish(state.copy(apps = apps))
                }
                "ms.remote.imeEnd", "ms.remote.imeStart" -> typing = false
            }
        }
        if (!ready) reason = TvError.REFUSED
    }

    private fun emit(event: String, data: Map<String, Any?>?) {
        val params = linkedMapOf<String, Any?>("event" to event, "to" to "host")
        if (data != null) params["data"] = data
        send(mapOf("method" to "ms.channel.emit", "params" to params))
    }

    private fun control(params: Map<String, Any?>) = send(mapOf("method" to "ms.remote.control", "params" to params))

    private fun key(command: String, name: String) =
        control(linkedMapOf("Cmd" to command, "DataOfCmd" to name, "Option" to "false", "TypeOfRemote" to "SendRemoteKey"))

    override fun press(key: TvKey) = key("Click", nameOf(key))

    override fun hold(key: TvKey, down: Boolean) = key(if (down) "Press" else "Release", nameOf(key))

    override fun move(dx: Int, dy: Int) = control(
        linkedMapOf("Cmd" to "Move", "Position" to linkedMapOf("x" to dx, "y" to dy, "Time" to "0"), "TypeOfRemote" to "ProcessMouseDevice")
    )

    override fun click() = control(linkedMapOf("Cmd" to "LeftClick", "TypeOfRemote" to "ProcessMouseDevice"))

    override fun scroll(notches: Int) = repeat(minOf(kotlin.math.abs(notches), 5)) { press(if (notches > 0) TvKey.UP else TvKey.DOWN) }

    /** The TV replaces the whole field with what it gets. */
    override fun text(text: String) {
        if (!typing) {
            typing = true
            send(mapOf("method" to "ms.channel.emit", "params" to linkedMapOf("event" to "custom.remote.textReceived", "to" to "broadcast")))
        }
        val encoded = Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
        control(linkedMapOf("Cmd" to encoded, "DataOfCmd" to "base64", "TypeOfRemote" to "SendInputString"))
    }

    override fun edit(old: String, new: String) = text(new)

    fun endText() {
        typing = false
        control(mapOf("TypeOfRemote" to "SendInputEnd"))
    }

    override fun launch(app: TvApp) {
        val type = app.launch.substringBefore(':', "2")
        emit(
            "ed.apps.launch",
            linkedMapOf("action_type" to if (type == "2") "DEEP_LINK" else "NATIVE_LAUNCH", "appId" to app.id, "metaTag" to "")
        )
    }

    override fun open(url: String) =
        emit("ed.apps.launch", linkedMapOf("action_type" to "NATIVE_LAUNCH", "appId" to "org.tizen.browser", "metaTag" to url))

    companion object {
        const val SECURE_PORT = 8002
        const val PLAIN_PORT = 8001

        /** The TV shows its question for about half a minute. */
        private const val PERMISSION_MS = 45_000

        fun nameOf(key: TvKey): String = "KEY_" + when (key) {
            TvKey.POWER -> "POWER"
            TvKey.HOME -> "HOME"
            TvKey.BACK -> "RETURN"
            TvKey.MENU, TvKey.SETTINGS -> "MENU"
            TvKey.INFO -> "INFO"
            TvKey.GUIDE -> "GUIDE"
            TvKey.INPUT -> "SOURCE"
            TvKey.EXIT -> "EXIT"
            TvKey.UP -> "UP"
            TvKey.DOWN -> "DOWN"
            TvKey.LEFT -> "LEFT"
            TvKey.RIGHT -> "RIGHT"
            TvKey.OK, TvKey.ENTER -> "ENTER"
            TvKey.VOLUME_UP -> "VOLUP"
            TvKey.VOLUME_DOWN -> "VOLDOWN"
            TvKey.MUTE -> "MUTE"
            TvKey.CHANNEL_UP -> "CHUP"
            TvKey.CHANNEL_DOWN -> "CHDOWN"
            TvKey.PLAY_PAUSE -> "PLAY_BACK"
            TvKey.STOP -> "STOP"
            TvKey.REWIND, TvKey.PREVIOUS -> "REWIND"
            TvKey.FORWARD, TvKey.NEXT -> "FF"
            TvKey.D0, TvKey.D1, TvKey.D2, TvKey.D3, TvKey.D4, TvKey.D5, TvKey.D6, TvKey.D7, TvKey.D8, TvKey.D9 -> (key.ordinal - TvKey.D0.ordinal).toString()
            TvKey.RED -> "RED"
            TvKey.GREEN -> "GREEN"
            TvKey.YELLOW -> "YELLOW"
            TvKey.BLUE -> "CYAN"
            TvKey.SUBTITLES -> "CAPTION"
            TvKey.BACKSPACE -> "RETURN"
        }
    }
}
