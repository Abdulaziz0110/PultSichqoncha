package uz.pult.engine.tv

import java.io.IOException
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import uz.pult.engine.WakeOnLan

/** LG TVs with webOS (since 2014): keys and pointer over a second WebSocket, the rest as requests over the first. */
class LgTv(
    private val host: String,
    private val secret: TvSecret,
    private val securePort: Int = SECURE_PORT,
    private val plainPort: Int = PLAIN_PORT,
    onEvent: (TvEvent) -> Unit
) : SocketTv(onEvent) {
    override val abilities = setOf(TvAbility.POINTER, TvAbility.TEXT, TvAbility.APPS, TvAbility.VOLUME_LEVEL, TvAbility.CHANNELS)

    private val numbers = AtomicInteger()
    private val answers = HashMap<String, (Map<String, Any?>) -> Unit>()

    @Volatile
    private var pointer: WebSocket? = null
    private val tls = TvTls(null, secret.pin.ifBlank { null })

    override fun run() {
        val link = try {
            WebSocket.connect(host, securePort, "/", tls, CONNECT_MS, PERMISSION_MS)
        } catch (e: javax.net.ssl.SSLException) {
            throw e
        } catch (e: IOException) {
            WebSocket.connect(host, plainPort, "/", null, CONNECT_MS, PERMISSION_MS)
        }
        socket = link
        if (closed) return
        reason = TvError.REFUSED
        link.send(registration(signed = true))
        while (true) {
            val message = Json.obj(link.receive() ?: break)
            val payload = message.obj("payload")
            val id = message.text("id")
            when {
                message.text("type") == "registered" -> onRegistered(link, payload.text("client-key"))
                id == REGISTER && message.text("type") == "error" -> {
                    // Old firmware wants the signed list of permissions, new firmware refuses it: both are tried.
                    if (triedUnsigned) return
                    triedUnsigned = true
                    link.send(registration(signed = false))
                }
                id == REGISTER && payload.text("pairingType") == "PROMPT" -> event(TvEvent.NeedsPermission)
                else -> synchronized(answers) { answers[id] }?.invoke(payload)
            }
        }
    }

    private var triedUnsigned = false

    private fun onRegistered(link: WebSocket, key: String) {
        val shown = tls.peer?.let { TvTls.fingerprint(it) }.orEmpty()
        val next = secret.copy(token = key.ifBlank { secret.token }, pin = shown)
        if (next != secret) event(TvEvent.Paired(next))
        reason = TvError.LOST
        link.timeout(0)
        request("com.webos.service.networkinput/getPointerInputSocket") { answer ->
            val path = answer.text("socketPath")
            if (path.isNotBlank()) thread(name = "lg-pointer", isDaemon = true) { openPointer(path) }
        }
        request("audio/getVolume", subscribe = true) { onVolume(it) }
        request("com.webos.applicationManager/listLaunchPoints") { answer ->
            val apps = answer.objects("launchPoints").mapNotNull { app ->
                app.text("id").takeIf { it.isNotBlank() }?.let { TvApp(it, app.text("title").ifBlank { it }) }
            }
            if (apps.isNotEmpty()) publish(state.copy(apps = apps))
        }
        request("com.webos.service.connectionmanager/getinfo") { answer ->
            val mac = listOf("wiredInfo", "wifiInfo").map { answer.obj(it).text("macAddress") }.firstOrNull { WakeOnLan.parseMac(it) != null }
            if (mac != null && mac != next.mac) event(TvEvent.Paired(next.copy(mac = mac)))
        }
        request("com.webos.applicationManager/getForegroundAppInfo", subscribe = true) { answer ->
            publish(state.copy(app = answer.text("appId").ifBlank { null }))
        }
    }

    /** Models answer either {volume, muted} or {volumeStatus: {volume, muteStatus, maxVolume}}. */
    private fun onVolume(answer: Map<String, Any?>) {
        val status = answer.obj("volumeStatus")
        val level = status.int("volume") ?: answer.int("volume") ?: return
        val muted = status["muteStatus"] as? Boolean ?: answer["muted"] as? Boolean ?: false
        publish(state.copy(volume = level, volumeMax = status.int("maxVolume") ?: 100, muted = muted))
    }

    private fun openPointer(path: String) {
        val address = URI(path)
        val secure = address.scheme == "wss"
        val port = if (address.port > 0) address.port else if (secure) SECURE_PORT else PLAIN_PORT
        try {
            val opened = WebSocket.connect(
                host, port, address.rawPath + (address.rawQuery?.let { "?$it" } ?: ""),
                if (secure) TvTls(null, null) else null, CONNECT_MS, 0
            )
            pointer = opened
            if (closed) {
                opened.close()
                return
            }
            event(TvEvent.Ready(null))
            // Nothing interesting arrives here, but pings must be answered.
            while (opened.receive() != null) Unit
        } catch (e: IOException) {
            // Without the pointer no key works: the whole link is opened again.
        }
        socket?.close()
    }

    override fun onClose() {
        pointer?.close()
    }

    private fun request(uri: String, payload: Map<String, Any?> = emptyMap(), subscribe: Boolean = false, answer: ((Map<String, Any?>) -> Unit)? = null) {
        val id = "pult_" + numbers.incrementAndGet()
        if (answer != null) synchronized(answers) { answers[id] = answer }
        send(linkedMapOf("type" to if (subscribe) "subscribe" else "request", "id" to id, "uri" to "ssap://$uri", "payload" to payload))
    }

    private fun input(vararg lines: String) = later { pointer?.send(lines.joinToString("\n", postfix = "\n\n")) }

    override fun press(key: TvKey) {
        when (key) {
            TvKey.VOLUME_UP -> request("audio/volumeUp")
            TvKey.VOLUME_DOWN -> request("audio/volumeDown")
            TvKey.MUTE -> request("audio/setMute", mapOf("mute" to !state.muted))
            TvKey.PLAY_PAUSE -> {
                playing = !playing
                request(if (playing) "media.controls/play" else "media.controls/pause")
            }
            TvKey.BACKSPACE -> request("com.webos.service.ime/deleteCharacters", mapOf("count" to 1))
            TvKey.ENTER -> request("com.webos.service.ime/sendEnterKey")
            else -> input("type:button", "name:" + nameOf(key))
        }
    }

    private var playing = false

    override fun hold(key: TvKey, down: Boolean) {
        if (down) press(key)
    }

    override fun move(dx: Int, dy: Int) = input("type:move", "dx:$dx", "dy:$dy", "down:0")

    override fun click() = input("type:click")

    override fun scroll(notches: Int) = input("type:scroll", "dx:0", "dy:" + notches * 20)

    override fun text(text: String) = request("com.webos.service.ime/insertText", mapOf("text" to text, "replace" to 0))

    override fun volume(level: Int) = request("audio/setVolume", mapOf("volume" to level.coerceIn(0, 100)))

    override fun launch(app: TvApp) = request("system.launcher/launch", mapOf("id" to app.launch))

    override fun open(url: String) = request("system.launcher/open", mapOf("target" to url))

    private fun registration(signed: Boolean): String {
        val manifest = linkedMapOf<String, Any?>("appVersion" to "1.1", "manifestVersion" to 1)
        if (signed) {
            manifest["permissions"] = OPEN_PERMISSIONS
            manifest["signatures"] = listOf(linkedMapOf("signature" to SIGNATURE, "signatureVersion" to 1))
            manifest["signed"] = linkedMapOf(
                "appId" to "com.lge.test",
                "created" to "20140509",
                "localizedAppNames" to linkedMapOf(
                    "" to "LG Remote App",
                    "ko-KR" to "\uB9AC\uBAA8\uCEE8 \uC571",
                    "zxx-XX" to "\u041B\u0413 R\u044Dmot\u044D A\u041F\u041F"
                ),
                "localizedVendorNames" to linkedMapOf("" to "LG Electronics"),
                "permissions" to SIGNED_PERMISSIONS,
                "serial" to "2f930e2d2cfe083771f68e4fe7bb07",
                "vendorId" to "com.lge"
            )
        } else {
            manifest["permissions"] = (OPEN_PERMISSIONS + SIGNED_PERMISSIONS).distinct().sorted()
        }
        val payload = linkedMapOf<String, Any?>("forcePairing" to false, "manifest" to manifest, "pairingType" to "PROMPT")
        if (secret.token.isNotBlank()) payload["client-key"] = secret.token
        return Json.write(linkedMapOf("type" to "register", "id" to REGISTER, "payload" to payload))
    }

    companion object {
        const val SECURE_PORT = 3001
        const val PLAIN_PORT = 3000
        private const val REGISTER = "register_0"
        private const val PERMISSION_MS = 90_000

        private val OPEN_PERMISSIONS = listOf(
            "LAUNCH", "LAUNCH_WEBAPP", "APP_TO_APP", "CLOSE", "TEST_OPEN", "TEST_PROTECTED", "CONTROL_AUDIO", "CONTROL_DISPLAY",
            "CONTROL_INPUT_JOYSTICK", "CONTROL_INPUT_MEDIA_RECORDING", "CONTROL_INPUT_MEDIA_PLAYBACK", "CONTROL_INPUT_TV",
            "CONTROL_POWER", "CONTROL_TV_SCREEN", "READ_APP_STATUS", "READ_CURRENT_CHANNEL", "READ_INPUT_DEVICE_LIST",
            "READ_NETWORK_STATE", "READ_RUNNING_APPS", "READ_TV_CHANNEL_LIST", "WRITE_NOTIFICATION_TOAST", "READ_POWER_STATE",
            "READ_COUNTRY_INFO", "CONTROL_INPUT_TEXT", "CONTROL_MOUSE_AND_KEYBOARD", "READ_INSTALLED_APPS", "READ_SETTINGS"
        )
        private val SIGNED_PERMISSIONS = listOf(
            "TEST_SECURE", "CONTROL_INPUT_TEXT", "CONTROL_MOUSE_AND_KEYBOARD", "READ_INSTALLED_APPS", "READ_LGE_SDX",
            "READ_NOTIFICATIONS", "SEARCH", "WRITE_SETTINGS", "WRITE_NOTIFICATION_ALERT", "CONTROL_POWER", "READ_CURRENT_CHANNEL",
            "READ_RUNNING_APPS", "READ_UPDATE_INFO", "UPDATE_FROM_REMOTE_APP", "READ_LGE_TV_INPUT_EVENTS", "READ_TV_CURRENT_TIME"
        )

        /** Public signature of LG's sample remote app (Connect SDK, Apache License 2.0): webOS 1 to 5 ask for it. */
        private const val SIGNATURE =
            "eyJhbGdvcml0aG0iOiJSU0EtU0hBMjU2Iiwia2V5SWQiOiJ0ZXN0LXNpZ25pbmctY2VydCIsInNpZ25hdHVyZVZlcnNpb24iOjF9.hrVRgjCwX" +
            "VvE2OOSpDZ58hR+59aFNwYDyjQgKk3auukd7pcegmE2CzPCa0bJ0ZsRAcKkCTJrWo5iDzNhMBWRyaMOv5zWSrthlf7G128qvIlpMT0YNY+n/Fa" +
            "OHE73uLrS/g7swl3/qH/BGFG2Hu4RlL48eb3lLKqTt2xKHdCs6Cd4RMfJPYnzgvI4BNrFUKsjkcu+WD4OO2A27Pq1n50cMchmcaXadJhGrOqH5" +
            "YmHdOCj5NSHzJYrsW0HPlpuAx/ECMeIZYDh6RMqaFM2DXzdKX9NmmyqzJ3o/0lkk/N97gfVRLW5hA29yeAwaCViZNCP8iC9aO0q9fQojoa7NQn" +
            "Atw=="

        fun nameOf(key: TvKey): String = when (key) {
            TvKey.POWER -> "POWER"
            TvKey.HOME -> "HOME"
            TvKey.BACK -> "BACK"
            TvKey.MENU, TvKey.SETTINGS -> "MENU"
            TvKey.INFO -> "INFO"
            TvKey.GUIDE -> "GUIDE"
            TvKey.INPUT -> "INPUT_HUB"
            TvKey.EXIT -> "EXIT"
            TvKey.UP -> "UP"
            TvKey.DOWN -> "DOWN"
            TvKey.LEFT -> "LEFT"
            TvKey.RIGHT -> "RIGHT"
            TvKey.OK, TvKey.ENTER -> "ENTER"
            TvKey.VOLUME_UP -> "VOLUMEUP"
            TvKey.VOLUME_DOWN -> "VOLUMEDOWN"
            TvKey.MUTE -> "MUTE"
            TvKey.CHANNEL_UP -> "CHANNELUP"
            TvKey.CHANNEL_DOWN -> "CHANNELDOWN"
            TvKey.PLAY_PAUSE -> "PLAY"
            TvKey.STOP -> "STOP"
            TvKey.REWIND, TvKey.PREVIOUS -> "REWIND"
            TvKey.FORWARD, TvKey.NEXT -> "FASTFORWARD"
            TvKey.D0, TvKey.D1, TvKey.D2, TvKey.D3, TvKey.D4, TvKey.D5, TvKey.D6, TvKey.D7, TvKey.D8, TvKey.D9 -> (key.ordinal - TvKey.D0.ordinal).toString()
            TvKey.RED -> "RED"
            TvKey.GREEN -> "GREEN"
            TvKey.YELLOW -> "YELLOW"
            TvKey.BLUE -> "BLUE"
            TvKey.SUBTITLES -> "CC"
            TvKey.BACKSPACE -> "BACK"
        }
    }
}
