package uz.pult.sichqoncha.hid

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import uz.pult.engine.HeldKeys
import uz.pult.engine.HidDescriptor
import uz.pult.engine.HidReports
import uz.pult.engine.TextTyper
import uz.pult.sichqoncha.link.InputTransport

enum class HidStatus {
    /** No Bluetooth adapter. */
    UNSUPPORTED,

    /** Android older than 9: the HID device profile does not exist. */
    OLD_ANDROID,
    NO_PERMISSION,
    BLUETOOTH_OFF,
    STOPPED,
    STARTING,

    /** The phone firmware does not offer the HID device profile (common on some MIUI builds). */
    NOT_AVAILABLE,

    /** The profile exists but refused to register the mouse/keyboard (another app may hold it). */
    REGISTER_FAILED,

    /** Registered: computers can connect to the phone as to a mouse and keyboard. */
    READY,
    CONNECTING,
    CONNECTED
}

enum class HidHint {
    NONE,

    /** Connecting took too long: the computer probably knows the phone only as a phone. */
    CONNECT_TIMEOUT,

    /** The computer refused or dropped the link right away. */
    REFUSED
}

data class HidUiState(
    val status: HidStatus = HidStatus.STOPPED,
    val hostName: String? = null,
    val hostAddress: String? = null,
    val hint: HidHint = HidHint.NONE,
    val log: List<LogEntry> = emptyList()
)

/** Diagnostic events shown in the connection log (texts live in strings.xml). */
enum class HidEvent {
    PROFILE_REQUEST, PROFILE_CONNECTED, PROFILE_MISSING, PROFILE_DISCONNECTED, PROXY_REFUSED, PROXY_TIMEOUT,
    REGISTER_ACCEPTED, REGISTER_REJECTED, REGISTERED, UNREGISTERED, AUTO_CONNECT,
    HOST_CONNECTING, HOST_CONNECTED, HOST_DISCONNECTING, HOST_DISCONNECTED,
    PROTOCOL_BOOT, PROTOCOL_REPORT, CABLE_UNPLUG, TIMEOUT, NEED_START, CONNECT_SENT, CONNECT_REJECTED,
    BAD_ADDRESS, FORGOT, FORGET_FAILED, STOPPED, SEND_FAILED
}

data class LogEntry(val time: String, val event: HidEvent, val arg: String)

data class PairedDevice(val name: String, val address: String, val isComputer: Boolean)

/**
 * Makes the phone a Bluetooth mouse + keyboard + media remote with the platform HID device profile (Android 9+).
 *
 * What makes the connection work reliably:
 *  - the HID app is registered before any computer connects, and stays registered while the service runs;
 *  - GET_REPORT / SET_REPORT / SET_PROTOCOL requests of the computer are answered (Windows drops the link otherwise);
 *  - the computer pairs with the phone while the app is registered (the phone is made discoverable for that),
 *    so it reads the HID service record and installs the phone as a keyboard and mouse.
 */
// NewApi: start() returns before any of these calls on Android 8.
@SuppressLint("MissingPermission", "NewApi")
class HidController(context: Context) : InputTransport {
    private val appContext: Context = context.applicationContext
    private val adapter: BluetoothAdapter? = try {
        appContext.getSystemService(BluetoothManager::class.java)?.adapter
    } catch (e: SecurityException) {
        null
    }
    private val handler = Handler(Looper.getMainLooper())
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val connectTimeout = Runnable { onConnectTimeout() }
    private val proxyTimeout = Runnable { onProxyTimeout() }

    private val _state = MutableStateFlow(HidUiState(status = initialStatus()))
    val state: StateFlow<HidUiState> = _state.asStateFlow()

    private var hidDevice: BluetoothHidDevice? = null
    private var host: BluetoothDevice? = null
    private var connecting: BluetoothDevice? = null
    private var registered = false
    private var starting = false
    private var registerRetried = false
    private var buttons = 0
    private var sendFailures = 0

    /** Address to connect to automatically once the app is registered (last used computer). */
    @Volatile
    var autoConnectAddress: String? = null

    /** Called on the main thread when a computer connects (to remember it). */
    var onHostConnected: ((String) -> Unit)? = null

