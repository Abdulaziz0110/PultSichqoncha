package uz.pult.sichqoncha.net

import android.util.Log
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import uz.pult.engine.NetProtocol

data class FoundHost(val name: String, val address: String, val port: Int)

/**
 * Finds PC programs in the local network (Wi-Fi, hotspot or USB tethering): UDP broadcast on every interface,
 * plus one unicast probe to every address of the local /24 networks (helps where broadcasts are filtered).
 */
object NetDiscovery {
    private const val TAG = "NetDiscovery"
    private const val LISTEN_MS = 3000L
    private const val RESEND_MS = 500L
    private const val RECEIVE_TIMEOUT_MS = 100

    private class Probe(val socket: DatagramSocket, val target: InetAddress, val sweep: List<InetAddress>)

    /** Blocking. Call it from a background thread. */
    fun scan(): List<FoundHost> {
        val found = LinkedHashMap<String, FoundHost>()
        val probes = ArrayList<Probe>()
        try {
            for ((local, broadcast) in broadcastTargets()) {
                openProbe(local, broadcast, sweepTargets(local))?.let { probes.add(it) }
            }
            openProbe(null, InetAddress.getByName("255.255.255.255"), emptyList())?.let { probes.add(it) }

            val payload = NetProtocol.DISCOVERY_REQUEST.toByteArray(Charsets.UTF_8)
            val end = System.currentTimeMillis() + LISTEN_MS
            var lastSend = 0L
            var swept = false
            while (System.currentTimeMillis() < end) {
                val now = System.currentTimeMillis()
                if (now - lastSend >= RESEND_MS) {
                    lastSend = now
                    for (probe in probes) {
                        sendProbe(probe, payload)
                    }
                    if (!swept) {
                        swept = true
                        for (probe in probes) {
                            for (target in probe.sweep) sendTo(probe, payload, target)
                        }
                    }
                }
                for (probe in probes) {
                    receiveOne(probe)?.let { found[it.address + ":" + it.port] = it }
                }
            }
        } finally {
            for (probe in probes) {
                probe.socket.close()
            }
        }
        return found.values.toList()
    }

    private fun openProbe(local: InetAddress?, target: InetAddress, sweep: List<InetAddress>): Probe? = try {
        val socket = DatagramSocket(null as SocketAddress?)
        socket.reuseAddress = true
        socket.broadcast = true
        socket.bind(InetSocketAddress(local, 0))
        socket.soTimeout = RECEIVE_TIMEOUT_MS
        Probe(socket, target, sweep)
    } catch (e: IOException) {
        Log.w(TAG, "Cannot open probe socket", e)
        null
    }

    private fun sendProbe(probe: Probe, payload: ByteArray) {
        sendTo(probe, payload, probe.target)
    }

    private fun sendTo(probe: Probe, payload: ByteArray, target: InetAddress) {
        try {
            probe.socket.send(DatagramPacket(payload, payload.size, target, NetProtocol.DISCOVERY_PORT))
        } catch (e: IOException) {
            Log.d(TAG, "Cannot send discovery packet to $target")
        }
    }

    /** Every other address of the /24 network of [local] (x.y.z.1 .. x.y.z.254). */
    private fun sweepTargets(local: InetAddress): List<InetAddress> {
        val bytes = local.address
        if (bytes.size != 4) return emptyList()
        val own = bytes[3].toInt() and 0xFF
        val result = ArrayList<InetAddress>(253)
        for (last in 1..254) {
            if (last == own) continue
            val copy = bytes.copyOf()
            copy[3] = last.toByte()
            try {
                result.add(InetAddress.getByAddress(copy))
            } catch (e: IOException) {
                Log.d(TAG, "bad address")
            }
        }
        return result
    }

    private fun receiveOne(probe: Probe): FoundHost? {
        val buffer = ByteArray(256)
        val packet = DatagramPacket(buffer, buffer.size)
        try {
            probe.socket.receive(packet)
        } catch (e: SocketTimeoutException) {
            return null
        } catch (e: IOException) {
            Log.w(TAG, "Cannot receive discovery packet", e)
            return null
        }
        val reply = NetProtocol.parseDiscoveryReply(String(packet.data, 0, packet.length, Charsets.UTF_8))
            ?: return null
        val address = packet.address?.hostAddress ?: return null
        return FoundHost(reply.name, address, reply.port)
    }

    private fun broadcastTargets(): List<Pair<InetAddress, InetAddress>> {
        val result = ArrayList<Pair<InetAddress, InetAddress>>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return result
            for (networkInterface in interfaces.toList()) {
                if (!networkInterface.isUp || networkInterface.isLoopback) {
                    continue
                }
                for (interfaceAddress in networkInterface.interfaceAddresses) {
                    val address = interfaceAddress.address
                    val broadcast = interfaceAddress.broadcast
                    if (address is Inet4Address && broadcast != null) {
                        result.add(Pair(address, broadcast))
                    }
                }
            }
        } catch (e: SocketException) {
            Log.w(TAG, "Cannot list network interfaces", e)
        }
        return result
    }
}
