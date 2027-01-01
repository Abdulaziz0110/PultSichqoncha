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
import uz.pult.engine.PcSecret
import uz.pult.engine.PcWindow
import uz.pult.engine.PointerAction
import uz.pult.engine.PowerAction
import uz.pult.engine.ScreenPoint
import uz.pult.engine.SwipeDirection
import uz.pult.engine.TextTyper
import uz.pult.engine.TouchPoint
import uz.pult.engine.TouchpadEngine
import uz.pult.engine.tv.FoundTv
import uz.pult.engine.tv.TvApp
import uz.pult.engine.tv.TvKey
import uz.pult.sichqoncha.AppContainer
import uz.pult.sichqoncha.bt.BtAppUiState
import uz.pult.sichqoncha.cast.CastManager
import uz.pult.sichqoncha.data.AppSettings
import uz.pult.sichqoncha.data.Device
import uz.pult.sichqoncha.data.MyButton
import uz.pult.sichqoncha.data.QuickLink
import uz.pult.sichqoncha.data.VolumeKeysMode
import uz.pult.sichqoncha.data.toAirConfig
import uz.pult.sichqoncha.data.toConfig
import uz.pult.sichqoncha.hid.HidUiState
import uz.pult.sichqoncha.hid.PairedDevice
import uz.pult.sichqoncha.link.InputTransport
import uz.pult.sichqoncha.link.LinkKind
import uz.pult.sichqoncha.link.LinkState
import uz.pult.sichqoncha.link.PcVolume
import uz.pult.sichqoncha.net.NetUiState
import uz.pult.sichqoncha.net.Waker
import uz.pult.sichqoncha.share.ShareManager
import uz.pult.sichqoncha.share.ShareUiState
import uz.pult.sichqoncha.tv.TvUiState
import uz.pult.sichqoncha.update.News
import uz.pult.sichqoncha.update.Updater

/** Last picture of the computer screen; [blocked] while Windows does not allow pictures. */
data class ScreenUiState(val bitmap: Bitmap? = null, val blocked: Boolean = false)

enum class ProgramUpdate { NONE, RUNNING, DONE, FAILED }

/** Something was removed; [putBack] undoes it. */
class Removed(val name: String, val putBack: () -> Unit)

class MainViewModel(private val container: AppContainer) : ViewModel() {
    private val hub = container.hub
    private val hid = container.hid
    private val btApp = container.btApp
    private val net = container.net
    private val tv = container.tv
    private val settingsStore = container.settings
    private val share: ShareManager = container.share
    val cast: CastManager = container.cast
    val updater: Updater = container.updater
    val news: News = container.news

    val link: StateFlow<LinkState> = hub.state
    val sent: SharedFlow<Unit> = hub.sent
    val hidState: StateFlow<HidUiState> = hid.state
    val btAppState: StateFlow<BtAppUiState> = btApp.state
    val netState: StateFlow<NetUiState> = net.state
    val tvState: StateFlow<TvUiState> = tv.state
    val settings: StateFlow<AppSettings> = settingsStore.state
    val shareState: StateFlow<ShareUiState> = share.state
    val devices: StateFlow<List<Device>> = settingsStore.devices
    val links: StateFlow<List<QuickLink>> = settingsStore.links
    val buttons: StateFlow<List<MyButton>> = settingsStore.buttons

    /** What the program on the connected computer can do; null without the program (or with an old one). */
    val pcInfo: StateFlow<PcInfo?> = hub.inbox.info
    val pcVolume: StateFlow<PcVolume?> = hub.inbox.volume
    val pcWindows: StateFlow<List<PcWindow>?> = hub.inbox.windows
    val clipboard: SharedFlow<String> = hub.inbox.clipboard

    private val _screen = MutableStateFlow(ScreenUiState())
    val screen: StateFlow<ScreenUiState> = _screen.asStateFlow()

