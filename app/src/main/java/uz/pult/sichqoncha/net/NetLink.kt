package uz.pult.sichqoncha.net

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import uz.pult.engine.AttemptLimiter
import uz.pult.engine.Lan
import uz.pult.engine.NetProtocol
import uz.pult.engine.PcHandshake
import uz.pult.engine.PcPiece
import uz.pult.engine.PcProtocol
import uz.pult.engine.PcSecret
import uz.pult.engine.PcWire
import uz.pult.sichqoncha.link.PcInbox
import uz.pult.sichqoncha.link.ProgramLink

enum class NetStatus { IDLE, CONNECTING, CONNECTED }

enum class NetError { NONE, WRONG_CODE, UNREACHABLE, BAD_ANSWER, OLD_PROGRAM, LOST, BAD_CODE_FORMAT, BAD_ADDRESS }

data class NetUiState(
    val status: NetStatus = NetStatus.IDLE,
    val hostName: String? = null,
    val error: NetError = NetError.NONE,
    val searching: Boolean = false,
    val found: List<FoundHost> = emptyList(),
    /** True while PC programs may connect to this phone by themselves. */
    val listening: Boolean = false,
    /** True when the current link was opened by the PC program, not by the phone. */
    val incoming: Boolean = false,
    /** Network address of the connected computer. */
    val address: String? = null,
    /** Nobody in the network can read what is sent. */
    val sealed: Boolean = false,
    /** Secret the phone should remember for this computer. */
    val secret: String = ""
)

/** Sends what the user does to the PC program over Wi-Fi, a hotspot or USB tethering. */
class NetLink(context: Context, private val inbox: PcInbox) : ProgramLink {
    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val generation = AtomicInteger(0)
    private val _state = MutableStateFlow(NetUiState())
    val state: StateFlow<NetUiState> = _state.asStateFlow()

    @Volatile
    private var outbox: Channel<String>? = null

    @Volatile
    private var socket: Socket? = null

    private var connectJob: Job? = null
    private val limiter = AttemptLimiter()

    @Volatile
    private var listenSecret = ""

    /** Programs older than version 4 are let in only while the user has not connected a newer one. */
    @Volatile
    var allowOpenPrograms: () -> Boolean = { true }

    @Volatile
    private var listener: Listener? = null

    /** Sockets that wait for PC programs. They are opened on a background thread. */
    private class Listener {
        val tcp = ServerSocket()
        val udp = DatagramSocket(null as SocketAddress?)

        fun close() {
            try {
                tcp.close()
            } catch (e: IOException) {
                Log.w(TAG, "Cannot close listener", e)
            }
            udp.close()
        }
    }

    override val supportsUnicodeText: Boolean = true

    /** Looks for computers with the program; the list is filled when the search ends. */
    fun discover() {
        if (_state.value.searching) return
        _state.update { it.copy(searching = true) }
        scope.launch {
            val hosts = search()
            _state.update { it.copy(searching = false, found = hosts) }
        }
    }

    private fun search(): List<FoundHost> = try {
        NetDiscovery.scan()
    } catch (e: IOException) {
        Log.w(TAG, "Discovery failed", e)
        emptyList()
    }

    /**
     * Connects to a computer. When it does not answer at [host] and [name] is known, it is looked for in the network:
     * routers hand out new addresses now and then.
     */
    fun connect(host: String, port: Int, secret: String, mustSeal: Boolean = false, name: String? = null) {
        if (!PcSecret.isValid(secret)) {
            _state.update { it.copy(status = NetStatus.IDLE, error = NetError.BAD_CODE_FORMAT) }
            return
        }
        closeCurrent()
        val gen = generation.incrementAndGet()
        _state.update { it.copy(status = NetStatus.CONNECTING, hostName = name ?: host, error = NetError.NONE, incoming = false) }
        connectJob = scope.launch {
            val reached = runConnection(gen, host, port, secret, mustSeal, last = name == null)
            if (reached || name == null || generation.get() != gen) return@launch
            val moved = search().firstOrNull { it.name == name && it.address != host }
            if (generation.get() != gen) return@launch
            if (moved == null) fail(gen, NetError.UNREACHABLE) else runConnection(gen, moved.address, moved.port, secret, mustSeal, last = true)
        }
    }

    fun reportBadAddress() {
        _state.update { it.copy(status = NetStatus.IDLE, error = NetError.BAD_ADDRESS) }
    }

    fun clearError() {
        _state.update { it.copy(error = NetError.NONE) }
    }

