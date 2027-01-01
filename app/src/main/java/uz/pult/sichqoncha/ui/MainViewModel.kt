package uz.pult.sichqoncha.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import uz.pult.engine.AirMouseEngine
import uz.pult.engine.ConsumerKeys
import uz.pult.engine.KeyStroke
import uz.pult.engine.Keys
import uz.pult.engine.Modifiers
import uz.pult.engine.MouseButton
import uz.pult.engine.NetProtocol
import uz.pult.engine.PcInfo
import uz.pult.engine.PcMessage
import uz.pult.engine.PcProtocol
import uz.pult.engine.PointerAction
import uz.pult.engine.PowerAction
import uz.pult.engine.ScreenPoint
import uz.pult.engine.SwipeDirection
import uz.pult.engine.TextTyper
import uz.pult.engine.TouchPoint
import uz.pult.engine.TouchpadEngine
import uz.pult.sichqoncha.AppContainer
import uz.pult.sichqoncha.bt.BtAppUiState
import uz.pult.sichqoncha.data.AppSettings
import uz.pult.sichqoncha.data.QuickLink
import uz.pult.sichqoncha.data.SavedPc
import uz.pult.sichqoncha.data.VolumeKeysMode
import uz.pult.sichqoncha.data.toAirConfig
import uz.pult.sichqoncha.data.toConfig
import uz.pult.sichqoncha.hid.HidUiState
import uz.pult.sichqoncha.hid.PairedDevice
import uz.pult.sichqoncha.link.InputTransport
import uz.pult.sichqoncha.link.LinkKind
import uz.pult.sichqoncha.link.LinkState
import uz.pult.sichqoncha.net.NetStatus
import uz.pult.sichqoncha.net.NetUiState
import uz.pult.sichqoncha.net.Waker
import uz.pult.sichqoncha.share.ShareManager
import uz.pult.sichqoncha.share.ShareUiState

class MainViewModel(container: AppContainer) : ViewModel() {
    private val hub = container.hub
    private val hid = container.hid
    private val btApp = container.btApp
    private val net = container.net
    private val settingsStore = container.settings
    private val share: ShareManager = container.share

    val link: StateFlow<LinkState> = hub.state
    val hidState: StateFlow<HidUiState> = hid.state
    val btAppState: StateFlow<BtAppUiState> = btApp.state
    val netState: StateFlow<NetUiState> = net.state
    val settings: StateFlow<AppSettings> = settingsStore.state
    val shareState: StateFlow<ShareUiState> = share.state
    val computers: StateFlow<List<SavedPc>> = settingsStore.computers
    val links: StateFlow<List<QuickLink>> = settingsStore.links

    /** What the program on the connected computer can do; null without the program (or with an old one). */
    val pcInfo: StateFlow<PcInfo?> = hub.inbox.info
    val clipboard: SharedFlow<String> = hub.inbox.clipboard

    private val _screen = MutableStateFlow(ScreenUiState())
    val screen: StateFlow<ScreenUiState> = _screen.asStateFlow()

    private val _wake = MutableStateFlow(WakeStatus.NONE)
    val wakeStatus: StateFlow<WakeStatus> = _wake.asStateFlow()

    /** Files arrived from another app ("Share"): the files screen must be opened. */
    private val _openFiles = MutableStateFlow(false)
    val openFiles: StateFlow<Boolean> = _openFiles.asStateFlow()

    private val _paired = MutableStateFlow<List<PairedDevice>>(emptyList())
    val paired: StateFlow<List<PairedDevice>> = _paired.asStateFlow()

    private val _skipped = MutableStateFlow(0)
    val skippedChars: StateFlow<Int> = _skipped.asStateFlow()

    private val _airActive = MutableStateFlow(false)
    val airActive: StateFlow<Boolean> = _airActive.asStateFlow()

    private var density = 1f
    private var touchpad = TouchpadEngine(settingsStore.state.value.toConfig(density))
    private var air = AirMouseEngine(settingsStore.state.value.toAirConfig())
    private var pendingHost = ""
    private var pendingCode = ""

    init {
        viewModelScope.launch {
            net.state.collect { state ->
                if (state.status == NetStatus.CONNECTED) {
                    if (state.incoming) {
                        settingsStore.saveQuickPaired()
                    } else if (pendingHost.isNotEmpty()) {
                        settingsStore.saveLastHost(pendingHost, pendingCode)
                    }
                    _wake.value = WakeStatus.NONE
                }
            }
        }
        viewModelScope.launch {
            combine(net.state, hub.inbox.info) { state, info -> state to info }.distinctUntilChanged().collect { (state, info) ->
                val address = state.address
                if (state.status == NetStatus.CONNECTED && info != null && address != null) rememberComputer(state, info, address)
            }
        }
    }