    private val heldKeys = HeldKeys()

    override val supportsUnicodeText: Boolean = false

    private fun initialStatus(): HidStatus = when {
        adapter == null -> HidStatus.UNSUPPORTED
        Build.VERSION.SDK_INT < Build.VERSION_CODES.P -> HidStatus.OLD_ANDROID
        else -> HidStatus.STOPPED
    }

    val isActive: Boolean
        get() = when (_state.value.status) {
            HidStatus.READY, HidStatus.CONNECTING, HidStatus.CONNECTED, HidStatus.STARTING -> true
            else -> false
        }

    fun hasPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun isBluetoothOn(): Boolean = try {
        adapter?.isEnabled == true
    } catch (e: SecurityException) {
        false
    }

    /** Name other devices see for this phone (shown in the pairing instructions). */
    fun phoneName(): String? = try {
        if (hasPermission()) adapter?.name else null
    } catch (e: SecurityException) {
        null
    }

    private fun setStatus(status: HidStatus, name: String? = null, address: String? = null, hint: HidHint = HidHint.NONE) {
        if (status != HidStatus.CONNECTING) handler.removeCallbacks(connectTimeout)
        if (status != HidStatus.STARTING) handler.removeCallbacks(proxyTimeout)
        _state.update { it.copy(status = status, hostName = name, hostAddress = address, hint = hint) }
    }

    private fun log(event: HidEvent, arg: String = "") {
        Log.i(TAG, event.name + " " + arg)
        val entry = LogEntry(timeFormat.format(Date()), event, arg)
        _state.update { it.copy(log = (it.log + entry).takeLast(MAX_LOG)) }
    }

    private fun idleStatus(): HidStatus = if (registered) HidStatus.READY else HidStatus.STOPPED

    private fun labelOf(device: BluetoothDevice): String = try {
        device.name ?: device.address
    } catch (e: SecurityException) {
        device.address
    }

    private fun stateEvent(state: Int): HidEvent = when (state) {
        BluetoothProfile.STATE_CONNECTED -> HidEvent.HOST_CONNECTED
        BluetoothProfile.STATE_CONNECTING -> HidEvent.HOST_CONNECTING
        BluetoothProfile.STATE_DISCONNECTED -> HidEvent.HOST_DISCONNECTED
        else -> HidEvent.HOST_DISCONNECTING
    }

