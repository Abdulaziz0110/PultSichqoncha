package uz.pult.sichqoncha.tv

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uz.pult.engine.tv.AndroidTv
import uz.pult.engine.tv.AndroidTvPairing
import uz.pult.engine.tv.ComputerKey
import uz.pult.engine.tv.FoundTv
import uz.pult.engine.tv.LgTv
import uz.pult.engine.tv.SamsungTv
import uz.pult.engine.tv.TvAbility
import uz.pult.engine.tv.TvApp
import uz.pult.engine.tv.TvError
import uz.pult.engine.tv.TvEvent
import uz.pult.engine.tv.TvFinder
import uz.pult.engine.tv.TvKey
import uz.pult.engine.tv.TvKind
import uz.pult.engine.tv.TvRemote
import uz.pult.engine.tv.TvState
import uz.pult.sichqoncha.data.Device
import uz.pult.sichqoncha.data.DeviceKind
import uz.pult.sichqoncha.data.SettingsStore
import uz.pult.sichqoncha.link.InputTransport

enum class TvStatus {
    IDLE, CONNECTING,

    /** The TV shows six characters that must be typed on the phone. */
    NEEDS_CODE,
    CHECKING_CODE,

    /** The TV asks its viewer whether the phone may control it. */
    NEEDS_PERMISSION,
    CONNECTED
}

data class TvUiState(
    val status: TvStatus = TvStatus.IDLE,
    val device: Device? = null,
    val tv: TvState = TvState(),
    val abilities: Set<TvAbility> = emptySet(),
    val error: TvError = TvError.NONE,
    /** True while a link that was lost is being opened again. */
    val again: Boolean = false,
    val searching: Boolean = false,
    /** False until the first search has ended. */
    val searched: Boolean = false,
    val found: List<FoundTv> = emptyList()
)