    private fun rememberComputer(state: NetUiState, info: PcInfo, address: String) {
        settingsStore.rememberComputer(
            SavedPc(
                name = state.hostName ?: return,
                host = address,
                code = if (state.incoming || pendingCode == settingsStore.phoneCode()) "" else pendingCode,
                mac = info.mac,
                lastSeen = System.currentTimeMillis()
            )
        )
    }

    fun setDensity(value: Float) {
        if (value > 0f && value != density) {
            density = value
            touchpad = TouchpadEngine(settingsStore.state.value.toConfig(density))
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        settingsStore.update(transform)
        touchpad = TouchpadEngine(settingsStore.state.value.toConfig(density))
        air = AirMouseEngine(settingsStore.state.value.toAirConfig())
        hub.refreshAutoConnect()
    }

    fun savedHost(): String = settingsStore.lastHost()
    fun savedCode(): String = settingsStore.lastCode()
    fun savedTab(): Int = settingsStore.lastTab()
    fun saveTab(tab: Int) = settingsStore.saveLastTab(tab)

    fun setControlVisible(visible: Boolean) {
        hub.controlVisible = visible
    }

    // ------------------------------------------------------------------ Bluetooth (no PC program)
    fun phoneName(): String? = hid.phoneName()

    fun startHid() {
        hub.refreshAutoConnect()
        hid.start()
        refreshPaired()
    }

    fun stopHid() = hid.stop()

    fun refreshBluetooth() {
        hid.refresh()
        refreshPaired()
    }

    fun refreshPaired() {
        _paired.value = hid.pairedDevices()
    }

    fun connectHid(address: String) {
        hid.connect(address)
    }

    fun cancelHidConnect() = hid.cancelConnect()

    /** Forgets the pairing on the phone so that the computer can pair again as with a mouse. */
    fun forgetHost(address: String): Boolean {
        val ok = hid.forget(address)
        refreshPaired()
        return ok
    }

    // ------------------------------------------------------------------ Bluetooth + PC program
    fun startBtApp() = btApp.start()
    fun stopBtApp() = btApp.stop()

    // ------------------------------------------------------------------ network
    fun discoverComputers() = net.discover()

    /** [hostText] is "ip" or "ip:port". */
    fun connectNetwork(hostText: String, code: String) {
        val target = NetProtocol.parseHostPort(hostText)
        if (target == null) {
            net.reportBadAddress()
            return
        }
        pendingHost = hostText.trim()
        pendingCode = code
        net.connect(target.host, target.port, code)
    }

    fun disconnectNetwork() = net.disconnect()

    /** Connects to a computer from the list: it may call the phone, and the phone calls it at the same time. */
    fun connectSaved(pc: SavedPc) {
        val code = pc.code.ifBlank { settingsStore.phoneCode() }
        pendingHost = pc.host
        pendingCode = code
        _wake.value = WakeStatus.NONE
        net.startListening(settingsStore.phoneCode())
        net.connect(pc.host, NetProtocol.TCP_PORT, code)
    }

    fun forgetSaved(pc: SavedPc) = settingsStore.forgetComputer(pc.id)

    /** Asks the network card of a computer that is off to switch it on, then waits for its program. */
    fun wakeSaved(pc: SavedPc) {
        val mac = pc.mac ?: return
        net.startListening(settingsStore.phoneCode())
        viewModelScope.launch {
            val sent = withContext(Dispatchers.IO) { Waker.wake(mac) }
            _wake.value = if (sent) WakeStatus.SENT else WakeStatus.FAILED
        }
    }

    // ------------------------------------------------------------------ quick connect and files
    /** Hands out the PC program over HTTP and waits for it to connect. */
    fun startQuick() {
        share.start()
        net.startListening(settingsStore.phoneCode())
    }

    fun startSharing() = share.start()

    fun answerVisitor(id: String, allow: Boolean) = share.answerVisitor(id, allow)

    fun programFileName(): String = share.programFileName()

    suspend fun programForSharing(): Uri? = share.programForSharing()

    suspend fun saveProgram(uri: Uri): Boolean = share.saveProgram(uri)

    fun stopSharing() = share.stop()

    fun refreshAddresses() = share.refreshAddresses()

    fun addFiles(uris: List<Uri>) = share.addFiles(uris)

    fun removeFile(id: String) = share.removeFile(id)

    fun sendFileToPc(id: String, open: Boolean) = share.sendToPc(id, open)

    /** Opens the phone's page in the browser of a Windows computer that uses the phone as its keyboard. */
    fun openPageOnComputer(address: String) = hub.openOnWindows(address)

    // ------------------------------------------------------------------ programs, clipboard, power
    fun addLink(name: String, target: String): Boolean {
        val normalized = PcProtocol.normalizeTarget(target) ?: return false
        val shown = name.trim().ifBlank { normalized.removePrefix("https://").removePrefix("http://").removePrefix("www.") }
        settingsStore.addLink(QuickLink(shown.take(40), normalized))
        return true
    }

    fun removeLink(link: QuickLink) = settingsStore.removeLink(link)

    /** Opens a site or program: directly with the PC program, otherwise by typing it into Win+R. */
    fun open(target: String) {
        if (pcInfo.value != null) hub.sendProgram(PcProtocol.run(target)) else hub.openOnWindows(target)
    }

    fun sendClipboard(text: String): Boolean = hub.sendProgram(PcProtocol.setClipboard(text))

    fun requestClipboard(): Boolean = hub.sendProgram(PcProtocol.GET_CLIPBOARD)

    fun power(action: PowerAction, seconds: Int = 0) {
        if (pcInfo.value != null) {
            hub.sendProgram(PcProtocol.power(action, seconds))
            return
        }
        // Without the program Windows is asked through the keyboard.
        when (action) {
            PowerAction.LOCK -> hub.queueStroke(KeyStroke(Modifiers.GUI, Keys.L))
            PowerAction.SLEEP -> hub.openOnWindows("rundll32.exe powrprof.dll,SetSuspendState 0,1,0")
            PowerAction.RESTART -> hub.openOnWindows("shutdown /r /t $seconds")
            PowerAction.SHUTDOWN -> hub.openOnWindows("shutdown /s /t $seconds")
            PowerAction.CANCEL -> hub.openOnWindows("shutdown /a")
            PowerAction.SCREEN_OFF -> Unit
        }
    }

    fun setPcAutostart(on: Boolean) {
        hub.sendProgram(PcProtocol.autostart(on))
    }

    // ------------------------------------------------------------------ screen of the computer
    /** Shows the screen of the computer until the caller is cancelled. The next picture is asked for after the last. */
    suspend fun watchScreen(maxWidth: Int) {
        val frames = hub.inbox.frames
        while (true) {
            val started = SystemClock.elapsedRealtime()
            while (frames.tryReceive().isSuccess) Unit
            if (!hub.sendProgram(PcProtocol.requestFrame(maxWidth, FRAME_QUALITY, _screen.value.bitmap == null))) {
                delay(FRAME_RETRY_MS)
                continue
            }
            when (val answer = withTimeoutOrNull(FRAME_TIMEOUT_MS) { frames.receive() }) {
                is PcMessage.Frame -> {
                    val bitmap = withContext(Dispatchers.Default) {
                        BitmapFactory.decodeByteArray(answer.jpeg, 0, answer.jpeg.size)
                    }
                    if (bitmap != null) _screen.value = ScreenUiState(bitmap)
                }
                PcMessage.NoFrame -> {
                    _screen.update { it.copy(blocked = true) }
                    delay(FRAME_RETRY_MS)
                }
                else -> Unit
            }
            val rest = MIN_FRAME_MS - (SystemClock.elapsedRealtime() - started)
            if (rest > 0) delay(rest)
        }
    }

    /** Forgets the last picture: it must not appear when another computer is shown later. */
    fun screenClosed() {
        _screen.value = ScreenUiState()
    }

    fun moveTo(point: ScreenPoint) {
        hub.sendProgram(PcProtocol.moveTo(point.x, point.y))
    }

    fun clickAt(point: ScreenPoint, button: MouseButton) {
        moveTo(point)
        click(button)
    }

    fun receiveSharedFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        share.addFiles(uris)
        _openFiles.value = true
    }

