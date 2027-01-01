package uz.pult.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ShareServerTest {
    private class Answer(val status: Int, val headers: Map<String, String>, val body: ByteArray) {
        val text: String get() = String(body, Charsets.UTF_8)
    }

    private val video = ByteArray(300_000) { (it % 251).toByte() }
    private val received = ConcurrentHashMap<String, ByteArray>()
    private val events = CopyOnWriteArrayList<Transfer>()

    @Volatile
    private var visitorList: List<Visitor> = emptyList()

    private val backend = object : ShareBackend {
        override val pinPage = "PIN[{{ERROR}}][{{BLOCKED}}][{{NUMBER}}][{{ASK}}]"
        override val mainPage = "MAIN[{{PROGRAM}}][{{EMPTY}}]{{FILES}}"
        override fun files() = listOf(
            SharedFile("v1", "Dars <1>.mp4", video.size.toLong(), "video/mp4") { ByteArrayInputStream(video) },
            SharedFile("h1", "x.html", -1, "text/html") { ByteArrayInputStream("<b>".toByteArray()) },
            SharedFile("gone", "gone.txt", 5, "text/plain") { throw IOException("gone") }
        )
        override fun program() = SharedFile("pc", "PultServer.exe", 4, "application/octet-stream") { ByteArrayInputStream("MZ12".toByteArray()) }
        override fun programCode() = "482913"
        override fun receive(name: String, length: Long, input: InputStream) {
            received[name] = input.readBytes()
        }
        override fun onVisitors(visitors: List<Visitor>) {
            visitorList = visitors
        }
        override fun onTransfer(transfer: Transfer) {
            events.add(transfer)
        }
    }

    private var now = 0L
    private val server = ShareServer(backend, "4821", clock = { now })
    private var port = 0

    @Before
    fun start() {
        port = server.start(listOf(0))
    }

    @After
    fun stop() = server.stop()

    private fun call(head: String, body: ByteArray = ByteArray(0), closeEarly: Boolean = false): Answer {
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 5000
            val output = socket.getOutputStream()
            output.write((head.replace("\n", "\r\n") + "\r\n\r\n").toByteArray(Charsets.UTF_8))
            output.write(body)
            output.flush()
            if (closeEarly) socket.shutdownOutput()
            val buffer = ByteArrayOutputStream()
            socket.getInputStream().copyTo(buffer)
            val raw = buffer.toByteArray()
            val text = String(raw, Charsets.ISO_8859_1)
            val end = text.indexOf("\r\n\r\n")
            val lines = text.substring(0, end).split("\r\n")
            val headers = lines.drop(1).associate { it.substringBefore(": ").lowercase() to it.substringAfter(": ") }
            return Answer(lines[0].split(' ')[1].toInt(), headers, raw.copyOfRange(end + 4, raw.size))
        }
    }

    private fun tryPin(pin: String): Answer {
        val body = "pin=$pin".toByteArray()
        return call("POST /pin HTTP/1.1\nContent-Length: ${body.size}", body)
    }

    private fun login(): String {
        val answer = tryPin("4821")
        assertEquals(303, answer.status)
        return answer.headers.getValue("set-cookie").substringBefore(';')
    }

    @Test
    fun nothingIsServedWithoutPin() {
        assertTrue(call("GET / HTTP/1.1").text.startsWith("PIN[hide][hide]["))
        assertEquals(303, call("GET /f/v1 HTTP/1.1").status)
        assertEquals(303, call("GET /pc HTTP/1.1").status)
        assertEquals(303, call("GET /f/v1 HTTP/1.1\nCookie: pult=abc").status)
        assertEquals(403, call("POST /upload?name=a HTTP/1.1\nX-Pult: 1\nContent-Length: 0").status)
        assertEquals(404, call("GET /d/unknownunknownunknown HTTP/1.1").status)
        assertTrue(tryPin("0000").text.startsWith("PIN[][hide]"))
    }

    @Test
    fun visitorIsLetInFromThePhone() {
        val agent = "User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/140.0 Safari/537.36"
        val first = call("GET / HTTP/1.1\n$agent")
        val cookie = first.headers.getValue("set-cookie").substringBefore(';')
        val visitor = visitorList.single()
        assertEquals("Chrome, Windows", visitor.device)
        assertEquals("127.0.0.1", visitor.address)
        assertTrue(first.text, first.text.contains("[${visitor.number}][]"))
        assertEquals("wait", call("GET /wait HTTP/1.1\nCookie: $cookie").text)
        // Reloading the page keeps the same number.
        assertTrue(call("GET / HTTP/1.1\nCookie: $cookie").text.contains("[${visitor.number}]"))
        server.answerVisitor(visitor.id, allow = true)
        assertTrue(visitorList.isEmpty())
        assertEquals("ok", call("GET /wait HTTP/1.1\nCookie: $cookie").text)
        assertTrue(call("GET / HTTP/1.1\nCookie: $cookie").text.startsWith("MAIN"))
    }

    @Test
    fun refusedOrForgottenVisitorStaysOutside() {
        val cookie = call("GET / HTTP/1.1").headers.getValue("set-cookie").substringBefore(';')
        server.answerVisitor(visitorList.single().id, allow = false)
        assertEquals("no", call("GET /wait HTTP/1.1\nCookie: $cookie").text)
        // A refused device does not ask again at once, but the PIN still works.
        assertTrue(call("GET / HTTP/1.1").text.endsWith("[][hide]"))
        assertTrue(visitorList.isEmpty())
        now += 61_000
        assertEquals("gone", call("GET /wait HTTP/1.1").text)
        // An id that never waited can not be let in.
        server.answerVisitor("made-up", allow = true)
        assertEquals(303, call("GET /f/v1 HTTP/1.1\nCookie: pult=made-up").status)
        val late = call("GET / HTTP/1.1").headers.getValue("set-cookie").substringBefore(';')
        now += 181_000
        assertEquals("gone", call("GET /wait HTTP/1.1\nCookie: $late").text)
    }

    @Test
    fun oneDeviceWaitsOnlyOnce() {
        repeat(3) { call("GET / HTTP/1.1") }
        assertEquals(1, visitorList.size)
        login()
        assertEquals(303, call("GET /f/v1 HTTP/1.1").status)
    }

    @Test
    fun qrCodeKeyOpensThePage() {
        assertEquals(16, server.loginKey.length)
        val answer = call("GET /?k=${server.loginKey} HTTP/1.1")
        assertEquals(303, answer.status)
        val cookie = answer.headers.getValue("set-cookie").substringBefore(';')
        assertTrue(call("GET / HTTP/1.1\nCookie: $cookie").text.startsWith("MAIN"))
        assertTrue(call("GET /?k=wrong HTTP/1.1").text.startsWith("PIN"))
    }

    @Test
    fun computerProgramSendsFilesWithItsTicket() {
        val path = server.uploadTicket()
        assertTrue(path, Regex("/u/[A-Za-z0-9_-]{16,64}").matches(path))
        val data = ByteArray(5000) { it.toByte() }
        assertEquals(200, call("POST $path?name=hisobot.xlsx HTTP/1.1\nX-Pult: 1\nContent-Length: 5000", data).status)
        assertArrayEquals(data, received["hisobot.xlsx"])
        assertEquals(403, call("POST /u/unknownunknownunknown?name=a HTTP/1.1\nX-Pult: 1\nContent-Length: 0").status)
    }

    @Test
    fun guessingIsBlockedForAMinute() {
        repeat(5) { assertEquals(200, tryPin("0000").status) }
        assertEquals(429, tryPin("4821").status)
        now += 61_000
        assertEquals(303, tryPin("4821").status)
    }

    @Test
    fun pageListsEscapedFiles() {
        val page = call("GET / HTTP/1.1\nCookie: " + login()).text
        assertTrue(page, page.startsWith("MAIN[][hide]"))
        assertTrue(page, page.contains("Dars &lt;1&gt;.mp4"))
        assertFalse(page, page.contains("<1>"))
    }

    @Test
    fun programNameCarriesCodeAndAddress() {
        val answer = call("GET /pc HTTP/1.1\nCookie: " + login())
        assertEquals("MZ12", answer.text)
        assertTrue(answer.headers.getValue("content-disposition").contains("filename=\"PultServer-482913-127.0.0.1.exe\""))
        assertTrue(events.any { it.kind == TransferKind.PROGRAM && it.finished && !it.failed })
    }

    @Test
    fun fileIsSentWholeAndInPieces() {
        val cookie = login()
        val whole = call("GET /f/v1 HTTP/1.1\nCookie: $cookie")
        assertEquals(200, whole.status)
        assertArrayEquals(video, whole.body)
        assertTrue(whole.headers.getValue("content-disposition").startsWith("inline"))
        val piece = call("GET /f/v1 HTTP/1.1\nCookie: $cookie\nRange: bytes=100000-199999")
        assertEquals(206, piece.status)
        assertEquals("bytes 100000-199999/300000", piece.headers["content-range"])
        assertArrayEquals(video.copyOfRange(100_000, 200_000), piece.body)
        val head = call("HEAD /f/v1 HTTP/1.1\nCookie: $cookie")
        assertEquals("300000", head.headers["content-length"])
        assertEquals(0, head.body.size)
    }

    @Test
    fun htmlIsOnlyDownloadedAndMissingFileIsReported() {
        val cookie = login()
        val html = call("GET /f/h1 HTTP/1.1\nCookie: $cookie")
        assertTrue(html.headers.getValue("content-disposition").startsWith("attachment"))
        assertEquals("nosniff", html.headers["x-content-type-options"])
        assertEquals("<b>", html.text)
        assertEquals(404, call("GET /f/gone HTTP/1.1\nCookie: $cookie").status)
        assertEquals(404, call("GET /f/nope HTTP/1.1\nCookie: $cookie").status)
    }

    @Test
    fun ticketWorksWithoutPin() {
        val path = server.ticket(backend.files()[0])
        assertTrue(path, Regex("/d/[A-Za-z0-9_-]{16,64}").matches(path))
        assertArrayEquals(video, call("GET $path HTTP/1.1").body)
    }

    @Test
    fun uploadIsStored() {
        val cookie = login()
        val data = ByteArray(200_000) { (it % 13).toByte() }
        val name = "..%2FO%E2%80%98zbek%20fayl.txt"
        val ok = call("POST /upload?name=$name HTTP/1.1\nCookie: $cookie\nX-Pult: 1\nContent-Length: ${data.size}", data)
        assertEquals(200, ok.status)
        assertEquals(setOf("_O\u2018zbek fayl.txt"), received.keys.toSet())
        assertArrayEquals(data, received.values.first())
        assertEquals(403, call("POST /upload?name=a HTTP/1.1\nCookie: $cookie\nContent-Length: 1", byteArrayOf(1)).status)
        assertEquals(411, call("POST /upload?name=a HTTP/1.1\nCookie: $cookie\nX-Pult: 1").status)
    }

    @Test
    fun brokenUploadIsReported() {
        val answer = call(
            "POST /upload?name=b HTTP/1.1\nCookie: ${login()}\nX-Pult: 1\nContent-Length: 100",
            ByteArray(10),
            closeEarly = true
        )
        assertEquals(500, answer.status)
        assertFalse(received.containsKey("b"))
        assertTrue(events.any { it.kind == TransferKind.FROM_COMPUTER && it.failed })
    }

    @Test
    fun strangersFromTheInternetAreRefused() {
        val closed = ShareServer(backend, "1", acceptPeer = { false })
        val other = closed.start(listOf(0))
        try {
            Socket("127.0.0.1", other).use { socket ->
                socket.soTimeout = 5000
                val n = try {
                    socket.getOutputStream().write("GET / HTTP/1.1\r\n\r\n".toByteArray())
                    socket.getInputStream().read()
                } catch (e: IOException) {
                    -1
                }
                assertEquals(-1, n)
            }
        } finally {
            closed.stop()
        }
    }

    @Test
    fun ranges() {
        assertEquals(ByteSpan(0, 9), ShareHttp.parseRange("bytes=0-", 10))
        assertEquals(ByteSpan(5, 9), ShareHttp.parseRange("bytes=5-100", 10))
        assertEquals(ByteSpan(7, 9), ShareHttp.parseRange("bytes=-3", 10))
        for (bad in listOf(null, "bytes=10-", "bytes=5-2", "bytes=a-b", "bytes=0-1,3-4", "items=0-1", "bytes=-0")) {
            assertNull(bad, ShareHttp.parseRange(bad, 10))
        }
        assertNull(ShareHttp.parseRange("bytes=0-", -1))
    }

    @Test
    fun heads() {
        val head = ShareHttp.parseHead("GET /a%20b?x=1%262&y=+ HTTP/1.1\nHost: h\nCookie: a=1; pult=zz\n\n")
        assertNotNull(head)
        assertEquals("/a b", head?.path)
        assertEquals("1&2", head?.query?.get("x"))
        assertEquals(" ", head?.query?.get("y"))
        assertEquals("zz", head?.cookie("pult"))
        assertNull(ShareHttp.parseHead("hello"))
        assertNull(ShareHttp.parseHead("GET http://x/ HTTP/1.1\n\n"))
    }

    @Test
    fun namesAndInterfaces() {
        assertEquals("fayl", ShareHttp.safeFileName(".."))
        assertEquals("a_b.txt", ShareHttp.safeFileName("a/b.txt"))
        assertTrue(ShareHttp.safeFileName("x".repeat(300) + ".pdf").endsWith(".pdf"))
        assertTrue(ShareHttp.safeFileName("x".repeat(300) + ".pdf").length <= 120)
        assertEquals(0, Lan.interfaceRank("wlan0"))
        assertEquals(-1, Lan.interfaceRank("rmnet_data1"))
        assertEquals(-1, Lan.interfaceRank("tun0"))
        assertEquals("1.5 MB", Lan.formatSize(1_572_864))
        assertEquals("512 B", Lan.formatSize(512))
    }

    @Test
    fun closedFilesForThePcProgram() {
        val key = SafeFile.newKey()
        val path = server.ticket(backend.files()[0], key)
        val answer = call("GET $path HTTP/1.1")
        assertEquals(200, answer.status)
        assertEquals(SafeFile.sealedSize(video.size.toLong()).toString(), answer.headers["content-length"])
        assertFalse(answer.body.copyOf(1000).contentEquals(video.copyOf(1000)))
        assertArrayEquals(video, SafeFile.reader(ByteArrayInputStream(answer.body), key).readBytes())
        assertEquals(Triple(video.size.toLong(), true, false), events.last().let { Triple(it.done, it.finished, it.failed) })
        // Size not known in advance.
        val open = call("GET ${server.ticket(backend.files()[1], key)} HTTP/1.1")
        assertEquals("<b>", String(SafeFile.reader(ByteArrayInputStream(open.body), key).readBytes()))
    }

    @Test
    fun closedFilesFromThePcProgram() {
        val batch = SafeFile.newKey()
        val path = server.uploadTicket(batch)
        val body = ByteArrayOutputStream().also { out ->
            SafeFile.writer(out, SafeFile.keyOf(batch, "aa01")).apply {
                write(video)
                finish()
            }
        }.toByteArray()
        fun post(query: String, data: ByteArray) = call("POST $path?name=Dars.mp4$query HTTP/1.1\nX-Pult: 1\nContent-Length: ${data.size}", data)
        assertEquals(200, post("&sealed=aa01&size=${video.size}", body).status)
        assertArrayEquals(video, received["Dars.mp4"])
        // Open files, a wrong key and a missing size are not accepted over a closed link.
        received.clear()
        assertEquals(400, post("", video).status)
        assertEquals(400, post("&sealed=aa01", body).status)
        assertEquals(500, post("&sealed=aa02&size=${video.size}", body).status)
        assertTrue(received.isEmpty())
        // The open link of old programs does not take closed files.
        val old = server.uploadTicket()
        assertEquals(400, call("POST $old?name=a&sealed=aa01&size=5 HTTP/1.1\nX-Pult: 1\nContent-Length: ${body.size}", body).status)
    }

    @Test
    fun filesForATv() {
        val path = server.mediaPath(backend.files()[0])
        assertTrue(path, path.startsWith("/m/") && path.endsWith("/media.mp4"))
        val head = call("HEAD $path HTTP/1.1")
        assertEquals("video/mp4", head.headers["content-type"])
        assertEquals("bytes", head.headers["accept-ranges"])
        assertEquals("Streaming", head.headers["transfermode.dlna.org"])
        assertTrue(head.headers.getValue("contentfeatures.dlna.org").startsWith("DLNA.ORG_OP=01"))
        val part = call("GET $path HTTP/1.1\nRange: bytes=100-199")
        assertEquals(206, part.status)
        assertArrayEquals(video.copyOfRange(100, 200), part.body)
        assertEquals(404, call("GET /m/abc/media.mp4 HTTP/1.1").status)
    }
}