    // ------------------------------------------------------------------ links opened by the PC program

    /**
     * Lets PC programs that know [secret] connect to the phone. This direction works even when the Windows firewall
     * refuses incoming connections on the computer.
     */
    @Synchronized
    fun startListening(secret: String) {
        listenSecret = secret
        if (listener != null) return
        val current = try {
            Listener()
        } catch (e: IOException) {
            Log.w(TAG, "Cannot create listener", e)
            return
        }
        listener = current
        _state.update { it.copy(listening = true) }
        scope.launch { runListener(current) }
    }

    @Synchronized
    fun stopListening() {
        val current = listener ?: return
        listener = null
        _state.update { it.copy(listening = false) }
        scope.launch { current.close() }
    }

    @Synchronized
    private fun onListenerEnded(ended: Listener) {
        if (listener === ended) {
            listener = null
            _state.update { it.copy(listening = false) }
        }
    }

    private fun runListener(current: Listener) {
        val lock = appContext.getSystemService(WifiManager::class.java)?.createMulticastLock(TAG)
        try {
            lock?.setReferenceCounted(false)
            lock?.acquire()
            current.tcp.reuseAddress = true
            current.tcp.bind(InetSocketAddress(NetProtocol.PHONE_PORT), 4)
            current.udp.reuseAddress = true
            current.udp.bind(InetSocketAddress(NetProtocol.PHONE_PORT))
            scope.launch { answerSearches(current.udp) }
            while (true) {
                val incoming = current.tcp.accept()
                scope.launch { serveIncoming(incoming) }
            }
        } catch (e: IOException) {
            Log.i(TAG, "Listener ended: " + e.message)
        } finally {
            current.close()
            if (lock?.isHeld == true) lock.release()
            onListenerEnded(current)
        }
    }

