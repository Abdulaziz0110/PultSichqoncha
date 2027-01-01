package uz.pult.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class SafeLinkTest {
    private val secret = "123456ABCDEFGH2345"
    private val closing = ArrayList<() -> Unit>()

    @After
    fun closeAll() = closing.asReversed().forEach { it() }

    @Test
    fun keyAgreementVectors() {
        assertEquals(
            "c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552",
            Curve25519.agree(
                hexBytes("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4") ?: error(""),
                hexBytes("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c") ?: error("")
            ).toHex()
        )
        val bob = hexBytes("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb") ?: error("")
        assertEquals("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f", Curve25519.publicOf(bob).toHex())
        repeat(20) {
            val a = Curve25519.newPair()
            val b = Curve25519.newPair()
            assertArrayEquals(Curve25519.agree(a.private, b.public), Curve25519.agree(b.private, a.public))
        }
    }

    @Test
    fun sameKeysAsInPython() {
        val pc = ByteArray(32) { it.toByte() }
        val phone = ByteArray(32) { (it + 32).toByte() }
        val a = SafeKeys(pc, Curve25519.publicOf(pc), Curve25519.publicOf(phone), pc = true)
        val b = SafeKeys(phone, Curve25519.publicOf(pc), Curve25519.publicOf(phone), pc = false)
        // The same numbers are in test_pult_safe.py.
        assertEquals("0f0116d5da57b1eb7f7a3df9c79d13f9c6a415e329b546567a6da996d5fe0fa3", a.phoneKey.toHex())
        assertEquals("4602cc4304bb6614746ad805d62f3f5969c501d24d7969ef01144712c80ea70b", b.proof(secret, "pc"))
        assertTrue(a.proves(secret, "phone", b.proof(secret, "phone")))
        assertFalse(a.proves("123456", "phone", b.proof(secret, "phone")))
    }

    @Test
    fun piecesCanNotBeChangedOrRepeated() {
        val key = ByteArray(32) { 7 }
        val out = SafeBox(key, "test".toByteArray())
        val back = SafeBox(key, "test".toByteArray())
        val one = out.close("bir".toByteArray())
        assertEquals("bir", String(back.open(SafeBox.read(ByteArrayInputStream(one)) ?: error(""))))
        assertTrue(runCatching { back.open(one.copyOfRange(4, one.size)) }.exceptionOrNull() is IOException)
        assertNull(SafeBox.read(ByteArrayInputStream(ByteArray(0))))
        assertTrue(runCatching { SafeBox.read(ByteArrayInputStream(one.copyOf(one.size - 1))) }.exceptionOrNull() is IOException)
        assertTrue(runCatching { SafeBox.read(ByteArrayInputStream(ByteArray(8) { -1 })) }.exceptionOrNull() is IOException)
    }

    @Test
    fun closedFilesOfEverySize() {
        val key = SafeFile.newKey()
        for (size in listOf(0, 1, SafeFile.CHUNK - 1, SafeFile.CHUNK, SafeFile.CHUNK + 1, 3 * SafeFile.CHUNK)) {
            val body = ByteArray(size) { (it * 31).toByte() }
            val closed = ByteArrayOutputStream()
            SafeFile.writer(closed, key).apply {
                for (part in body.toList().chunked(100_001)) write(part.toByteArray())
                finish()
            }
            assertEquals(SafeFile.sealedSize(size.toLong()), closed.size().toLong())
            assertArrayEquals(body, SafeFile.reader(ByteArrayInputStream(closed.toByteArray()), key).readBytes())
            val cut = closed.toByteArray().copyOf(closed.size() - 20)
            assertTrue(runCatching { SafeFile.reader(ByteArrayInputStream(cut), key).readBytes() }.exceptionOrNull() is IOException)
        }
    }

    @Test
    fun secretsInFileNames() {
        assertTrue(PcSecret.isValid(secret) && PcSecret.isLong(secret))
        assertTrue(PcSecret.isValid("123456") && !PcSecret.isLong("123456"))
        for (bad in listOf("", "12345", "123456ABC", "123456ABCDEFGH2341", "12345a")) assertFalse(bad, PcSecret.isValid(bad))
        assertEquals(12, PcSecret.newKey(java.security.SecureRandom()).length)
        assertEquals("PultServer-$secret-192.168.1.5.exe", ShareHttp.programName(secret, "192.168.1.5"))
    }

    /** The real PC program in its test mode. */
    private inner class Program(vararg arguments: String) {
        private val folder = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "pc") }.first { File(it, "pult_server.py").exists() }
        val lines = LinkedBlockingQueue<String>()
        val port = ServerSocket(0).use { it.localPort }
        val process: Process = ProcessBuilder(
            listOf("python3", "-u", "pult_server.py", "--dry-run", "--no-window", "--no-bluetooth", "--name", "UY PC", "--port", port.toString()) + arguments
        ).directory(folder).redirectErrorStream(true).start()

        init {
            closing.add { process.destroyForcibly() }
            thread(isDaemon = true) { process.inputStream.bufferedReader().forEachLine { lines.add(it) } }
            until("ishlayapti")
        }

        fun until(part: String): String {
            val seen = ArrayList<String>()
            while (true) {
                val line = lines.poll(15, TimeUnit.SECONDS) ?: throw AssertionError("No \"$part\" in $seen")
                if (part in line) return line
                seen.add(line)
            }
        }
    }

    private fun needPython() = assumeTrue(runCatching { ProcessBuilder("python3", "--version").start().waitFor() == 0 }.getOrDefault(false))

    private fun connect(port: Int): PcWire {
        val socket = Socket("127.0.0.1", port).apply { soTimeout = 10_000 }
        closing.add(socket::close)
        return PcWire(socket.getInputStream(), socket.getOutputStream())
    }

    @Test
    fun phoneConnectsToTheRealProgram() {
        needPython()
        val program = Program("--code", secret)
        val wrong = PcHandshake.dial(connect(program.port), "654321", mustSeal = false)
        assertEquals(PcHandshake.Result.Refused(PcHandshake.Refusal.WRONG_CODE), wrong)

        // The short code that the window shows is enough once; afterwards the phone knows the long one.
        val wire = connect(program.port)
        assertEquals(PcHandshake.Result.Done("UY PC", secret), PcHandshake.dial(wire, "123456", mustSeal = false))
        assertTrue(wire.sealed)
        val info = PcProtocol.parse(wire.readLine() ?: error("")) as PcMessage.Info
        assertEquals(4, info.info.version)
        assertTrue(info.info.hasScreen && info.info.hasVolume && info.info.hasWindows)

        wire.write(NetProtocol.move(5, -7))
        program.until("('move', 5, -7)")
        for (line in NetProtocol.textLines("O\u2018zbek \u0434\u0443\u043d\u0451")) wire.write(line)
        program.until("O\u2018zbek \u0434\u0443\u043d\u0451")
        wire.write(PcProtocol.setVolume(64))
        assertEquals(PcMessage.Volume(64, false), PcProtocol.parse(wire.readLine() ?: error("")))
        wire.write(PcProtocol.GET_WINDOWS)
        val windows = (PcProtocol.parse(wire.readLine() ?: error("")) as PcMessage.Windows).windows
        assertEquals("Darslik - PowerPoint", windows[0].title)
        wire.write(PcProtocol.requestFrame(1280, 60, true))
        val picture = wire.read() as PcPiece.Picture
        assertEquals(16 to 9, picture.width to picture.height)
        assertEquals(0xFF.toByte(), picture.jpeg[0])

        assertEquals(PcHandshake.Result.Done("UY PC", secret), PcHandshake.dial(connect(program.port), secret, mustSeal = true))
    }

    @Test
    fun theRealProgramConnectsToThePhone() {
        needPython()
        // The program always calls port 47823 of the phone.
        val listener = runCatching { ServerSocket(NetProtocol.PHONE_PORT) }.getOrNull()
        assumeTrue(listener != null)
        listener ?: return
        listener.soTimeout = 15_000
        closing.add(listener::close)
        val program = Program("--code", secret, "--phone", "127.0.0.1")
        fun accept(mine: String): Pair<PcWire, PcHandshake.Result> {
            val socket = listener.accept().apply { soTimeout = 10_000 }
            closing.add(socket::close)
            val wire = PcWire(socket.getInputStream(), socket.getOutputStream())
            return wire to PcHandshake.accept(wire, mine, allowOpen = true)
        }
        assertEquals(PcHandshake.Result.Refused(PcHandshake.Refusal.WRONG_CODE), accept("123456ZZZZZZ2345ZZ".take(18)).second)
        val (wire, result) = accept(secret)
        assertEquals(PcHandshake.Result.Done("UY PC", secret), result)
        assertTrue(wire.sealed)
        wire.write(NetProtocol.scroll(1, 0))
        program.until("('scroll', 1, 0)")
    }

    @Test
    fun programsOfVersionThreeStillWorkUntilTheyAreReplaced() {
        for (mustSeal in listOf(false, true)) {
            ServerSocket(0).use { server ->
                thread(isDaemon = true) {
                    server.accept().use { old ->
                        val reader = old.getInputStream().bufferedReader()
                        old.getOutputStream().write("HELLO 0011223344556677\n".toByteArray())
                        val right = reader.readLine() == NetProtocol.auth("123456", "0011223344556677")
                        old.getOutputStream().write((if (right) "OK " + NetProtocol.encodeBase64("Eski") + "\n" else "NO\n").toByteArray())
                        reader.readLine()
                    }
                }
                val wire = connect(server.localPort)
                val expected = if (mustSeal) PcHandshake.Result.Refused(PcHandshake.Refusal.OLD_PROGRAM) else PcHandshake.Result.Done("Eski", secret)
                assertEquals(expected, PcHandshake.dial(wire, secret, mustSeal))
                assertFalse(wire.sealed)
            }
        }
    }
}
