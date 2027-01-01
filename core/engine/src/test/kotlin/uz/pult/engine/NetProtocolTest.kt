package uz.pult.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetProtocolTest {
    @Test
    fun commandLines() {
        assertEquals("M 5 -3", NetProtocol.move(5, -3))
        assertEquals("S -2 1", NetProtocol.scroll(-2, 1))
        assertEquals("B 1 1", NetProtocol.button(1, true))
        assertEquals("B 2 0", NetProtocol.button(2, false))
        assertEquals("K 1 6", NetProtocol.key(Modifiers.CTRL, Keys.C))
        assertEquals("C 233", NetProtocol.consumer(ConsumerKeys.VOLUME_UP))
    }

    @Test
    fun hmacMatchesKnownVector() {
        assertEquals(
            "f0bc21370ffdf01aebadc7c49d33a8e54d3461a6f3d6e117b4c7a5563efad49f",
            NetProtocol.hmacHex("123456", "abcdef0123456789")
        )
        assertEquals(
            "AUTH f0bc21370ffdf01aebadc7c49d33a8e54d3461a6f3d6e117b4c7a5563efad49f",
            NetProtocol.auth("123456", "abcdef0123456789")
        )
    }

    @Test
    fun helloParsing() {
        assertEquals("abcdef0123456789", NetProtocol.parseHello("HELLO abcdef0123456789"))
        assertEquals("abcdef0123456789", NetProtocol.parseHello("HELLO abcdef0123456789\r"))
        assertNull(NetProtocol.parseHello(null))
        assertNull(NetProtocol.parseHello("HI abcdef0123456789"))
        assertNull(NetProtocol.parseHello("HELLO short"))
        assertNull(NetProtocol.parseHello("HELLO ZZZZZZZZZZZZZZZZ"))
        assertNull(NetProtocol.parseHello("HELLO abcdef0123456789 extra"))
    }

    @Test
    fun okParsing() {
        assertEquals("PC-Do'kon", NetProtocol.parseOk("OK UEMtRG8na29u"))
        assertEquals("PC", NetProtocol.parseOk("OK"))
        assertEquals("PC", NetProtocol.parseOk("OK ***"))
        assertNull(NetProtocol.parseOk("NO"))
        assertNull(NetProtocol.parseOk(null))
    }

    @Test
    fun discoveryReplyParsing() {
        val reply = NetProtocol.parseDiscoveryReply("PULT! 47822 UEMtRG8na29u")
        assertEquals(DiscoveryReply(47822, "PC-Do'kon"), reply)
        assertEquals(DiscoveryReply(5000, "PC"), NetProtocol.parseDiscoveryReply("PULT! 5000"))
        assertNull(NetProtocol.parseDiscoveryReply("PULT! 99999"))
        assertNull(NetProtocol.parseDiscoveryReply("PULT! abc"))
        assertNull(NetProtocol.parseDiscoveryReply("HELLO 1"))
    }

    @Test
    fun textIsBase64Utf8() {
        val lines = NetProtocol.textLines("Salom, \u0414\u0443\u043D\u0451 o\u2018")
        assertEquals(listOf("T U2Fsb20sINCU0YPQvdGRIG/igJg="), lines)
    }

    @Test
    fun longTextIsSplitWithoutBreakingSurrogates() {
        val text = "a".repeat(499) + "\uD83D\uDE00" + "b".repeat(10)
        val lines = NetProtocol.textLines(text)
        assertEquals(2, lines.size)
        val joined = lines.joinToString("") { NetProtocol.decodeBase64(it.substring(2)) ?: "" }
        assertEquals(text, joined)
    }

    @Test
    fun emptyTextHasNoLines() {
        assertTrue(NetProtocol.textLines("").isEmpty())
    }

    @Test
    fun codeValidation() {
        assertTrue(NetProtocol.isValidCode("123456"))
        assertTrue(NetProtocol.isValidCode("000000"))
        assertFalse(NetProtocol.isValidCode("12345"))
        assertFalse(NetProtocol.isValidCode("1234567"))
        assertFalse(NetProtocol.isValidCode("12a456"))
        assertFalse(NetProtocol.isValidCode(""))
    }

    @Test
    fun hostPortParsing() {
        assertEquals(HostPort("192.168.1.5", 47822), NetProtocol.parseHostPort("192.168.1.5"))
        assertEquals(HostPort("192.168.1.5", 5000), NetProtocol.parseHostPort(" 192.168.1.5:5000 "))
        assertEquals(HostPort("pc-dokon", 47822), NetProtocol.parseHostPort("pc-dokon"))
        assertNull(NetProtocol.parseHostPort(""))
        assertNull(NetProtocol.parseHostPort("   "))
        assertNull(NetProtocol.parseHostPort("1.2.3.4:0"))
        assertNull(NetProtocol.parseHostPort("1.2.3.4:abc"))
        assertNull(NetProtocol.parseHostPort(":5000"))
        assertNull(NetProtocol.parseHostPort("::1"))
        assertNull(NetProtocol.parseHostPort("1.2.3.4 5"))
    }
}