    // ------------------------------------------------------------------ profile
    private val serviceListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            handler.removeCallbacks(proxyTimeout)
            starting = false
            val device = proxy as? BluetoothHidDevice
            if (device == null) {
                log(HidEvent.PROFILE_MISSING)
                setStatus(HidStatus.NOT_AVAILABLE)
                return
            }
            log(HidEvent.PROFILE_CONNECTED)
            hidDevice = device
            registerRetried = false
            registerApp()
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            log(HidEvent.PROFILE_DISCONNECTED)
            hidDevice = null
            host = null
            connecting = null
            registered = false
            starting = false
            setStatus(HidStatus.STOPPED)
        }
    }

    /** Created on first use: the class does not exist before Android 9, where creating it would end the app. */
    private val callback: BluetoothHidDevice.Callback by lazy { HidCallback() }

    private inner class HidCallback : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            this@HidController.registered = registered
            log(if (registered) HidEvent.REGISTERED else HidEvent.UNREGISTERED)
            if (!registered) {
                host = null
                connecting = null
                setStatus(HidStatus.STOPPED)
                return
            }
            val already = try {
                hidDevice?.connectedDevices?.firstOrNull()
            } catch (e: SecurityException) {
                null
            }
            if (already != null) {
                markConnected(already)
                return
            }
            setStatus(HidStatus.READY)
            val target = pluggedDevice?.address ?: autoConnectAddress
            if (!target.isNullOrBlank() && isBonded(target)) {
                log(HidEvent.AUTO_CONNECT, target)
                connect(target)
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
            if (device == null) return
            log(stateEvent(state), labelOf(device))
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> markConnected(device)
                BluetoothProfile.STATE_CONNECTING -> {
                    connecting = device
                    setStatus(HidStatus.CONNECTING, labelOf(device), device.address)
                    armConnectTimeout()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    val current = host
                    val wasConnecting = _state.value.status == HidStatus.CONNECTING
                    if (current == null || current.address == device.address) {
                        host = null
                        connecting = null
                        buttons = 0
                        heldKeys.clear()
                        setStatus(idleStatus(), hint = if (wasConnecting) HidHint.REFUSED else HidHint.NONE)
                    }
                }
                else -> Unit
            }
        }

        override fun onGetReport(device: BluetoothDevice?, type: Byte, id: Byte, bufferSize: Int) {
            val hid = hidDevice ?: return
            if (device == null) return
            val size = HidDescriptor.reportSize(id.toInt())
            try {
                if (size < 0) {
                    hid.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID)
                } else {
                    hid.replyReport(device, type, id, ByteArray(size))
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "replyReport denied", e)
            }
        }

        override fun onSetReport(device: BluetoothDevice?, type: Byte, id: Byte, data: ByteArray?) {
            val hid = hidDevice ?: return
            if (device == null) return
            try {
                hid.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
            } catch (e: SecurityException) {
                Log.w(TAG, "reportError denied", e)
            }
        }

        override fun onSetProtocol(device: BluetoothDevice?, protocol: Byte) {
            log(if (protocol.toInt() == BluetoothHidDevice.PROTOCOL_BOOT_MODE.toInt()) HidEvent.PROTOCOL_BOOT else HidEvent.PROTOCOL_REPORT)
        }

        override fun onVirtualCableUnplug(device: BluetoothDevice?) {
            log(HidEvent.CABLE_UNPLUG)
            host = null
            connecting = null
            buttons = 0
            heldKeys.clear()
            setStatus(idleStatus())
        }
    }

    private fun markConnected(device: BluetoothDevice) {
        host = device
        connecting = null
        buttons = 0
        heldKeys.clear()
        sendFailures = 0
        setStatus(HidStatus.CONNECTED, labelOf(device), device.address)
        onHostConnected?.invoke(device.address)
    }

    private fun armConnectTimeout() {
        handler.removeCallbacks(connectTimeout)
        handler.postDelayed(connectTimeout, CONNECT_TIMEOUT_MS)
    }

    private fun onConnectTimeout() {
        if (_state.value.status != HidStatus.CONNECTING) return
        log(HidEvent.TIMEOUT)
        dropAttempt()
        setStatus(idleStatus(), hint = HidHint.CONNECT_TIMEOUT)
    }

    private fun onProxyTimeout() {
        if (_state.value.status != HidStatus.STARTING || hidDevice != null) return
        starting = false
        log(HidEvent.PROXY_TIMEOUT)
        setStatus(HidStatus.NOT_AVAILABLE)
    }

    private fun dropAttempt() {
        val device = hidDevice
        val target = connecting
        connecting = null
        if (device != null && target != null) {
            try {
                device.disconnect(target)
            } catch (e: SecurityException) {
                Log.w(TAG, "disconnect denied", e)
            }
        }
    }

    // ------------------------------------------------------------------ public control
    /** Starts the HID profile and registers the mouse/keyboard. Safe to call repeatedly. */
    fun start() {
        val bt = adapter
        when {
            bt == null -> {
                setStatus(HidStatus.UNSUPPORTED)
                return
            }
            Build.VERSION.SDK_INT < Build.VERSION_CODES.P -> {
                setStatus(HidStatus.OLD_ANDROID)
                return
            }
            !hasPermission() -> {
                setStatus(HidStatus.NO_PERMISSION)
                return
            }
            !isBluetoothOn() -> {
                setStatus(HidStatus.BLUETOOTH_OFF)
                return
            }
        }
        val device = hidDevice
        if (device != null) {
            if (!registered) {
                registerRetried = false
                registerApp()
            }
            return
        }
        if (starting) return
        starting = true
        setStatus(HidStatus.STARTING)
        log(HidEvent.PROFILE_REQUEST)
        try {
            val accepted = bt?.getProfileProxy(appContext, serviceListener, BluetoothProfile.HID_DEVICE) == true
            if (!accepted) {
                starting = false
                log(HidEvent.PROXY_REFUSED)
                setStatus(HidStatus.NOT_AVAILABLE)
                return
            }
            handler.postDelayed(proxyTimeout, PROXY_TIMEOUT_MS)
        } catch (e: SecurityException) {
            starting = false
            setStatus(HidStatus.NO_PERMISSION)
        }
    }

    private fun registerApp() {
        val device = hidDevice ?: return
        val sdp = BluetoothHidDeviceAppSdpSettings(
            APP_NAME,
            APP_DESCRIPTION,
            APP_PROVIDER,
            BluetoothHidDevice.SUBCLASS1_COMBO,
            HidDescriptor.bytes()
        )
        val qos = BluetoothHidDeviceAppQosSettings(
            BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT,
            800, 9, 0, 11250,
            BluetoothHidDeviceAppQosSettings.MAX
        )
        val accepted = try {
            device.registerApp(sdp, null, qos, ContextCompat.getMainExecutor(appContext), callback)
        } catch (e: SecurityException) {
            setStatus(HidStatus.NO_PERMISSION)
            return
        }
        log(if (accepted) HidEvent.REGISTER_ACCEPTED else HidEvent.REGISTER_REJECTED)
        if (accepted || registered) return
        if (!registerRetried) {
            // A previous run (or a crash) may have left our registration behind: clear it and try once more.
            registerRetried = true
            try {
                device.unregisterApp()
            } catch (e: SecurityException) {
                Log.w(TAG, "unregisterApp denied", e)
            }
            handler.postDelayed({ registerApp() }, RETRY_REGISTER_MS)
            return
        }
        setStatus(HidStatus.REGISTER_FAILED)
    }

    fun isBonded(address: String): Boolean = try {
        adapter?.bondedDevices.orEmpty().any { it.address == address }
    } catch (e: SecurityException) {
        false
    }

    fun pairedDevices(): List<PairedDevice> {
        val bt = adapter ?: return emptyList()
        if (!hasPermission()) return emptyList()
        return try {
            bt.bondedDevices.orEmpty()
                .map { PairedDevice(labelOf(it), it.address, isComputer(it)) }
                .sortedWith(compareBy({ !it.isComputer }, { it.name.lowercase() }))
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    private fun isComputer(device: BluetoothDevice): Boolean = try {
        val major = device.bluetoothClass?.majorDeviceClass
        major == android.bluetooth.BluetoothClass.Device.Major.COMPUTER
    } catch (e: SecurityException) {
        false
    }

    /** Asks the computer with this address to accept the phone as a mouse/keyboard. */
    fun connect(address: String): Boolean {
        val device = hidDevice
        val bt = adapter
        if (device == null || bt == null || !registered) {
            log(HidEvent.NEED_START)
            return false
        }
        return try {
            val target = bt.getRemoteDevice(address)
            val current = host
            if (current != null && current.address != address) device.disconnect(current)
            connecting = target
            setStatus(HidStatus.CONNECTING, labelOf(target), target.address)
            armConnectTimeout()
            val accepted = device.connect(target)
            log(if (accepted) HidEvent.CONNECT_SENT else HidEvent.CONNECT_REJECTED, labelOf(target))
            if (!accepted) {
                connecting = null
                setStatus(idleStatus(), hint = HidHint.REFUSED)
            }
            accepted
        } catch (e: SecurityException) {
            setStatus(HidStatus.NO_PERMISSION)
            false
        } catch (e: IllegalArgumentException) {
            log(HidEvent.BAD_ADDRESS, address)
            setStatus(idleStatus())
            false
        }
    }

    fun cancelConnect() {
        dropAttempt()
        setStatus(idleStatus())
    }

    fun disconnect() {
        val device = hidDevice ?: return
        val current = host ?: connecting ?: return
        try {
            device.disconnect(current)
        } catch (e: SecurityException) {
            Log.w(TAG, "disconnect denied", e)
        }
    }

    /**
     * Forgets the pairing with this computer on the phone side, so that the computer can pair again and read the
     * mouse/keyboard description. Uses a hidden platform method; returns false when the phone does not allow it.
     */
    fun forget(address: String): Boolean {
        val bt = adapter ?: return false
        return try {
            val device = bt.getRemoteDevice(address)
            val method = device.javaClass.getMethod("removeBond")
            val result = method.invoke(device) as? Boolean ?: false
            log(if (result) HidEvent.FORGOT else HidEvent.FORGET_FAILED, labelOf(device))
            result
        } catch (e: ReflectiveOperationException) {
            log(HidEvent.FORGET_FAILED, address)
            false
        } catch (e: SecurityException) {
            false
        } catch (e: IllegalArgumentException) {
            false
        }
    }

    /** Releases the HID profile: the phone stops being a mouse/keyboard. */
    fun stop() {
        handler.removeCallbacks(connectTimeout)
        handler.removeCallbacks(proxyTimeout)
        val device = hidDevice
        try {
            if (device != null) {
                if (registered) device.unregisterApp()
                adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, device)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "stop denied", e)
        }
        hidDevice = null
        host = null
        connecting = null
        registered = false
        starting = false
        buttons = 0
        heldKeys.clear()
        log(HidEvent.STOPPED)
        setStatus(initialStatus())
    }

    /** Re-checks permission / Bluetooth state after the user changed something in settings. */
    fun refresh() {
        val status = _state.value.status
        if (status == HidStatus.NO_PERMISSION || status == HidStatus.BLUETOOTH_OFF) {
            if (hasPermission() && isBluetoothOn()) setStatus(HidStatus.STOPPED)
        } else if (isActive && !isBluetoothOn()) {
            hidDevice = null
            host = null
            connecting = null
            registered = false
            starting = false
            setStatus(HidStatus.BLUETOOTH_OFF)
        }
    }

    // ------------------------------------------------------------------ reports
    private fun send(reportId: Int, data: ByteArray): Boolean {
        val device = hidDevice ?: return false
        val target = host ?: return false
        val ok = try {
            device.sendReport(target, reportId, data)
        } catch (e: SecurityException) {
            false
        }
        if (!ok) {
            sendFailures++
            if (sendFailures == 1 || sendFailures % 50 == 0) log(HidEvent.SEND_FAILED, sendFailures.toString())
        } else {
            sendFailures = 0
        }
        return ok
    }

    override fun sendMouse(dx: Int, dy: Int, wheel: Int, pan: Int) {
        for (report in HidReports.mouseReports(buttons, dx, dy, wheel, pan)) {
            send(HidDescriptor.ID_MOUSE, report)
        }
    }

    override fun setButton(mask: Int, down: Boolean) {
        buttons = if (down) buttons or mask else buttons and mask.inv()
        send(HidDescriptor.ID_MOUSE, HidReports.mouse(buttons, 0, 0, 0, 0))
    }

    override fun click(mask: Int) {
        setButton(mask, true)
        setButton(mask, false)
    }

    override fun tapKey(modifiers: Int, usage: Int) {
        val keys = if (usage == 0) emptyList() else listOf(usage)
        send(HidDescriptor.ID_KEYBOARD, heldKeys.report(modifiers, keys))
        send(HidDescriptor.ID_KEYBOARD, heldKeys.report())
    }

    override fun holdKey(usage: Int, down: Boolean) {
        heldKeys.set(usage, down)
        send(HidDescriptor.ID_KEYBOARD, heldKeys.report())
    }

    override fun sendConsumer(usage: Int) {
        send(HidDescriptor.ID_CONSUMER, HidReports.consumer(usage))
        send(HidDescriptor.ID_CONSUMER, HidReports.consumer(0))
    }

    /** Types the characters that exist on a US keyboard; other characters are skipped. */
    override fun typeText(text: String) {
        for (stroke in TextTyper.plan(text).strokes) tapKey(stroke.modifiers, stroke.usage)
    }

    private companion object {
        const val TAG = "HidController"
        const val APP_NAME = "Pult Sichqoncha"
        const val APP_DESCRIPTION = "Phone mouse and keyboard"
        const val APP_PROVIDER = "Pult"
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val PROXY_TIMEOUT_MS = 6_000L
        const val RETRY_REGISTER_MS = 700L
        const val MAX_LOG = 40
    }
}