    private fun answerSearches(udp: DatagramSocket) {
        val buffer = ByteArray(64)
        val reply = NetProtocol.phoneDiscoveryReply(NetProtocol.PHONE_PORT).toByteArray(Charsets.UTF_8)
        while (!udp.isClosed) {
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                udp.receive(packet)
                val text = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                if (text == NetProtocol.PHONE_DISCOVERY_REQUEST && Lan.isLocalPeer(packet.address)) {
                    udp.send(DatagramPacket(reply, reply.size, packet.address, packet.port))
                }
            } catch (e: IOException) {
                if (!udp.isClosed) Log.d(TAG, "Search answer failed: " + e.message)
            }
        }
    }

    private suspend fun serveIncoming(sock: Socket) {
        val peer = sock.inetAddress
        val peerName = peer?.hostAddress ?: ""
        try {
            if (peer == null || !Lan.isLocalPeer(peer) || limiter.isBlocked(peerName)) return
            sock.tcpNoDelay = true
            sock.keepAlive = true
            sock.soTimeout = HANDSHAKE_TIMEOUT_MS
            val wire = PcWire(sock.getInputStream(), sock.getOutputStream())
            if (_state.value.status == NetStatus.CONNECTED) {
                wire.write(NetProtocol.BUSY)
                return
            }
            when (val result = PcHandshake.accept(wire, listenSecret, allowOpenPrograms())) {
                is PcHandshake.Result.Refused -> if (result.why == PcHandshake.Refusal.WRONG_CODE) limiter.fail(peerName)
                is PcHandshake.Result.Done -> {
                    val gen = generation.incrementAndGet()
                    closeCurrent()
                    connectJob = currentCoroutineContext().job
                    socket = sock
                    runSession(gen, sock, wire, result, incoming = true)
                }
            }
        } catch (e: IOException) {
            Log.i(TAG, "Incoming link failed: " + e.message)
        } finally {
            closeQuietly(sock)
        }
    }

    /** Asks the connected PC program to download a file from the phone. */
    fun sendFetch(port: Int, path: String, open: Boolean, name: String, key: String?): Boolean {
        if (_state.value.status != NetStatus.CONNECTED) return false
        return sendLine(NetProtocol.fetch(port, path, open, name, key))
    }

    override fun sendLine(line: String): Boolean = outbox?.trySend(line)?.isSuccess == true

    /** Ends the link; PC programs may not reconnect until listening is started again. */
    fun disconnect() {
        stopListening()
        generation.incrementAndGet()
        closeCurrent()
        _state.update { it.copy(status = NetStatus.IDLE, hostName = null, error = NetError.NONE, sealed = false, secret = "") }
    }

    private fun closeCurrent() {
        outbox?.close()
        outbox = null
        try {
            socket?.close()
        } catch (e: IOException) {
            Log.w(TAG, "Cannot close socket", e)
        }
        socket = null
        connectJob?.cancel()
        connectJob = null
    }

    private fun fail(gen: Int, error: NetError) {
        if (generation.get() == gen) {
            _state.update { it.copy(status = NetStatus.IDLE, hostName = null, error = error, sealed = false, secret = "") }
        }
    }

    /** False when nobody answered at the address; with [last] that is reported as an error. */
    private suspend fun runConnection(gen: Int, host: String, port: Int, secret: String, mustSeal: Boolean, last: Boolean): Boolean {
        val sock = Socket()
        socket = sock
        try {
            try {
                sock.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            } catch (e: IOException) {
                Log.i(TAG, "Nobody at $host: " + e.message)
                if (last) fail(gen, NetError.UNREACHABLE)
                return false
            }
            sock.tcpNoDelay = true
            sock.keepAlive = true
            sock.soTimeout = HANDSHAKE_TIMEOUT_MS
            val wire = PcWire(sock.getInputStream(), sock.getOutputStream())
            when (val result = PcHandshake.dial(wire, secret, mustSeal)) {
                is PcHandshake.Result.Done -> runSession(gen, sock, wire, result, incoming = false)
                is PcHandshake.Result.Refused -> fail(
                    gen,
                    when (result.why) {
                        PcHandshake.Refusal.WRONG_CODE -> NetError.WRONG_CODE
                        PcHandshake.Refusal.OLD_PROGRAM -> NetError.OLD_PROGRAM
                        PcHandshake.Refusal.BAD_ANSWER, PcHandshake.Refusal.BUSY -> NetError.BAD_ANSWER
                    }
                )
            }
        } catch (e: IOException) {
            Log.i(TAG, "Network error: " + e.message)
            fail(gen, NetError.UNREACHABLE)
        } finally {
            closeQuietly(sock)
        }
        return true
    }

    /** Sends the queued commands over an authenticated link until it ends; a silent computer counts as lost. */
    private suspend fun runSession(gen: Int, sock: Socket, wire: PcWire, peer: PcHandshake.Result.Done, incoming: Boolean) {
        sock.soTimeout = 0
        if (generation.get() != gen) return
        val channel = Channel<String>(OUTBOX_CAPACITY)
        outbox = channel
        inbox.reset()
        _state.update {
            it.copy(
                status = NetStatus.CONNECTED, hostName = peer.name, error = NetError.NONE, incoming = incoming,
                address = sock.inetAddress?.hostAddress, sealed = wire.sealed, secret = peer.secret
            )
        }
        val watcher = scope.launch {
            try {
                while (true) {
                    val piece = wire.read() ?: break
                    // Older PC programs never answer; only one that does is expected to keep answering.
                    if (piece is PcPiece.Line && piece.text == NetProtocol.PING) {
                        sock.soTimeout = PONG_TIMEOUT_MS
                    } else {
                        inbox.onPiece(piece, wire.sealed) { sendLine(it) }
                    }
                }
            } catch (e: IOException) {
                Log.i(TAG, "Connection closed: " + e.message)
            } finally {
                channel.close()
            }
        }
        val pinger = scope.launch {
            while (channel.trySend(NetProtocol.PING).isSuccess) delay(PING_INTERVAL_MS)
        }
        try {
            for (line in channel) wire.write(line)
        } catch (e: IOException) {
            Log.i(TAG, "Send failed: " + e.message)
        } finally {
            pinger.cancel()
            watcher.cancel()
            if (generation.get() == gen) {
                outbox = null
                inbox.reset()
            }
        }
        fail(gen, NetError.LOST)
    }

    private fun closeQuietly(sock: Socket) {
        try {
            sock.close()
        } catch (e: IOException) {
            Log.w(TAG, "Cannot close socket", e)
        }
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

    override fun sendConsumer(usage: Int) = send(NetProtocol.consumer(usage))

    override fun typeText(text: String) {
        for (line in NetProtocol.textLines(text)) send(line)
    }

    private companion object {
        const val TAG = "NetLink"
        const val CONNECT_TIMEOUT_MS = 3000
        const val HANDSHAKE_TIMEOUT_MS = 6000
        const val OUTBOX_CAPACITY = 2000
        const val PING_INTERVAL_MS = 4_000L
        const val PONG_TIMEOUT_MS = 15_000
    }
}
