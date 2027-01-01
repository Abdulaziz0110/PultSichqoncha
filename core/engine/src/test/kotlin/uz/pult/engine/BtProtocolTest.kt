package uz.pult.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class BtProtocolTest {
    @Test
    fun greetingRoundTrip() {
        assertEquals("Ofis-PC", NetProtocol.parsePcGreeting(NetProtocol.pcGreeting("Ofis-PC")))
        assertEquals("Kompyuter ўз", NetProtocol.parsePcGreeting(NetProtocol.pcGreeting("Kompyuter ўз")))
    }

    @Test
    fun badGreetings() {
        assertNull(NetProtocol.parsePcGreeting(null))
        assertNull(NetProtocol.parsePcGreeting("HELLO 1234"))
        assertEquals("PC", NetProtocol.parsePcGreeting("PCBT"))
        assertEquals("PC", NetProtocol.parsePcGreeting("PCBT !!!"))
    }

    @Test
    fun uuidIsValid() {
        assertEquals(NetProtocol.BT_SERVICE_UUID, UUID.fromString(NetProtocol.BT_SERVICE_UUID).toString())
    }

    @Test
    fun reportSizesMatchReports() {
        assertEquals(HidReports.mouse(0, 0, 0, 0, 0).size, HidDescriptor.reportSize(HidDescriptor.ID_MOUSE))
        assertEquals(HidReports.keyboard(0, IntArray(0)).size, HidDescriptor.reportSize(HidDescriptor.ID_KEYBOARD))
        assertEquals(HidReports.consumer(0).size, HidDescriptor.reportSize(HidDescriptor.ID_CONSUMER))
        assertEquals(-1, HidDescriptor.reportSize(9))
    }

    @Test
    fun functionKeys() {
        assertEquals(Keys.F1, Keys.function(1))
        assertEquals(Keys.F12, Keys.function(12))
        assertEquals(Keys.F12, Keys.function(99))
    }
}
