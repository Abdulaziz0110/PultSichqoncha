package uz.pult.sichqoncha.bt

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uz.pult.engine.NetProtocol
import uz.pult.engine.PcProtocol
import uz.pult.sichqoncha.link.PcInbox
import uz.pult.sichqoncha.link.ProgramLink

enum class BtAppStatus { UNSUPPORTED, NO_PERMISSION, BLUETOOTH_OFF, IDLE, LISTENING, CONNECTED, FAILED }

data class BtAppUiState(val status: BtAppStatus = BtAppStatus.IDLE, val pcName: String? = null)

/**
 * "Bluetooth + PC program": the phone offers an RFCOMM service, the PC program (paired with the phone in
 * Windows) connects to it and turns the received commands into mouse/keyboard input.
 * Works on phones whose firmware has no HID device profile.
 */
@SuppressLint("MissingPermission")
class BtAppLink(context: Context, private val inbox: PcInbox) : ProgramLink {
    private val appContext = context.applicationContext
    private val adapter: BluetoothAdapter? = try {
        appContext.getSystemService(BluetoothManager::class.java)?.adapter
    } catch (e: SecurityException) {
        null
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val generation = AtomicInteger(0)
    private val _state = MutableStateFlow(BtAppUiState(if (adapter == null) BtAppStatus.UNSUPPORTED else BtAppStatus.IDLE))
    val state: StateFlow<BtAppUiState> = _state.asStateFlow()

    @Volatile
    private var server: BluetoothServerSocket? = null

    @Volatile
    private var client: BluetoothSocket? = null

    @Volatile
    private var outbox: Channel<String>? = null

    private var job: Job? = null

    override val supportsUnicodeText: Boolean = true

    val isActive: Boolean
        get() = _state.value.status == BtAppStatus.LISTENING || _state.value.status == BtAppStatus.CONNECTED

    private fun hasPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun bluetoothOn(): Boolean = try {
        adapter?.isEnabled == true
    } catch (e: SecurityException) {
        false
    }

    /** Starts waiting for the PC program. */
    fun start() {
        when {
            adapter == null -> {
                _state.value = BtAppUiState(BtAppStatus.UNSUPPORTED)
                return
            }
            !hasPermission() -> {
                _state.value = BtAppUiState(BtAppStatus.NO_PERMISSION)
                return
            }
            !bluetoothOn() -> {
                _state.value = BtAppUiState(BtAppStatus.BLUETOOTH_OFF)
                return
            }
        }
        if (isActive) return
        val gen = generation.incrementAndGet()
        _state.value = BtAppUiState(BtAppStatus.LISTENING)
        job = scope.launch { listenLoop(gen) }
    }

    fun stop() {
        generation.incrementAndGet()
        closeSockets()
        job?.cancel()
        job = null
        if (_state.value.status != BtAppStatus.UNSUPPORTED) _state.value = BtAppUiState(BtAppStatus.IDLE)
    }

    private fun closeSockets() {
        outbox?.close()
        outbox = null
        try {
            server?.close()
        } catch (e: IOException) {
            Log.w(TAG, "server close", e)
        }
        server = null
        try {
            client?.close()
        } catch (e: IOException) {
            Log.w(TAG, "client close", e)
        }
        client = null
    }

    private suspend fun listenLoop(gen: Int) {
        var failures = 0
        while (generation.get() == gen) {
            val bt = adapter ?: return
            val sock: BluetoothSocket = try {
                val listener = bt.listenUsingRfcommWithServiceRecord(
                    NetProtocol.BT_SERVICE_NAME,
                    UUID.fromString(NetProtocol.BT_SERVICE_UUID)
                )
                server = listener
                if (generation.get() == gen) _state.value = BtAppUiState(BtAppStatus.LISTENING)
                val accepted = listener.accept()
                try {
                    listener.close()
                } catch (e: IOException) {
                    Log.w(TAG, "listener close", e)
                }
                server = null
                accepted
            } catch (e: IOException) {
                if (generation.get() != gen) return
                failures++
                Log.w(TAG, "listen failed", e)
                if (failures >= MAX_LISTEN_FAILURES) {
                    _state.value = BtAppUiState(BtAppStatus.FAILED)
                    return
                }
                delay(RETRY_MS)
                continue
            } catch (e: SecurityException) {
                _state.value = BtAppUiState(BtAppStatus.NO_PERMISSION)
                return
            }
            failures = 0
            client = sock
            serve(gen, sock)
            client = null
            if (generation.get() == gen) _state.value = BtAppUiState(BtAppStatus.LISTENING)
        }
    }

    private suspend fun serve(gen: Int, sock: BluetoothSocket) {
        try {
            val reader = BufferedReader(InputStreamReader(sock.inputStream, Charsets.UTF_8))
            val output = sock.outputStream
            val name = NetProtocol.parsePcGreeting(reader.readLine()) ?: return
            writeLine(output, NetProtocol.BT_READY)
            if (generation.get() != gen) return
            val channel = Channel<String>(OUTBOX_CAPACITY)
            outbox = channel
            _state.value = BtAppUiState(BtAppStatus.CONNECTED, name)
            val watcher = scope.launch {
                try {
                    while (true) {
                        val line = reader.readLine() ?: break
                        inbox.onLine(line, closed = false) { sendLine(it) }
                    }
                } catch (e: IOException) {
                    Log.i(TAG, "link closed: " + e.message)
                } finally {
                    channel.close()
                }
            }
            try {
                for (line in channel) writeLine(output, line)
            } finally {
                watcher.cancel()
            }
        } catch (e: IOException) {
            Log.i(TAG, "link error: " + e.message)
        } finally {
            outbox = null
            inbox.reset()
            try {
                sock.close()
            } catch (e: IOException) {
                Log.w(TAG, "socket close", e)
            }
        }
    }

    private fun writeLine(output: OutputStream, line: String) {
        output.write((line + "\n").toByteArray(Charsets.UTF_8))
        output.flush()
    }

    private fun send(line: String) {
        outbox?.trySend(line)
    }

    override fun sendMouse(dx: Int, dy: Int, wheel: Int, pan: Int) {
        if (dx != 0 || dy != 0) send(NetProtocol.move(dx, dy))
        if (wheel != 0 || pan != 0) send(NetProtocol.scroll(wheel, pan))
    }

    override fun setButton(mask: Int, down: Boolean) = send(NetProtocol.button(mask, down))

    override fun click(mask: Int) {
        send(NetProtocol.button(mask, true))
        send(NetProtocol.button(mask, false))
    }

    override fun tapKey(modifiers: Int, usage: Int) = send(NetProtocol.key(modifiers, usage))

    override fun holdKey(usage: Int, down: Boolean) = send(PcProtocol.hold(usage, down))

    override fun sendLine(line: String): Boolean = outbox?.trySend(line)?.isSuccess == true

    override fun sendConsumer(usage: Int) = send(NetProtocol.consumer(usage))

    override fun typeText(text: String) {
        for (line in NetProtocol.textLines(text)) send(line)
    }

    private companion object {
        const val TAG = "BtAppLink"
        const val OUTBOX_CAPACITY = 2000
        const val RETRY_MS = 1500L
        const val MAX_LISTEN_FAILURES = 5
    }
}