    fun filesOpened() {
        _openFiles.value = false
    }

    /** While the app is open, a computer that was connected before may connect again by itself. */
    fun onAppVisible() {
        if (settingsStore.quickPaired() && settings.value.autoReconnect) net.startListening(settingsStore.phoneCode())
    }

    fun onAppHidden() {
        if (netState.value.status != NetStatus.CONNECTED && !shareState.value.running) net.stopListening()
    }

    /** Ends the current link (keeps the Bluetooth mouse profile ready for the next connection). */
    fun disconnect() {
        when (link.value.kind) {
            LinkKind.NETWORK -> net.disconnect()
            LinkKind.BLUETOOTH_APP -> btApp.stop()
            LinkKind.BLUETOOTH -> hid.disconnect()
            null -> Unit
        }
    }

    fun stopAll() = hub.stopAll()

    // ------------------------------------------------------------------ input
    fun onTouch(points: List<TouchPoint>, timeMs: Long) {
        val actions = touchpad.onFrame(points, timeMs)
        val t = hub.transport() ?: return
        for (action in actions) apply(t, action)
    }

    private fun apply(t: InputTransport, action: PointerAction) {
        when (action) {
            is PointerAction.Move -> t.sendMouse(action.dx, action.dy, 0, 0)
            is PointerAction.Scroll -> t.sendMouse(0, 0, action.vertical, action.horizontal)
            is PointerAction.ButtonDown -> t.setButton(action.button.mask, true)
            is PointerAction.ButtonUp -> t.setButton(action.button.mask, false)
            is PointerAction.Click -> t.click(action.button.mask)
            is PointerAction.Zoom -> {
                t.holdKey(Keys.LEFT_CTRL, true)
                t.sendMouse(0, 0, action.notches, 0)
                t.holdKey(Keys.LEFT_CTRL, false)
            }
            is PointerAction.Swipe -> hub.queueStroke(
                when (action.direction) {
                    SwipeDirection.UP -> KeyStroke(Modifiers.GUI, Keys.TAB)
                    SwipeDirection.DOWN -> KeyStroke(Modifiers.GUI, Keys.D)
                    SwipeDirection.LEFT, SwipeDirection.RIGHT -> KeyStroke(Modifiers.ALT, Keys.TAB)
                }
            )
        }
    }