    /** Files arrived from another app ("Share"): the files page must be opened. */
    private val _openFiles = MutableStateFlow(false)
    val openFiles: StateFlow<Boolean> = _openFiles.asStateFlow()

    private val _paired = MutableStateFlow<List<PairedDevice>>(emptyList())
    val paired: StateFlow<List<PairedDevice>> = _paired.asStateFlow()

    private val _skipped = MutableStateFlow(0)
    val skippedChars: StateFlow<Int> = _skipped.asStateFlow()

    private val _programUpdate = MutableStateFlow(ProgramUpdate.NONE)
    val programUpdate: StateFlow<ProgramUpdate> = _programUpdate.asStateFlow()

    private val _removed = MutableStateFlow<Removed?>(null)

    /** What was removed last, for a moment: it can still be put back. */
    val removed: StateFlow<Removed?> = _removed.asStateFlow()

    private var airActive = false
    private var density = 1f
    private var touchpad = TouchpadEngine(settingsStore.state.value.toConfig(density))
    private var air = AirMouseEngine(settingsStore.state.value.toAirConfig())

    init {
        viewModelScope.launch {
            hub.inbox.updated.collect { ok -> _programUpdate.value = if (ok) ProgramUpdate.DONE else ProgramUpdate.FAILED }
        }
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
    }

    fun lastSection(kind: String): String = settingsStore.lastSection(kind)
    fun saveSection(kind: String, section: String) = settingsStore.saveLastSection(kind, section)

    fun setControlVisible(visible: Boolean) {
        hub.controlVisible = visible
    }

    fun report(): String = container.report()

    // ------------------------------------------------------------------ devices

    fun use(device: Device) = hub.use(device)
    fun disconnect() = hub.disconnect()
    fun forget(device: Device) {
        if (link.value.deviceId == device.id) hub.disconnect()
        settingsStore.forget(device.id)
        _removed.value = Removed(device.name) { settingsStore.remember(device) }
    }

    fun undoRemoved() {
        _removed.value?.putBack?.invoke()
        _removed.value = null
    }

    fun removedSeen() {
        _removed.value = null
    }

    fun rename(device: Device, name: String) {
        if (name.isNotBlank()) settingsStore.change(device.id) { it.copy(name = name.trim().take(40)) }
    }

