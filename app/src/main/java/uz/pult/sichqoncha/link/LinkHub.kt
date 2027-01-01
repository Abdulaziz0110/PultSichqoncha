package uz.pult.sichqoncha.link

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import uz.pult.engine.KeyStroke
import uz.pult.engine.Keys
import uz.pult.engine.Modifiers
import uz.pult.engine.TextTyper
import uz.pult.sichqoncha.bt.BtAppLink
import uz.pult.sichqoncha.bt.BtAppStatus
import uz.pult.sichqoncha.data.SettingsStore
import uz.pult.sichqoncha.hid.HidController
import uz.pult.sichqoncha.hid.HidStatus
import uz.pult.sichqoncha.net.NetLink
import uz.pult.sichqoncha.net.NetStatus
import uz.pult.sichqoncha.service.PultService
import uz.pult.sichqoncha.share.ShareManager

enum class LinkKind { BLUETOOTH, BLUETOOTH_APP, NETWORK }

/** The active connection to a computer, whichever way it was made. */
data class LinkState(
    val connected: Boolean = false,
    val kind: LinkKind? = null,
    val name: String? = null,
    /** True while something is running that the foreground service must keep alive. */
    val busy: Boolean = false,
    /** True while the file and program server of the phone runs. */
    val sharing: Boolean = false
)

private sealed interface KeyJob {
    data class Stroke(val stroke: KeyStroke) : KeyJob
    data class Text(val text: String) : KeyJob
    data class Pause(val millis: Long) : KeyJob
}

/**
 * Owns the three connection methods, picks the connected one for input, keeps the foreground service running while
 * anything is active and paces key strokes (computers lose keys that arrive too fast over Bluetooth).
 */
class LinkHub(
    private val context: Context,
    private val settings: SettingsStore,
    val hid: HidController,
    val btApp: BtAppLink,
    val net: NetLink,
    private val share: ShareManager,
    val inbox: PcInbox
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val keyJobs = Channel<KeyJob>(Channel.UNLIMITED)

    val state: StateFlow<LinkState> = combine(hid.state, btApp.state, net.state, share.state) { h, b, n, s ->
        val busy = h.status == HidStatus.READY || h.status == HidStatus.CONNECTING || h.status == HidStatus.CONNECTED ||
            b.status == BtAppStatus.LISTENING || b.status == BtAppStatus.CONNECTED ||
            n.status == NetStatus.CONNECTING || n.status == NetStatus.CONNECTED || s.running
        when {
            n.status == NetStatus.CONNECTED -> LinkState(true, LinkKind.NETWORK, n.hostName, busy, s.running)
            b.status == BtAppStatus.CONNECTED -> LinkState(true, LinkKind.BLUETOOTH_APP, b.pcName, busy, s.running)
            h.status == HidStatus.CONNECTED -> LinkState(true, LinkKind.BLUETOOTH, h.hostName, busy, s.running)
            else -> LinkState(busy = busy, sharing = s.running)
        }
    }.stateIn(scope, SharingStarted.Eagerly, LinkState())

    /** True while the control screen is visible (the phone volume keys are then redirected). */
    @Volatile
    var controlVisible: Boolean = false

    init {
        hid.autoConnectAddress = settings.lastHidHost().takeIf { it.isNotBlank() && settings.state.value.autoReconnect }
        hid.onHostConnected = { address -> settings.saveLastHidHost(address) }
        scope.launch {
            for (job in keyJobs) {
                val t = transport()
                when (job) {
                    is KeyJob.Stroke -> {
                        t?.tapKey(job.stroke.modifiers, job.stroke.usage)
                        delay(if (t === hid) HID_KEY_DELAY_MS else NET_KEY_DELAY_MS)
                    }
                    is KeyJob.Text -> t?.typeText(job.text)
                    is KeyJob.Pause -> delay(job.millis)
                }
            }
        }
        scope.launch {
            state.map { it.busy }.distinctUntilChanged().collect { busy ->
                if (busy) startService() else stopService()
            }
        }
    }

    fun transport(): InputTransport? = when (state.value.kind) {
        LinkKind.NETWORK -> net
        LinkKind.BLUETOOTH_APP -> btApp
        LinkKind.BLUETOOTH -> hid
        null -> null
    }

    fun queueStroke(stroke: KeyStroke) {
        keyJobs.trySend(KeyJob.Stroke(stroke))
    }

    fun queueText(text: String) {
        keyJobs.trySend(KeyJob.Text(text))
    }

    /** Opens [url] in the browser of a Windows computer: Win+R, the address, Enter. */
    fun openOnWindows(url: String) {
        queueStroke(KeyStroke(Modifiers.GUI, Keys.R))
        keyJobs.trySend(KeyJob.Pause(RUN_DIALOG_MS))
        for (stroke in TextTyper.plan(url).strokes) queueStroke(stroke)
        queueStroke(KeyStroke(0, Keys.ENTER))
    }

    /** Sends a command to the PC program; false when the computer is connected without the program. */
    fun sendProgram(line: String): Boolean = (transport() as? ProgramLink)?.sendLine(line) == true

    fun refreshAutoConnect() {
        hid.autoConnectAddress = settings.lastHidHost().takeIf { it.isNotBlank() && settings.state.value.autoReconnect }
    }

    /** Disconnects the computer and stops every connection method (notification "Stop" button). */
    fun stopAll() {
        share.stop()
        net.disconnect()
        btApp.stop()
        hid.disconnect()
        hid.stop()
    }

    private fun startService() {
        val intent = Intent(context, PultService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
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
    }
}