    /** Scroll strip: [notches] positive = up. */
    fun scrollBy(notches: Int) {
        if (notches != 0) hub.transport()?.sendMouse(0, 0, notches, 0)
    }

    fun buttonDown(button: MouseButton) {
        hub.transport()?.setButton(button.mask, true)
    }

    fun buttonUp(button: MouseButton) {
        hub.transport()?.setButton(button.mask, false)
    }

    fun holdKey(usage: Int, down: Boolean) {
        hub.transport()?.holdKey(usage, down)
    }

    fun click(button: MouseButton) {
        hub.transport()?.click(button.mask)
    }

    fun setAirActive(active: Boolean) {
        if (_airActive.value == active) return
        _airActive.value = active
        air.reset()
    }

    fun onGyro(rateX: Float, rateZ: Float, dtSec: Float) {
        if (!_airActive.value) return
        val move = air.onGyro(rateX, rateZ, dtSec) ?: return
        hub.transport()?.sendMouse(move.dx, move.dy, 0, 0)
    }

    fun sendAction(action: KeyAction) {
        if (action.consumer) {
            hub.transport()?.sendConsumer(action.usage)
        } else {
            hub.queueStroke(KeyStroke(action.modifiers, action.usage))
        }
    }

    /** Sends the difference between the previous and the new text field content to the computer. */
    fun liveEdit(old: String, new: String) {
        val edit = TextTyper.edit(old, new)
        repeat(edit.deletions) { hub.queueStroke(KeyStroke(0, Keys.BACKSPACE)) }
        typeText(edit.added)
    }

    /** Types text on the computer (also what was said by voice). */
    fun typeText(text: String) {
        if (text.isEmpty()) return
        if (hub.transport()?.supportsUnicodeText == true) {
            hub.queueText(text)
        } else {
            val plan = TextTyper.plan(text)
            if (plan.skipped > 0) _skipped.update { it + plan.skipped }
            for (stroke in plan.strokes) hub.queueStroke(stroke)
        }
    }

    fun clearSkipped() {
        _skipped.value = 0
    }

    fun volumeKeysActive(): Boolean =
        hub.controlVisible && link.value.connected && settings.value.volumeKeys != VolumeKeysMode.OFF

    /** Phone volume buttons while the control screen is open. Returns true when the key was used. */
    fun onVolumeKey(up: Boolean): Boolean {
        if (!hub.controlVisible || !link.value.connected) return false
        when (settings.value.volumeKeys) {
            VolumeKeysMode.OFF -> return false
            VolumeKeysMode.VOLUME -> hub.transport()?.sendConsumer(if (up) ConsumerKeys.VOLUME_UP else ConsumerKeys.VOLUME_DOWN)
            VolumeKeysMode.SLIDES -> hub.queueStroke(KeyStroke(0, if (up) Keys.LEFT else Keys.RIGHT))
        }
        return true
    }

    /** Runs a blocking Bluetooth query off the main thread. */
    fun refreshPairedAsync() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.Default) { hid.pairedDevices() }
            _paired.value = list
        }
    }

    private companion object {
        const val FRAME_QUALITY = 55
        const val FRAME_TIMEOUT_MS = 6_000L
        const val FRAME_RETRY_MS = 700L
        const val MIN_FRAME_MS = 45L
    }
}

/** Last picture of the computer screen; [blocked] while Windows does not allow pictures. */
data class ScreenUiState(val bitmap: Bitmap? = null, val blocked: Boolean = false)

enum class WakeStatus { NONE, SENT, FAILED }
