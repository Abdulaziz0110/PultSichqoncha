package uz.pult.sichqoncha.link

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import uz.pult.engine.ConsumerKeys
import uz.pult.engine.KeyStroke
import uz.pult.engine.Keys
import uz.pult.engine.Modifiers
import uz.pult.engine.NetProtocol
import uz.pult.engine.PcInfo
import uz.pult.engine.PcProtocol
import uz.pult.engine.PowerAction
import uz.pult.engine.TextTyper
import uz.pult.engine.tv.TvKey
import uz.pult.sichqoncha.bt.BtAppLink
import uz.pult.sichqoncha.bt.BtAppStatus
import uz.pult.sichqoncha.data.Device
import uz.pult.sichqoncha.data.DeviceKind
import uz.pult.sichqoncha.data.MyButton
import uz.pult.sichqoncha.data.SettingsStore
import uz.pult.sichqoncha.data.Step
import uz.pult.sichqoncha.hid.HidController
import uz.pult.sichqoncha.hid.HidStatus
import uz.pult.sichqoncha.net.NetLink
import uz.pult.sichqoncha.net.NetStatus
import uz.pult.sichqoncha.net.NetUiState
import uz.pult.sichqoncha.service.PultService
import uz.pult.sichqoncha.share.ShareManager
import uz.pult.sichqoncha.tv.TvLink
import uz.pult.sichqoncha.tv.TvStatus

enum class LinkKind { NETWORK, BLUETOOTH, BLUETOOTH_APP, TV }

enum class LinkPhase {
    OFF, CONNECTING,

    /** The computer does not answer; it will connect by itself as soon as its program runs. */
    WAITING,
    CONNECTED
}

/** The active connection, whichever way it was made. */
data class LinkState(
    val phase: LinkPhase = LinkPhase.OFF,
    val kind: LinkKind? = null,
    val name: String? = null,
    /** Id of the device in the list of known devices, when it is there. */
    val deviceId: String? = null,
    /** Nobody in the network can read what is sent. */
    val sealed: Boolean = true,
    /** True while something is running that the foreground service must keep alive. */
    val busy: Boolean = false,
    /** True while the file and program server of the phone runs. */
    val sharing: Boolean = false
) {
    val connected: Boolean get() = phase == LinkPhase.CONNECTED
}

private sealed interface KeyJob {
    data class Stroke(val stroke: KeyStroke) : KeyJob
    data class Text(val text: String) : KeyJob
    data class Pause(val millis: Long) : KeyJob
    class Action(val run: () -> Unit) : KeyJob
}

/**
 * Owns the ways to reach a device, picks the connected one for input, keeps the foreground service running while
 * anything is active and paces key strokes (computers lose keys that arrive too fast over Bluetooth).
 */
