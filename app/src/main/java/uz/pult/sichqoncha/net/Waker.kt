package uz.pult.sichqoncha.net

import android.util.Log
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import uz.pult.engine.WakeOnLan

/** Sends the "magic packet" that switches a computer on. Must run off the main thread. */
object Waker {
    private const val TAG = "Waker"
    private const val REPEATS = 3

    /** Returns false when the packet could not be sent at all (no network, bad address). */
    fun wake(mac: String): Boolean {
        val data = WakeOnLan.packet(mac) ?: return false
        var sent = false
        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                for (target in targets()) {
                    repeat(REPEATS) {
                        try {
                            socket.send(DatagramPacket(data, data.size, target, WakeOnLan.PORT))
                            sent = true
                        } catch (e: IOException) {
                            Log.d(TAG, "Cannot send to $target: " + e.message)
                        }
                    }
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "Cannot send the wake packet", e)
        }
        return sent
    }

    private fun targets(): List<InetAddress> {
        val found = ArrayList<InetAddress>()
        for (network in NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()) {
            if (!network.isUp || network.isLoopback) continue
            for (address in network.interfaceAddresses) address.broadcast?.let { found.add(it) }
        }
        found.add(InetAddress.getByName("255.255.255.255"))
        return found.distinct()
    }
}