/** The phone as the remote control of a smart TV in the same Wi-Fi network. */
class TvLink(
    context: Context,
    private val settings: SettingsStore,
    private val find: (Int) -> List<FoundTv> = { TvFinder.search(it) },
    /** Other ports are used only by tests. */
    private val pairingPort: Int = AndroidTv.PAIRING_PORT
) : InputTransport {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val generation = AtomicInteger()
    private val _state = MutableStateFlow(TvUiState())
    val state: StateFlow<TvUiState> = _state.asStateFlow()

    @Volatile
    private var remote: TvRemote? = null

    @Volatile
    private var pairing: AndroidTvPairing? = null
    private var job: Job? = null

    override val supportsUnicodeText: Boolean = true

    // ------------------------------------------------------------------ finding

    fun search() {
        if (_state.value.searching) return
        _state.update { it.copy(searching = true) }
        scope.launch {
            val lock = appContext.getSystemService(WifiManager::class.java)?.createMulticastLock(TAG)
            val list = withContext(Dispatchers.IO) {
                try {
                    lock?.setReferenceCounted(false)
                    lock?.acquire()
                    find(SEARCH_MS)
                } finally {
                    if (lock?.isHeld == true) lock.release()
                }
            }
            _state.update { it.copy(searching = false, searched = true, found = list) }
        }
    }

    /** Connects to a TV at an address the user typed; the kind is found out first. */
    fun connectTo(host: String) {
        val gen = restart(null)
        job = scope.launch {
            val found = withContext(Dispatchers.IO) { TvFinder.probe(host.trim()) }
            if (generation.get() != gen) return@launch
            if (found == null) _state.update { it.copy(status = TvStatus.IDLE, error = TvError.UNREACHABLE) } else connect(found)
        }
    }

    // ------------------------------------------------------------------ connecting

    fun connect(found: FoundTv) {
        val known = settings.device(found.id)
        connect(
            (known ?: Device(found.id, DeviceKind.of(found.kind), found.name, mac = macOf(found)))
                .copy(name = found.name, host = found.host, port = found.port)
        )
    }

    private fun macOf(found: FoundTv): String? = found.id.substringAfter("samsung:", "").takeIf { it.split(':').size == 6 }

    fun connect(device: Device) {
        val gen = restart(device)
        job = scope.launch(Dispatchers.IO) {
            // A new Android TV first has to show its code; a known one is called directly.
            if (device.kind == DeviceKind.ANDROID_TV && device.pin.isBlank()) pair(gen, device) else open(gen, device)
        }
    }

    private fun restart(device: Device?): Int {
        val gen = generation.incrementAndGet()
        job?.cancel()
        closeLink()
        _state.update { it.copy(status = TvStatus.CONNECTING, device = device, tv = TvState(apps = device?.apps.orEmpty()), abilities = emptySet(), error = TvError.NONE, again = false) }
        return gen
    }

    private fun pair(gen: Int, device: Device) {
        val next = AndroidTvPairing(device.host, pairingPort, settings.tvIdentity(), phoneName())
        pairing = next
        try {
            next.start()
            if (generation.get() == gen) _state.update { it.copy(status = TvStatus.NEEDS_CODE) }
        } catch (e: IOException) {
            Log.i(TAG, "Pairing failed: " + e.message)
            failed(gen, TvError.UNREACHABLE)
        }
    }

    fun enterCode(code: String) {
        val device = _state.value.device ?: return
        val current = pairing ?: return
        val gen = generation.get()
        _state.update { it.copy(status = TvStatus.CHECKING_CODE, error = TvError.NONE) }
        job = scope.launch(Dispatchers.IO) {
            val right = try {
                current.finish(code.trim().uppercase())
            } catch (e: IOException) {
                Log.i(TAG, "The TV refused the code: " + e.message)
                false
            }
            current.close()
            if (generation.get() != gen) return@launch
            if (right) {
                _state.update { it.copy(status = TvStatus.CONNECTING) }
                open(gen, device)
            } else {
                // The TV has closed its window: a new code is needed.
                _state.update { it.copy(error = TvError.WRONG_CODE) }
                pair(gen, device)
            }
        }
    }

    private fun open(gen: Int, device: Device) {
        val onEvent: (TvEvent) -> Unit = { onEvent(gen, it) }
        val next = when (device.kind) {
            DeviceKind.SAMSUNG_TV -> SamsungTv(device.host, phoneName(), device.tvSecret, if (device.port > 0) device.port else SamsungTv.SECURE_PORT, onEvent = onEvent)
            DeviceKind.LG_TV -> LgTv(device.host, device.tvSecret, if (device.port > 0) device.port else LgTv.SECURE_PORT, onEvent = onEvent)
            else -> AndroidTv(device.host, if (device.port > 0) device.port else AndroidTv.REMOTE_PORT, settings.tvIdentity(), device.tvSecret, onEvent)
        }
        if (generation.get() != gen) return
        remote = next
        _state.update { it.copy(abilities = next.abilities) }
        when (next) {
            is AndroidTv -> next.start()
            is SamsungTv -> next.start()
            is LgTv -> next.start()
        }
    }

    private fun onEvent(gen: Int, event: TvEvent) {
        if (generation.get() != gen) return
        when (event) {
            TvEvent.NeedsCode -> Unit
            TvEvent.NeedsPermission -> _state.update { it.copy(status = TvStatus.NEEDS_PERMISSION) }
            is TvEvent.Paired -> _state.update { s ->
                s.copy(device = s.device?.copy(secret = event.secret.token, pin = event.secret.pin, mac = event.secret.mac.ifBlank { s.device.mac }))
            }.also { if (_state.value.status == TvStatus.CONNECTED) rememberDevice() }
            is TvEvent.Ready -> {
                _state.update { it.copy(status = TvStatus.CONNECTED, error = TvError.NONE, again = false) }
                attempts = 0
                rememberDevice()
            }
            is TvEvent.State -> {
                _state.update { it.copy(tv = merged(it.device, event.state)) }
                learnApps()
            }
            is TvEvent.Closed -> onClosed(gen, event.reason)
        }
    }

    private var attempts = 0

    private fun onClosed(gen: Int, reason: TvError) {
        remote = null
        val device = _state.value.device
        val known = device != null && settings.device(device.id) != null
        // TVs drop the link now and then; a TV that was used before is called again a few times.
        if (device != null && known && (reason == TvError.LOST || (reason == TvError.UNREACHABLE && attempts > 0)) && attempts < RETRY_MS.size) {
            val pause = RETRY_MS[attempts++]
            _state.update { it.copy(status = TvStatus.CONNECTING, again = true) }
            job = scope.launch(Dispatchers.IO) {
                delay(pause)
                if (generation.get() == gen) open(gen, settings.device(device.id) ?: device)
            }
            return
        }
        attempts = 0
        failed(gen, reason)
    }

    private fun failed(gen: Int, reason: TvError) {
        if (generation.get() != gen) return
        _state.update { it.copy(status = TvStatus.IDLE, error = reason, again = false) }
    }

    private fun rememberDevice() {
        val device = _state.value.device ?: return
        settings.remember(device.copy(seen = System.currentTimeMillis(), apps = device.apps))
    }

    /** Apps the TV tells about one by one join the ones known from earlier. */
    private fun merged(device: Device?, next: TvState): TvState {
        val fresh = next.apps.map { it.id }.toSet()
        return next.copy(apps = (next.apps + device?.apps.orEmpty().filter { it.id !in fresh }).take(MAX_APPS))
    }

    private fun learnApps() {
        val s = _state.value
        val device = s.device ?: return
        if (s.tv.apps == device.apps) return
        _state.update { it.copy(device = it.device?.copy(apps = s.tv.apps)) }
        if (s.status == TvStatus.CONNECTED) settings.change(device.id) { it.copy(apps = s.tv.apps) }
    }

    fun disconnect() {
        generation.incrementAndGet()
        job?.cancel()
        closeLink()
        attempts = 0
        _state.update { it.copy(status = TvStatus.IDLE, error = TvError.NONE, tv = TvState(), abilities = emptySet(), again = false) }
    }

    /** Ending an encrypted link still writes to the network: Android does not allow that on the thread of the screen. */
    private fun closeLink() {
        val r = remote
        val p = pairing
        remote = null
        pairing = null
        if (r == null && p == null) return
        scope.launch(Dispatchers.IO) {
            r?.close()
            p?.close()
        }
    }

    private fun phoneName(): String = Build.MODEL.ifBlank { "Pult Sichqoncha" }

    // ------------------------------------------------------------------ input

    override fun tvKey(key: TvKey) {
        remote?.press(key)
    }

    fun hold(key: TvKey, down: Boolean) {
        remote?.hold(key, down)
    }

    fun launch(app: TvApp) {
        remote?.launch(app)
    }

    fun openUrl(url: String) {
        remote?.open(url)
    }

    fun volume(level: Int) {
        remote?.volume(level)
    }

    fun edit(old: String, new: String) {
        remote?.edit(old, new)
    }

    override fun sendMouse(dx: Int, dy: Int, wheel: Int, pan: Int) {
        val r = remote ?: return
        if (dx != 0 || dy != 0) r.move(dx, dy)
        if (wheel != 0) r.scroll(wheel)
    }

    override fun setButton(mask: Int, down: Boolean) {
        if (!down) click(mask)
    }

    override fun click(mask: Int) {
        val r = remote ?: return
        if (mask == 1) r.click() else r.press(TvKey.BACK)
    }

    override fun tapKey(modifiers: Int, usage: Int) {
        ComputerKey.toTv(modifiers, usage)?.let { tvKey(it) }
    }

    override fun holdKey(usage: Int, down: Boolean) {
        ComputerKey.toTv(0, usage)?.let { hold(it, down) }
    }

    override fun sendConsumer(usage: Int) {
        ComputerKey.mediaToTv(usage)?.let { tvKey(it) }
    }

    override fun typeText(text: String) {
        remote?.text(text)
    }

    private companion object {
        const val TAG = "TvLink"
        const val SEARCH_MS = 2500
        const val MAX_APPS = 40
        val RETRY_MS = longArrayOf(500, 2_000, 5_000, 10_000, 20_000)
    }
}