class LinkHub(
    private val context: Context,
    private val settings: SettingsStore,
    val hid: HidController,
    val btApp: BtAppLink,
    val net: NetLink,
    val tv: TvLink,
    private val share: ShareManager,
    val inbox: PcInbox
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val keyJobs = Channel<KeyJob>(Channel.UNLIMITED)

    /** Id of the device the user wants to control. */
    private val wanted = MutableStateFlow<String?>(null)

    private val _sent = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Something was sent to the device: the cord in the header shows a spark. */
    val sent: SharedFlow<Unit> = _sent.asSharedFlow()

    private val links = combine(hid.state, btApp.state, net.state, tv.state) { h, b, n, t ->
        val busy = h.status == HidStatus.READY || h.status == HidStatus.CONNECTING || h.status == HidStatus.CONNECTED ||
            b.status == BtAppStatus.LISTENING || b.status == BtAppStatus.CONNECTED || n.status != NetStatus.IDLE || t.status != TvStatus.IDLE
        when {
            n.status == NetStatus.CONNECTED -> LinkState(LinkPhase.CONNECTED, LinkKind.NETWORK, n.hostName, sealed = n.sealed, busy = busy)
            t.status == TvStatus.CONNECTED -> LinkState(LinkPhase.CONNECTED, LinkKind.TV, t.device?.name, t.device?.id, busy = busy)
            b.status == BtAppStatus.CONNECTED -> LinkState(LinkPhase.CONNECTED, LinkKind.BLUETOOTH_APP, b.pcName, busy = busy)
            h.status == HidStatus.CONNECTED -> LinkState(LinkPhase.CONNECTED, LinkKind.BLUETOOTH, h.hostName, "bt:" + h.hostAddress, busy = busy)
            n.status == NetStatus.CONNECTING -> LinkState(LinkPhase.CONNECTING, LinkKind.NETWORK, n.hostName, busy = busy)
            t.status != TvStatus.IDLE -> LinkState(LinkPhase.CONNECTING, LinkKind.TV, t.device?.name, t.device?.id, busy = busy)
            h.status == HidStatus.CONNECTING -> LinkState(LinkPhase.CONNECTING, LinkKind.BLUETOOTH, h.hostName, "bt:" + h.hostAddress, busy = busy)
            n.listening -> LinkState(LinkPhase.WAITING, LinkKind.NETWORK, busy = busy)
            else -> LinkState(busy = busy)
        }
    }

    val state: StateFlow<LinkState> = combine(links, share.state, wanted, settings.devices) { link, s, want, devices ->
        val id = link.deviceId ?: when (link.phase) {
            LinkPhase.CONNECTED -> devices.firstOrNull { it.kind == DeviceKind.PC && it.name == link.name && link.kind == LinkKind.NETWORK }?.id
            LinkPhase.CONNECTING, LinkPhase.WAITING -> want
            LinkPhase.OFF -> null
        }
        // Waiting is only worth a word when the user chose a computer.
        val target = devices.firstOrNull { it.id == id }
        val phase = if (link.phase == LinkPhase.WAITING && target?.kind != DeviceKind.PC) LinkPhase.OFF else link.phase
        link.copy(phase = phase, deviceId = id, name = link.name ?: target?.name, busy = link.busy || s.running, sharing = s.running)
    }.stateIn(scope, SharingStarted.Eagerly, LinkState())

    /** What the program on the connected computer told about itself; nothing while a TV or plain Bluetooth is controlled. */
    val computer: StateFlow<PcInfo?> = combine(state, inbox.info) { link, info -> info.takeIf { link.connected && (link.kind == LinkKind.NETWORK || link.kind == LinkKind.BLUETOOTH_APP) } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /** A TV is showing something from this phone. */
    var casting: () -> Boolean = { false }

    private var idle: Job? = null

    @Volatile
    private var lastUsed = 0L

    /** True while the remote is visible (the phone volume keys are then redirected). */
    @Volatile
    var controlVisible: Boolean = false

    init {
        net.allowOpenPrograms = { settings.devices.value.none { it.kind == DeviceKind.PC && it.safe } }
        scope.launch { runJobs() }
        scope.launch {
            state.map { it.busy }.distinctUntilChanged().collect { busy -> if (busy) startService() else stopService() }
        }
        scope.launch {
            combine(net.state, inbox.info) { n, info -> n to info }.distinctUntilChanged().collect { (n, info) ->
                if (n.status == NetStatus.CONNECTED && info != null) rememberComputer(n, info)
            }
        }
        scope.launch {
            hid.state.map { Triple(it.status, it.hostAddress, it.hostName) }.distinctUntilChanged().collect { (status, address, name) ->
                if (status == HidStatus.CONNECTED && address != null) {
                    val id = "bt:$address"
                    val shown = settings.device(id)?.name?.takeIf { it != address } ?: name ?: address
                    settings.remember(Device(id, DeviceKind.BLUETOOTH, shown, address, seen = System.currentTimeMillis()))
                }
            }
        }
    }

    private fun rememberComputer(n: NetUiState, info: PcInfo) {
        val name = n.hostName ?: return
        val own = settings.phoneSecret()
        val known = settings.devices.value.firstOrNull { it.kind == DeviceKind.PC && (it.mac != null && it.mac == info.mac || it.name == name) }
        if (n.incoming) settings.saveQuickPaired()
        settings.remember(
            Device(
                id = known?.id ?: ("pc:" + (info.mac ?: name)), kind = DeviceKind.PC, name = name,
                host = n.address.orEmpty(), secret = if (n.incoming || n.secret == own) "" else n.secret, mac = info.mac ?: known?.mac,
                safe = n.sealed, seen = System.currentTimeMillis()
            )
        )
        wanted.value = known?.id ?: ("pc:" + (info.mac ?: name))
    }

    // ------------------------------------------------------------------ choosing a device

    /** Connects to [device] and lets go of whatever was connected before. */
    fun use(device: Device) {
        wanted.value = device.id
        net.clearError()
        when (device.kind) {
            DeviceKind.PC -> {
                tv.disconnect()
                hid.disconnect()
                // The program may call the phone while the phone calls the program: whoever is faster wins.
                net.startListening(settings.phoneSecret())
                if (device.host.isNotBlank()) net.connect(device.host, NetProtocol.TCP_PORT, device.secret.ifBlank { settings.phoneSecret() }, device.safe, device.name)
            }
            DeviceKind.BLUETOOTH -> {
                tv.disconnect()
                net.disconnect()
                hid.autoConnectAddress = device.host
                if (hid.state.value.status == HidStatus.READY || hid.state.value.status == HidStatus.CONNECTED) hid.connect(device.host) else hid.start()
            }
            DeviceKind.ANDROID_TV, DeviceKind.SAMSUNG_TV, DeviceKind.LG_TV -> {
                net.disconnect()
                hid.disconnect()
                tv.connect(device)
            }
        }
    }

    /** The app came to the front: the device used last is connected again. */
    fun resume() {
        idle?.cancel()
        if (!settings.state.value.autoReconnect || state.value.phase == LinkPhase.CONNECTED || state.value.phase == LinkPhase.CONNECTING) return
        val last = settings.devices.value.firstOrNull() ?: return
        use(last)
    }

    /** The app went to the background: only what is connected stays. */
    fun pause() {
        if (net.state.value.status != NetStatus.CONNECTED && !share.state.value.running) net.stopListening()
        idle?.cancel()
        idle = scope.launch {
            lastUsed = SystemClock.elapsedRealtime()
            while (true) {
                delay(IDLE_CHECK_MS)
                stopIfUnused()
            }
        }
    }

    /** The battery matters: what nobody used for a while behind a closed app is let go. Opening the app connects again. */
    fun stopIfUnused() {
        if (share.state.value.running || casting() || !state.value.busy) return
        val limit = if (state.value.connected) IDLE_CONNECTED_MS else IDLE_WAITING_MS
        if (SystemClock.elapsedRealtime() - lastUsed >= limit) stopAll()
    }

    /** Ends the current link; nothing reconnects by itself until the user asks for it. */
    fun disconnect() {
        wanted.value = null
        net.disconnect()
        tv.disconnect()
        if (btApp.state.value.status == BtAppStatus.CONNECTED) btApp.stop()
        hid.disconnect()
    }

    // ------------------------------------------------------------------ input

    fun transport(): InputTransport? = when (state.value.kind.takeIf { state.value.connected }) {
        LinkKind.NETWORK -> net
        LinkKind.BLUETOOTH_APP -> btApp
        LinkKind.BLUETOOTH -> hid
        LinkKind.TV -> tv
        null -> null
    }

    /** The transport for something the user just did; the cord shows that it was sent. */
    fun send(): InputTransport? = transport()?.also { spark() }

    fun spark() {
        lastUsed = SystemClock.elapsedRealtime()
        if (state.value.connected) _sent.tryEmit(Unit)
    }

    private suspend fun runJobs() {
        for (job in keyJobs) {
            val t = transport()
            when (job) {
                is KeyJob.Stroke -> {
                    t?.tapKey(job.stroke.modifiers, job.stroke.usage)
                    spark()
                    delay(if (t === hid) HID_KEY_DELAY_MS else NET_KEY_DELAY_MS)
                }
                is KeyJob.Text -> {
                    t?.typeText(job.text)
                    spark()
                }
                is KeyJob.Pause -> delay(job.millis)
                is KeyJob.Action -> {
                    job.run()
                    spark()
                }
            }
        }
    }

    fun queueStroke(stroke: KeyStroke) {
        keyJobs.trySend(KeyJob.Stroke(stroke))
    }

    /** Types [text]; returns how many characters this link can not type. */
    fun queueText(text: String): Int {
        if (text.isEmpty()) return 0
        if (transport()?.supportsUnicodeText != false) {
            keyJobs.trySend(KeyJob.Text(text))
            return 0
        }
        val plan = TextTyper.plan(text)
        for (stroke in plan.strokes) queueStroke(stroke)
        return plan.skipped
    }

    /** Opens [target] on a Windows computer without the program: Win+R, the address, Enter. */
    private fun typeIntoRun(target: String) {
        queueStroke(KeyStroke(Modifiers.GUI, Keys.R))
        keyJobs.trySend(KeyJob.Pause(RUN_DIALOG_MS))
        for (stroke in TextTyper.plan(target).strokes) queueStroke(stroke)
        queueStroke(KeyStroke(0, Keys.ENTER))
    }

    /** Opens a site or a program on whatever is connected. */
    fun open(target: String) {
        when {
            state.value.kind == LinkKind.TV -> tv.openUrl(target)
            computer.value != null -> sendProgram(PcProtocol.run(target))
            else -> typeIntoRun(target)
        }
        spark()
    }

    fun power(action: PowerAction, seconds: Int = 0) {
        when {
            state.value.kind == LinkKind.TV -> tv.tvKey(TvKey.POWER)
            computer.value != null -> sendProgram(PcProtocol.power(action, seconds))
            // Without the program Windows is asked through the keyboard.
            else -> when (action) {
                PowerAction.LOCK -> queueStroke(KeyStroke(Modifiers.GUI, Keys.L))
                PowerAction.SLEEP -> typeIntoRun("rundll32.exe powrprof.dll,SetSuspendState 0,1,0")
                PowerAction.RESTART -> typeIntoRun("shutdown /r /t $seconds")
                PowerAction.SHUTDOWN -> typeIntoRun("shutdown /s /t $seconds")
                PowerAction.CANCEL -> typeIntoRun("shutdown /a")
                PowerAction.SCREEN_OFF -> Unit
            }
        }
        spark()
    }

    fun setVolume(level: Int) {
        if (state.value.kind == LinkKind.TV) tv.volume(level) else {
            inbox.expectVolume(level, false)
            sendProgram(PcProtocol.setVolume(level))
        }
        spark()
    }

    /** Sends a command to the PC program; false when the device is connected without the program. */
    fun sendProgram(line: String): Boolean = (transport() as? ProgramLink)?.sendLine(line) == true

    /** Does the steps of a button one after another. */
    fun run(button: MyButton) {
        for (step in button.steps) {
            when (step) {
                is Step.Press -> queueStroke(KeyStroke(step.modifiers, step.usage))
                is Step.Media -> keyJobs.trySend(KeyJob.Action { transport()?.sendConsumer(step.usage) })
                is Step.Open -> keyJobs.trySend(KeyJob.Action { open(step.target) })
                is Step.Type -> queueText(step.text)
                is Step.Wait -> keyJobs.trySend(KeyJob.Pause(step.seconds * 1000L))
                is Step.Volume -> keyJobs.trySend(KeyJob.Action { volumeTo(step.level) })
                is Step.Power -> keyJobs.trySend(KeyJob.Action { power(step.action, POWER_GRACE_SECONDS) })
            }
            keyJobs.trySend(KeyJob.Pause(STEP_PAUSE_MS))
        }
    }

    /** Without the program the volume has no number: it is turned down to zero and up again in steps of two. */
    private fun volumeTo(level: Int) {
        if (computer.value?.hasVolume == true || state.value.kind == LinkKind.TV) {
            setVolume(level)
            return
        }
        repeat(50) { transport()?.sendConsumer(ConsumerKeys.VOLUME_DOWN) }
        repeat(level / 2) { transport()?.sendConsumer(ConsumerKeys.VOLUME_UP) }
    }

    /** Ends everything (notification "Stop" button). */
    fun stopAll() {
        share.stop()
        disconnect()
        btApp.stop()
        hid.stop()
    }

    private fun startService() {
        val intent = Intent(context, PultService::class.java)
        try {
            context.startForegroundService(intent)
        } catch (e: IllegalStateException) {
            // Starting a foreground service from the background is not allowed on Android 12+;
            // the connection still works while the app is open.
            Log.w(TAG, "Cannot start the foreground service", e)
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot start the foreground service", e)
        }
    }

    private fun stopService() {
        try {
            context.stopService(Intent(context, PultService::class.java))
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Cannot stop the service", e)
        }
    }

    private companion object {
        const val TAG = "LinkHub"
        const val HID_KEY_DELAY_MS = 12L
        const val NET_KEY_DELAY_MS = 2L
        const val RUN_DIALOG_MS = 900L
        const val STEP_PAUSE_MS = 120L
        const val POWER_GRACE_SECONDS = 10
        const val IDLE_CHECK_MS = 60_000L
        const val IDLE_WAITING_MS = 5 * 60_000L
        const val IDLE_CONNECTED_MS = 45 * 60_000L
    }
}