    /** Asks the network card of a device that is off to switch it on. */
    fun wake(device: Device) {
        val mac = device.mac ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { Waker.wake(mac) }
            hub.use(device)
        }
    }

    /** While the app is open, the device used last may connect again by itself. */
    fun onAppVisible() {
        hub.resume()
        updater.opened()
    }

    fun onAppHidden() {
        hub.pause()
        updater.closed()
    }

    // ------------------------------------------------------------------ Bluetooth (no program)

    fun phoneName(): String? = hid.phoneName()
    fun startHid() {
        hid.start()
        refreshPaired()
    }

    fun restartHid() {
        hid.stop()
        hid.start()
    }

    fun refreshBluetooth() {
        hid.refresh()
        refreshPaired()
    }

    fun refreshPaired() {
        viewModelScope.launch { _paired.value = withContext(Dispatchers.Default) { hid.pairedDevices() } }
    }

    fun connectHid(address: String) {
        net.disconnect()
        tv.disconnect()
        hid.connect(address)
    }

    fun cancelHidConnect() = hid.cancelConnect()

    /** Forgets the pairing on the phone so that the other device can pair again as with a mouse. */
    fun forgetPairing(address: String): Boolean = hid.forget(address).also { refreshPaired() }

    // ------------------------------------------------------------------ Bluetooth + PC program

    fun startBtApp() = btApp.start()
    fun stopBtApp() = btApp.stop()

    // ------------------------------------------------------------------ computers in the network

    fun discoverComputers() = net.discover()

    /** [hostText] is "ip" or "ip:port". */
    fun connectNetwork(hostText: String, code: String) {
        val target = NetProtocol.parseHostPort(hostText)
        if (target == null) net.reportBadAddress() else {
            tv.disconnect()
            hid.disconnect()
            net.connect(target.host, target.port, code)
        }
    }

    fun isCode(text: String): Boolean = PcSecret.isValid(text)

    /** Hands out the PC program over HTTP and waits for it to connect. */
    fun startQuick() {
        tv.disconnect()
        share.start()
        net.startListening(settingsStore.phoneSecret())
    }

    /** Lets the connected program replace itself with the one inside this app. */
    fun updateProgram() {
        if (_programUpdate.value == ProgramUpdate.RUNNING) return
        _programUpdate.value = ProgramUpdate.RUNNING
        share.updateProgram()
        viewModelScope.launch {
            delay(PROGRAM_UPDATE_MS)
            _programUpdate.update { if (it == ProgramUpdate.RUNNING) ProgramUpdate.FAILED else it }
        }
    }

    // ------------------------------------------------------------------ TVs

    fun searchTvs() = tv.search()
    fun connectTv(found: FoundTv) {
        net.disconnect()
        hid.disconnect()
        tv.connect(found)
    }

    fun connectTvAt(host: String) {
        net.disconnect()
        hid.disconnect()
        tv.connectTo(host)
    }

    fun enterTvCode(code: String) = tv.enterCode(code)
    fun cancelTv() = tv.disconnect()
    fun launch(app: TvApp) {
        tv.launch(app)
        hub.spark()
    }

    fun tvKey(key: TvKey) {
        hub.send()?.tvKey(key)
    }

    fun tvHold(key: TvKey, down: Boolean) {
        if (link.value.kind == LinkKind.TV) tv.hold(key, down) else if (down) tvKey(key)
        if (down) hub.spark()
    }

    // ------------------------------------------------------------------ files

    fun startSharing() = share.start()
    fun stopSharing() = share.stop()
    fun answerVisitor(id: String, allow: Boolean) = share.answerVisitor(id, allow)
    fun programFileName(): String = share.programFileName()
    suspend fun programForSharing(): Uri? = share.programForSharing()
    suspend fun saveProgram(uri: Uri): Boolean = share.saveProgram(uri)
    fun refreshAddresses() = share.refreshAddresses()
    fun addFiles(uris: List<Uri>) = share.addFiles(uris)
    fun removeFile(id: String) = share.removeFile(id)
    fun sendFileToPc(id: String, open: Boolean) = share.sendToPc(id, open)

    fun receiveSharedFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        share.addFiles(uris)
        _openFiles.value = true
    }

    fun filesOpened() {
        _openFiles.value = false
    }

    // ------------------------------------------------------------------ programs, windows, clipboard, power

    fun open(target: String) = hub.open(target)

    /** False when [target] is neither a site nor the name of a program. */
    fun addLink(name: String, target: String): Boolean {
        val normalized = PcProtocol.normalizeTarget(target) ?: return false
        val shown = name.trim().ifBlank { normalized.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/') }
        settingsStore.addLink(QuickLink(shown.take(40), normalized))
        return true
    }

    fun removeLink(link: QuickLink) {
        settingsStore.removeLink(link)
        _removed.value = Removed(link.name) { settingsStore.addLink(link) }
    }

    fun askWindows() = hub.sendProgram(PcProtocol.GET_WINDOWS)
    fun window(window: PcWindow, close: Boolean) {
        hub.sendProgram(PcProtocol.window(window.id, close))
        hub.spark()
    }

    fun askVolume() = hub.sendProgram(PcProtocol.GET_VOLUME)
    fun setVolume(level: Int) = hub.setVolume(level)
    fun toggleMute() {
        val now = pcVolume.value
        if (now == null) media(ConsumerKeys.MUTE) else {
            hub.inbox.expectVolume(now.level, !now.muted)
            hub.sendProgram(PcProtocol.mute(!now.muted))
            hub.spark()
        }
    }

    fun sendClipboard(text: String): Boolean = hub.sendProgram(PcProtocol.setClipboard(text)).also { hub.spark() }
    fun requestClipboard(): Boolean = hub.sendProgram(PcProtocol.GET_CLIPBOARD)
    fun power(action: PowerAction, seconds: Int = 0) = hub.power(action, seconds)
    fun setPcAutostart(on: Boolean) {
        hub.sendProgram(PcProtocol.autostart(on))
    }

    // ------------------------------------------------------------------ own buttons

    fun run(button: MyButton) = hub.run(button)
    fun saveButton(button: MyButton) = settingsStore.saveButton(button)
    fun removeButton(button: MyButton) {
        settingsStore.removeButton(button.id)
        _removed.value = Removed(button.name) { settingsStore.saveButton(button) }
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
                    val bitmap = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(answer.jpeg, 0, answer.jpeg.size) }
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
            is PointerAction.Click -> {
                t.click(action.button.mask)
                hub.spark()
            }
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

    /** Scroll wheel: [notches] positive = up. */
    fun scrollBy(notches: Int) {
        if (notches != 0) hub.transport()?.sendMouse(0, 0, notches, 0)
    }

    fun buttonDown(button: MouseButton) {
        hub.send()?.setButton(button.mask, true)
    }

    fun buttonUp(button: MouseButton) {
        hub.transport()?.setButton(button.mask, false)
    }

    fun holdKey(usage: Int, down: Boolean) {
        (if (down) hub.send() else hub.transport())?.holdKey(usage, down)
    }

    fun click(button: MouseButton) {
        hub.send()?.click(button.mask)
    }

    fun setAirActive(active: Boolean) {
        if (airActive == active) return
        airActive = active
        air.reset()
    }

    fun onGyro(rateX: Float, rateZ: Float, dtSec: Float) {
        if (!airActive) return
        val move = air.onGyro(rateX, rateZ, dtSec) ?: return
        hub.transport()?.sendMouse(move.dx, move.dy, 0, 0)
    }

    fun stroke(modifiers: Int, usage: Int) = hub.queueStroke(KeyStroke(modifiers, usage))

    fun media(usage: Int) {
        hub.send()?.sendConsumer(usage)
    }

    /** Sends the difference between the previous and the new text of the field. */
    fun liveEdit(old: String, new: String) {
        if (link.value.kind == LinkKind.TV) {
            tv.edit(old, new)
            hub.spark()
            return
        }
        val edit = TextTyper.edit(old, new)
        repeat(edit.deletions) { hub.queueStroke(KeyStroke(0, Keys.BACKSPACE)) }
        typeText(edit.added)
    }

    /** Types text on the other device (also what was said by voice). */
    fun typeText(text: String) {
        val skipped = hub.queueText(text)
        if (skipped > 0) _skipped.update { it + skipped }
    }

    fun clearSkipped() {
        _skipped.value = 0
    }

    fun volumeKeysActive(): Boolean = hub.controlVisible && link.value.connected && settings.value.volumeKeys != VolumeKeysMode.OFF

    /** Phone volume buttons while the remote is open. Returns true when the key was used. */
    fun onVolumeKey(up: Boolean): Boolean {
        if (!hub.controlVisible || !link.value.connected) return false
        when (settings.value.volumeKeys) {
            VolumeKeysMode.OFF -> return false
            VolumeKeysMode.VOLUME -> media(if (up) ConsumerKeys.VOLUME_UP else ConsumerKeys.VOLUME_DOWN)
            VolumeKeysMode.SLIDES -> hub.queueStroke(KeyStroke(0, if (up) Keys.LEFT else Keys.RIGHT))
        }
        return true
    }

    private companion object {
        const val FRAME_QUALITY = 55
        const val FRAME_TIMEOUT_MS = 6_000L
        const val FRAME_RETRY_MS = 700L
        const val MIN_FRAME_MS = 45L
        const val PROGRAM_UPDATE_MS = 90_000L
    }
}
