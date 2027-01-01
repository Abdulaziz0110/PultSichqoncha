package uz.pult.engine

import java.net.InetAddress
import java.util.Locale

/** Helpers for choosing the phone address that computers and screens in the same network can open. */
object Lan {
    private val mobileOrTunnel = listOf("rmnet", "ccmni", "pdp", "tun", "ppp", "v4-", "clat", "dummy", "lo", "wwan", "ipsec")

    /**
     * Order of a network interface in the address list (lower = shown first), or -1 when computers nearby can not
     * reach the phone through it (mobile data, VPN).
     */
    fun interfaceRank(name: String): Int {
        val n = name.lowercase(Locale.ROOT)
        if (mobileOrTunnel.any { n.startsWith(it) }) return -1
        return when {
            n.startsWith("wlan") -> 0
            n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("softap") -> 1
            n.startsWith("rndis") || n.startsWith("usb") || n.startsWith("ncm") || n.startsWith("eth") -> 2
            else -> 3
        }
    }

    /** True for a peer in the local network (never the internet). */
    fun isLocalPeer(address: InetAddress): Boolean =
        address.isSiteLocalAddress || address.isLinkLocalAddress || address.isLoopbackAddress

    fun formatSize(bytes: Long): String {
        if (bytes < 0) return "?"
        if (bytes < 1024) return "$bytes B"
        var value = bytes / 1024.0
        var unit = 0
        val units = listOf("KB", "MB", "GB", "TB")
        while (value >= 1024.0 && unit < units.size - 1) {
            value /= 1024.0
            unit++
        }
        return String.format(Locale.ROOT, "%.1f %s", value, units[unit])
    }
}
