package uz.pult.engine.tv

import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryTest {
    private val here = InetAddress.getLoopbackAddress()

    private fun name(text: String) = ByteArrayOutputStream().apply {
        for (label in text.split('.')) {
            write(label.toByteArray().size)
            write(label.toByteArray())
        }
        write(0)
    }.toByteArray()

    private fun record(name: ByteArray, type: Int, data: ByteArray) =
        name + byteArrayOf(0, type.toByte(), 0, 1, 0, 0, 0, 120, (data.size shr 8).toByte(), data.size.toByte()) + data

    /** An answer as a TV sends it, with a compressed name. */
    private fun answer(): ByteArray {
        val head = byteArrayOf(0, 0, 0x84.toByte(), 0, 0, 0, 0, 1, 0, 0, 0, 3)
        val service = name("_androidtvremote2._tcp.local")
        // The service name starts right after the head (offset 12), so the full name can point to it.
        val label = "Zaldagi TV".toByteArray()
        val full = byteArrayOf(label.size.toByte()) + label + byteArrayOf(0xC0.toByte(), 12)
        val pointer = record(service, 12, full)
        val fullAt = 12 + service.size + 10
        val toFull = byteArrayOf((0xC0 or (fullAt shr 8)).toByte(), fullAt.toByte())
        val place = record(toFull, 33, byteArrayOf(0, 0, 0, 0, 0x19, 0x42) + name("Android.local"))
        val text = "bt=AA:BB:CC:00:11:22".toByteArray()
        val info = record(toFull, 16, byteArrayOf(text.size.toByte()) + text)
        val address = record(name("Android.local"), 1, byteArrayOf(192.toByte(), 168.toByte(), 1, 44))
        return head + pointer + place + info + address
    }

    @Test
    fun readsTheAnswerOfAnAndroidTv() {
        val data = answer()
        val found = Mdns.parse(data, data.size, Mdns.ANDROID_TV, "10.0.0.9").single()
        assertEquals(MdnsService("Zaldagi TV", "192.168.1.44", 6466, mapOf("bt" to "AA:BB:CC:00:11:22")), found)
        assertEquals(FoundTv(TvKind.ANDROID, "Zaldagi TV", "192.168.1.44", 6466, "atv:AA:BB:CC:00:11:22"), TvFinder.androidTv(found))
        // Cut anywhere, it must not throw.
        for (size in 0 until data.size) Mdns.parse(data, size, Mdns.ANDROID_TV, "10.0.0.9")
        // A name that points to itself ends.
        val loop = data.copyOf()
        loop[12] = 0xC0.toByte()
        loop[13] = 12
        Mdns.parse(loop, loop.size, Mdns.ANDROID_TV, "10.0.0.9")
    }

    @Test
    fun asksAndListens() {
        DatagramSocket(InetSocketAddress(here, 0)).use { tv ->
            thread(isDaemon = true) {
                val buffer = ByteArray(1500)
                repeat(2) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    tv.receive(packet)
                    val data = answer()
                    tv.send(DatagramPacket(data, data.size, packet.socketAddress))
                }
            }
            val found = Mdns.search(Mdns.ANDROID_TV, 700, InetSocketAddress(here, tv.localPort), here)
            assertEquals(listOf("Zaldagi TV"), found.map { it.instance })
        }
    }

    @Test
    fun upnpSearch() {
        DatagramSocket(InetSocketAddress(here, 0)).use { tv ->
            thread(isDaemon = true) {
                val buffer = ByteArray(1500)
                repeat(4) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    tv.receive(packet)
                    val type = String(packet.data, 0, packet.length).lines().first { it.startsWith("ST:") }.substringAfter(':').trim()
                    val text = "HTTP/1.1 200 OK\r\nLocation: http://127.0.0.1:1234/d.xml\r\nST: $type\r\nServer: Linux UPnP/1.0\r\n\r\n".toByteArray()
                    tv.send(DatagramPacket(text, text.size, packet.socketAddress))
                }
            }
            val found = Ssdp.search(listOf(Ssdp.LG, Ssdp.RENDERER), 600, InetSocketAddress(here, tv.localPort), here)
            assertEquals(setOf(Ssdp.LG, Ssdp.RENDERER), found.map { it.type }.toSet())
            assertEquals("http://127.0.0.1:1234/d.xml", found[0].location)
        }
        assertNull(Ssdp.parse("NOTIFY * HTTP/1.1\r\n\r\n", "1.2.3.4"))
    }

    @Test
    fun rendererDescription() {
        val xml = """<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><device><friendlyName>Zal &amp; oshxona</friendlyName><UDN>uuid:77</UDN>
            <serviceList><service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><controlURL>/rc/control</controlURL></service>
            <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>av/control</controlURL></service></serviceList></device></root>"""
        val found = Dlna.describe(xml, "http://192.168.1.7:9197/dmr/desc.xml", "192.168.1.7")
        assertEquals(Renderer("Zal & oshxona", "192.168.1.7", "http://192.168.1.7:9197/dmr/av/control", "http://192.168.1.7:9197/rc/control", "uuid:77"), found)
        assertNull(Dlna.describe("<root><device><friendlyName>Router</friendlyName></device></root>", "http://x/", "x"))
        assertEquals("1:02:05", Dlna.clock(3725))
        assertEquals(3725, Dlna.seconds("1:02:05.120"))
        assertEquals(0, Dlna.seconds("NOT_IMPLEMENTED"))
        assertTrue("&amp;" in Dlna.metadata("http://a/b?c=1&d=2", "x", "video/mp4", 5))
    }
}
