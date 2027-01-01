package uz.pult.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneLinkProtocolTest {
    private val nonce = "0011223344556677"

    @Test
    fun computerMustKnowTheCode() {
        val proof = NetProtocol.hmacHex("123456", "pc:$nonce")
        val line = "PC $proof aabbccddeeff0011 " + NetProtocol.encodeBase64("Uy-PC")
        assertEquals(PcHello("aabbccddeeff0011", "Uy-PC"), NetProtocol.parsePcHello(line, "123456", nonce))
        assertNull(NetProtocol.parsePcHello(line, "123457", nonce))
        assertNull(NetProtocol.parsePcHello(line, "123456", "1011223344556677"))
        assertNull(NetProtocol.parsePcHello("PC $proof x", "123456", nonce))
        assertNull(NetProtocol.parsePcHello("PC", "123456", nonce))
        assertNull(NetProtocol.parsePcHello(null, "123456", nonce))
    }

    @Test
    fun proofOfComputerDiffersFromProofOfPhone() {
        val phoneProof = NetProtocol.hmacHex("123456", nonce)
        assertNull(NetProtocol.parsePcHello("PC $phoneProof aabbccddeeff0011", "123456", nonce))
    }

    @Test
    fun lines() {
        assertEquals("PULTPHONE! 47823", NetProtocol.phoneDiscoveryReply(NetProtocol.PHONE_PORT))
        assertEquals("PHONE $nonce", NetProtocol.phoneGreeting(nonce))
        assertEquals("G 8080 /d/abc 1 YS5wZGY=", NetProtocol.fetch(8080, "/d/abc", true, "a.pdf"))
    }
}
