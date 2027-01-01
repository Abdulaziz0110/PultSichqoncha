package uz.pult.engine

import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PcLinkTest {
    @Test
    fun commands() {
        assertEquals("A 0 65535", PcProtocol.moveTo(-5, 70_000))
        assertEquals("H 26 1", PcProtocol.hold(Keys.W, true))
        assertEquals("W shutdown 1800", PcProtocol.power(PowerAction.SHUTDOWN, 1800))
        assertEquals("V 320 95 1", PcProtocol.requestFrame(1, 100, true))
        assertEquals("X c2Fsb20=", PcProtocol.setClipboard("salom"))
        assertEquals("U 3 8080 /u/abc", PcProtocol.uploadTicket(3, 8080, "/u/abc"))
        assertEquals("R Y2FsYw==", PcProtocol.run("calc"))
    }

    @Test
    fun targets() {
        assertEquals("https://youtube.com", PcProtocol.normalizeTarget(" youtube.com "))
        assertEquals("https://mail.google.com/mail?x=1", PcProtocol.normalizeTarget("mail.google.com/mail?x=1"))
        assertEquals("http://192.168.1.1/", PcProtocol.normalizeTarget("http://192.168.1.1/"))
        assertEquals("calc", PcProtocol.normalizeTarget("calc"))
        assertEquals("ms-settings:display", PcProtocol.normalizeTarget("ms-settings:display"))
        assertEquals("notepad.exe", PcProtocol.normalizeTarget("notepad.exe"))
        for (bad in listOf("", " ", "C:\\x.exe", "\\\\host\\x", "cmd /c dir", "file:///c:/x", "a|b", "../x", "https://a b")) {
            assertNull(bad, PcProtocol.normalizeTarget(bad))
        }
    }

    @Test
    fun info() {
        val text = "v=3\nos=windows\ncan=keys,clip,screen\nbat=87\nac=1\nmac=02:00:00:00:00:0A\nauto=1"
        val message = PcProtocol.parse("I " + NetProtocol.encodeBase64(text)) as PcMessage.Info
        assertEquals(PcInfo(3, setOf("keys", "clip", "screen"), 87, true, "02:00:00:00:00:0A", true), message.info)
        assertTrue(message.info.hasScreen)
        assertFalse(message.info.hasFiles)
        val poor = PcProtocol.parse("I " + NetProtocol.encodeBase64("v=x\nbat=500\nmac=zz")) as PcMessage.Info
        assertEquals(PcInfo(0, emptySet()), poor.info)
    }

    @Test
    fun answers() {
        assertEquals(PcMessage.Pong, PcProtocol.parse("P"))
        assertEquals(PcMessage.SameFrame, PcProtocol.parse("F 0 0 ="))
        assertEquals(PcMessage.NoFrame, PcProtocol.parse("F 0 0 -"))
        assertEquals(PcMessage.Clipboard("salom"), PcProtocol.parse("Y c2Fsb20="))
        assertEquals(PcMessage.Clipboard(""), PcProtocol.parse("Y "))
        assertEquals(PcMessage.UploadRequest(4), PcProtocol.parse("U 4"))
        val data = ByteArray(1000) { it.toByte() }
        val frame = PcProtocol.parse("F 1280 720 " + Base64.getEncoder().encodeToString(data)) as PcMessage.Frame
        assertEquals(1280, frame.width)
        assertArrayEquals(data, frame.jpeg)
        for (bad in listOf("", "Z 1", "U x", "F 1 1", "F a b YQ==", "F 1 1 !!", "F 0 5 YQ==", "I !!")) assertNull(bad, PcProtocol.parse(bad))
    }

    @Test
    fun magicPacket() {
        val packet = WakeOnLan.packet("02:00:00:00:00:FF")
        assertEquals(102, packet?.size)
        assertEquals(0xFF.toByte(), packet?.get(5))
        assertEquals(0x02.toByte(), packet?.get(6))
        assertEquals(0xFF.toByte(), packet?.get(101))
        assertNull(WakeOnLan.packet("02:00:00"))
        assertNull(WakeOnLan.packet("02:00:00:00:00:GG"))
    }

    @Test
    fun touchesOnTheScreenPicture() {
        val view = ScreenView(1080f, 1000f, 1920, 1080)
        assertEquals(ScreenPoint(0, 0), view.toScreen(0f, view.top))
        assertEquals(ScreenPoint(32767, 32767), view.toScreen(540f, 500f))
        assertNull(view.toScreen(540f, 10f))
        assertEquals(0, view.toScreenClamped(540f, 10f)?.y)
        val zoomed = view.transform(1080f, 500f, 2f, 0f, 0f)
        assertEquals(2f, zoomed.zoom, 0.001f)
        // The point under the fingers stays where it was.
        assertEquals(65535, zoomed.toScreen(1080f, 500f)?.x)
        val far = zoomed.transform(0f, 0f, 1f, -100_000f, 0f)
        assertEquals(65535, far.toScreen(1080f, 500f)?.x)
        assertEquals(1f, zoomed.transform(0f, 0f, 0.01f, 0f, 0f).zoom, 0.001f)
        assertEquals(0f, zoomed.transform(0f, 0f, 0.01f, 0f, 0f).panX, 0.001f)
        assertNull(ScreenView(0f, 0f, 0, 0).toScreen(0f, 0f))
    }

    @Test
    fun uzbekApostrophesAreTyped() {
        assertEquals(0, TextTyper.plan("o\u2018zbek g\u02BBisht \u201Csalom\u201D \u2014 ok").skipped)
        assertEquals(KeyMap.forChar('\''), KeyMap.forChar('\u2018'))
    }
}
