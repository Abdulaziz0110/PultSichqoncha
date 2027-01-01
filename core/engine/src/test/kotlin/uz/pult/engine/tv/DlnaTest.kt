package uz.pult.engine.tv

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A TV that plays what it is told; HTTP only. */
class DlnaTest {
    private val calls = LinkedBlockingQueue<Pair<String, String>>()
    private lateinit var http: com.sun.net.httpserver.HttpServer

    @Before
    fun start() {
        http = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/av") { exchange ->
            val action = exchange.requestHeaders.getFirst("SOAPACTION").trim('"').substringAfter('#')
            calls.add(action to String(exchange.requestBody.readBytes()))
            val answer = when (action) {
                "GetTransportInfo" -> "<CurrentTransportState>PAUSED_PLAYBACK</CurrentTransportState>"
                "GetPositionInfo" -> "<TrackDuration>0:10:30</TrackDuration><RelTime>0:01:02</RelTime>"
                "GetVolume" -> "<CurrentVolume>23</CurrentVolume>"
                else -> ""
            }
            val fails = action == "Seek"
            val body = "<s:Envelope><s:Body><u:${action}Response>$answer</u:${action}Response></s:Body></s:Envelope>".toByteArray()
            exchange.sendResponseHeaders(if (fails) 500 else 200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        http.start()
    }

    @After
    fun stop() = http.stop(0)

    @Test
    fun playsPausesAndReportsThePosition() {
        val address = "http://127.0.0.1:${http.address.port}/av"
        val tv = Dlna(Renderer("Zal", "127.0.0.1", address, address, "uuid:1"))
        tv.play("http://192.168.1.5:8080/m/x/media.mp4", "To'y & bayram <2025>", "video/mp4", 1234)
        val (action, body) = calls.poll(5, TimeUnit.SECONDS) ?: error("nothing")
        assertEquals("SetAVTransportURI", action)
        assertEquals("http://192.168.1.5:8080/m/x/media.mp4", Xml.text(body, "CurrentURI"))
        val item = Xml.text(body, "CurrentURIMetaData").orEmpty()
        assertEquals("To'y & bayram <2025>", Xml.text(item, "title"))
        assertTrue("size=\"1234\"" in item && "object.item.videoItem" in item)
        assertEquals("Play", calls.poll(5, TimeUnit.SECONDS)?.first)
        assertEquals(PlayState.PAUSED, tv.state())
        assertEquals(PlayPosition(62, 630), tv.position())
        assertEquals(23, tv.volume())
        tv.volume(150)
        val volume = generateSequence { calls.poll(5, TimeUnit.SECONDS) }.first { it.first == "SetVolume" }
        assertEquals("100", Xml.text(volume.second, "DesiredVolume"))
        assertEquals(500, (runCatching { tv.seek(5) }.exceptionOrNull() as HttpError).code)
    }
}
