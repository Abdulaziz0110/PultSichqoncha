package uz.pult.engine

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Base64
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/** A file offered by the phone. [size] is -1 when it is not known in advance. */
class SharedFile(
    val id: String,
    val name: String,
    val size: Long,
    val mime: String,
    val open: () -> InputStream
)

/** A browser that opened the phone's page and waits for the user to allow it on the phone. */
data class Visitor(val id: String, val number: Int, val address: String, val device: String)

enum class TransferKind { PROGRAM, TO_SCREEN, FROM_COMPUTER }

data class Transfer(
    val id: Long,
    val kind: TransferKind,
    val name: String,
    val done: Long,
    val total: Long,
    val finished: Boolean = false,
    val failed: Boolean = false
)

/** What the server offers; implemented by the Android app. Methods are called from server threads. */
interface ShareBackend {
    /** HTML of the first page: "{{NUMBER}}" of the visitor, "{{ERROR}}" and "{{BLOCKED}}" are class names ("" or "hide"). */
    val pinPage: String

    /** HTML of the main page with "{{PROGRAM}}", "{{EMPTY}}" (class names) and "{{FILES}}" (list items). */
    val mainPage: String

    fun files(): List<SharedFile>

    /** The PC program, or null when this build does not contain it. */
    fun program(): SharedFile?

    /** Code the PC program will use; it becomes a part of the program's file name. */
    fun programCode(): String

    /** Stores an uploaded file; must remove a partly written one when reading [input] fails. */
    @Throws(IOException::class)
    fun receive(name: String, length: Long, input: InputStream)

    fun onTransfer(transfer: Transfer)

    /** Browsers that wait for permission; called whenever the list changes. */
    fun onVisitors(visitors: List<Visitor>) = Unit
}

/**
 * Small HTTP server of the phone: a computer, a TV or an interactive panel in the same network opens its address in
 * a browser, is allowed on the phone (or enters the PIN) and downloads the PC program or shared files, or sends files to the phone.
 *
 * Files for the PC program go through one-off "tickets" (/d/...), so the program needs no PIN.
 */
class ShareServer(
    private val backend: ShareBackend,
    val pin: String,
    private val acceptPeer: (InetAddress) -> Boolean = Lan::isLocalPeer,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    private val random = SecureRandom()
    private val sessions = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val tickets = ConcurrentHashMap<String, Ticket>()
    private val sockets = Collections.newSetFromMap(ConcurrentHashMap<Socket, Boolean>())

    /** Upload tickets with the key the files are closed with ("" = open). */
    private val uploads = ConcurrentHashMap<String, String>()
    private val waiting = LinkedHashMap<String, WaitingVisitor>()

    /** Addresses the user sent away: they may use the PIN, but do not ask again for a while. Guarded by [waiting]. */
    private val refused = HashMap<String, Long>()

    /** Opens the page without PIN: part of the QR code on the phone. */
    val loginKey: String = token().take(LOGIN_KEY_LENGTH)
    private val limiter = AttemptLimiter(clock = clock)
    private val transferIds = AtomicLong()
    private val workers = ThreadPoolExecutor(0, MAX_CLIENTS, 20, TimeUnit.SECONDS, SynchronousQueue())

    @Volatile
    private var listener: ServerSocket? = null

    /** Starts listening on the first free port of [ports] (0 = any) and returns it. */
    @Throws(IOException::class)
    fun start(ports: List<Int>): Int {
        var problem: IOException? = null
        for (port in ports) {
            val socket = ServerSocket()
            try {
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(port), 16)
            } catch (e: IOException) {
                socket.close()
                problem = e
                continue
            }
            listener = socket
            thread(name = "share-accept", isDaemon = true) { acceptLoop(socket) }
            return socket.localPort
        }
        throw problem ?: IOException("No port to listen on")
    }

    fun stop() {
        try {
            listener?.close()
        } catch (e: IOException) {
            // Already closed.
        }
        listener = null
        for (socket in sockets) closeQuietly(socket)
        workers.shutdownNow()
        sessions.clear()
        tickets.clear()
        uploads.clear()
        synchronized(waiting) {
            waiting.clear()
            refused.clear()
        }
        backend.onVisitors(emptyList())
    }

    private class Ticket(val file: SharedFile, val key: String?)

    /** Path under which the PC program can download [file] without the PIN; with [key] the file travels closed. */
    fun ticket(file: SharedFile, key: String? = null): String {
        val id = token()
        tickets[id] = Ticket(file, key)
        return "/d/$id"
    }

    /** Path a TV can play [file] from. The name at the end helps TVs that look at the extension. */
    fun mediaPath(file: SharedFile): String {
        val id = token()
        tickets[id] = Ticket(file, null)
        val extension = file.name.substringAfterLast('.', "").filter { it.isLetterOrDigit() }.take(5)
        return "/m/$id/media" + if (extension.isEmpty()) "" else ".$extension"
    }

    /** Path to which the PC program may send files without the PIN. */
    fun uploadTicket(key: String? = null): String {
        val id = token()
        uploads[id] = key.orEmpty()
        return "/u/$id"
    }

    // ------------------------------------------------------------------ visitors
    private class WaitingVisitor(val visitor: Visitor, val since: Long)

    /** Lets the browser in (the user compared the number) or sends it away. */
    fun answerVisitor(id: String, allow: Boolean) {
        synchronized(waiting) {
            val known = waiting.remove(id)
            if (known != null && allow) sessions.add(id)
            if (known != null && !allow) refused[known.visitor.address] = clock()
        }
        publishVisitors()
    }

    private fun publishVisitors() {
        val now = clock()
        val list = synchronized(waiting) {
            waiting.values.removeAll { now - it.since > VISITOR_MS }
            waiting.values.map { it.visitor }
        }
        backend.onVisitors(list)
    }

    /** Returns the waiting visitor of this browser, creating one when needed (one per address). */
    private fun visitorFor(cookie: String?, peer: String, userAgent: String): Visitor? {
        val now = clock()
        val visitor = synchronized(waiting) {
            waiting.values.removeAll { now - it.since > VISITOR_MS }
            val known = cookie?.let { waiting[it] }
            if (known != null) return known.visitor
            refused.values.removeAll { now - it > REFUSED_MS }
            if (peer in refused) return null
            waiting.values.removeAll { it.visitor.address == peer }
            if (waiting.size >= MAX_VISITORS) return null
            val used = waiting.values.map { it.visitor.number }
            var number: Int
            do number = 10 + random.nextInt(90) while (number in used)
            val next = Visitor(token(), number, peer, ShareHttp.deviceName(userAgent))
            waiting[next.id] = WaitingVisitor(next, now)
            next
        }
        publishVisitors()
        return visitor
    }

    private fun isRefused(peer: String): Boolean = synchronized(waiting) {
        val since = refused[peer] ?: return false
        clock() - since <= REFUSED_MS
    }

    private fun isWaiting(cookie: String?): Boolean = synchronized(waiting) {
        val since = cookie?.let { waiting[it] }?.since ?: return false
        clock() - since <= VISITOR_MS
    }

    private fun token(): String {
        val bytes = ByteArray(24)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun acceptLoop(server: ServerSocket) {
        while (!server.isClosed) {
            val socket = try {
                server.accept()
            } catch (e: IOException) {
                if (server.isClosed) return
                continue
            }
            if (!acceptPeer(socket.inetAddress)) {
                closeQuietly(socket)
                continue
            }
            sockets.add(socket)
            try {
                workers.execute { serve(socket) }
            } catch (e: RejectedExecutionException) {
                sockets.remove(socket)
                closeQuietly(socket)
            }
        }
    }

    private fun serve(socket: Socket) {
        try {
            socket.soTimeout = READ_TIMEOUT_MS
            val input = BufferedInputStream(socket.getInputStream(), BUFFER)
            val head = ShareHttp.readHead(input) ?: return
            handle(socket, head, input, socket.getOutputStream())
            finish(socket, input)
        } catch (e: IOException) {
            // The browser went away or was too slow: nothing to answer.
        } finally {
            sockets.remove(socket)
            closeQuietly(socket)
        }
    }

    /** Closing with unread input would reset the connection and the browser could lose the answer. */
    private fun finish(socket: Socket, input: InputStream) {
        socket.shutdownOutput()
        socket.soTimeout = CLOSE_TIMEOUT_MS
        val buffer = ByteArray(8192)
        var left = MAX_LEFTOVER
        while (left > 0) {
            val n = input.read(buffer)
            if (n < 0) return
            left -= n
        }
    }

    private fun handle(socket: Socket, head: HttpHead, input: InputStream, output: OutputStream) {
        val get = head.method == "GET" || head.method == "HEAD"
        if (get && head.path.startsWith("/d/")) {
            val ticket = tickets[head.path.substring(3)]
            when {
                ticket == null -> sendText(output, 404, "Not found")
                ticket.key != null -> sendClosedFile(output, ticket.file, ticket.key)
                else -> sendFile(output, head, ticket.file, ticket.file.name, true, TransferKind.TO_SCREEN)
            }
            return
        }
        if (get && head.path.startsWith("/m/")) {
            val file = tickets[head.path.substring(3).substringBefore('/')]?.file
            if (file == null) sendText(output, 404, "Not found") else sendFile(output, head, file, file.name, false, TransferKind.TO_SCREEN, media = true)
            return
        }
        if (head.method == "POST" && head.path == "/pin") {
            checkPin(socket, head, input, output)
            return
        }
        if (head.method == "POST" && head.path.startsWith("/u/")) {
            val key = uploads[head.path.substring(3)]
            if (key == null) sendText(output, 403, "Forbidden") else receive(head, input, output, key)
            return
        }
        val session = head.cookie(COOKIE)
        if (get && head.path == "/wait") {
            val state = when {
                session != null && sessions.contains(session) -> "ok"
                isWaiting(session) -> "wait"
                isRefused(socket.inetAddress.hostAddress ?: "") -> "no"
                else -> "gone"
            }
            sendText(output, 200, state)
            return
        }
        if (get && head.path == "/" && head.query["k"]?.let { NetProtocol.sameText(it, loginKey) } == true) {
            val next = token()
            sessions.add(next)
            redirectHome(output, next)
            return
        }
        if (session == null || !sessions.contains(session)) {
            when {
                !get -> sendText(output, 403, "PIN")
                head.path == "/" -> sendPinPage(socket, head, output, 200, error = false, blocked = false)
                else -> redirectHome(output, null)
            }
            return
        }
        when {
            get && head.path == "/" -> sendHtml(output, 200, mainPage())
            get && head.path == "/pc" -> {
                val program = backend.program()
                if (program == null) {
                    sendText(output, 404, "Not found")
                } else {
                    val name = ShareHttp.programName(backend.programCode(), socket.localAddress.hostAddress ?: "")
                    sendFile(output, head, program, name, true, TransferKind.PROGRAM)
                }
            }
            get && head.path.startsWith("/f/") -> {
                val file = backend.files().firstOrNull { it.id == head.path.substring(3) }
                if (file == null) {
                    sendText(output, 404, "Not found")
                } else {
                    val attachment = head.query["dl"] == "1" || !ShareHttp.canShowInline(file.mime)
                    sendFile(output, head, file, file.name, attachment, TransferKind.TO_SCREEN)
                }
            }
            head.method == "POST" && head.path == "/upload" -> receive(head, input, output)
            else -> sendText(output, 404, "Not found")
        }
    }

    // ------------------------------------------------------------------ PIN
    private fun checkPin(socket: Socket, head: HttpHead, input: InputStream, output: OutputStream) {
        val length = head.contentLength
        if (length !in 0..MAX_FORM) {
            sendText(output, 400, "Bad request")
            return
        }
        val body = String(readExactly(input, length.toInt()), Charsets.UTF_8)
        val peer = socket.inetAddress.hostAddress ?: ""
        if (limiter.isBlocked(peer)) {
            sendPinPage(socket, head, output, 429, error = false, blocked = true)
            return
        }
        if (!NetProtocol.sameText(ShareHttp.parseForm(body)["pin"].orEmpty().trim(), pin)) {
            limiter.fail(peer)
            sendPinPage(socket, head, output, 200, error = true, blocked = false)
            return
        }
        synchronized(waiting) { head.cookie(COOKIE)?.let { waiting.remove(it) } }
        publishVisitors()
        val session = token()
        sessions.add(session)
        redirectHome(output, session)
    }

    private fun readExactly(input: InputStream, length: Int): ByteArray {
        val data = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val n = input.read(data, offset, length - offset)
            if (n < 0) throw EOFException()
            offset += n
        }
        return data
    }

    // ------------------------------------------------------------------ pages
    private fun mark(visible: Boolean): String = if (visible) "" else "hide"

    private fun sendPinPage(socket: Socket, head: HttpHead, output: OutputStream, status: Int, error: Boolean, blocked: Boolean) {
        val peer = socket.inetAddress.hostAddress ?: ""
        val visitor = if (head.method == "HEAD") null else visitorFor(head.cookie(COOKIE), peer, head.headers["user-agent"].orEmpty())
        val page = backend.pinPage
            .replace("{{NUMBER}}", visitor?.number?.toString() ?: "")
            .replace("{{ASK}}", mark(visitor != null))
            .replace("{{ERROR}}", mark(error))
            .replace("{{BLOCKED}}", mark(blocked))
        sendHtml(output, status, page, visitor?.id)
    }

    private fun mainPage(): String {
        val files = backend.files()
        val rows = StringBuilder()
        for (file in files) {
            val name = ShareHttp.escapeHtml(file.name)
            val size = if (file.size >= 0) Lan.formatSize(file.size) else ""
            rows.append("<li><a class=\"name\" href=\"/f/").append(file.id).append("\">").append(name)
                .append("</a><span>").append(size).append("</span><a class=\"get\" href=\"/f/").append(file.id)
                .append("?dl=1\">&#11015;</a></li>")
        }
        return backend.mainPage
            .replace("{{PROGRAM}}", mark(backend.program() != null))
            .replace("{{EMPTY}}", mark(files.isEmpty()))
            .replace("{{FILES}}", rows.toString())
    }

    private fun cookieHeader(value: String): String = "Set-Cookie: $COOKIE=$value; Path=/; HttpOnly; SameSite=Strict"

    private fun sendHtml(output: OutputStream, status: Int, html: String, cookie: String? = null) {
        val body = html.toByteArray(Charsets.UTF_8)
        val headers = ArrayList<String>()
        headers.add("Content-Type: text/html; charset=utf-8")
        headers.add("Content-Length: " + body.size)
        if (cookie != null) headers.add(cookieHeader(cookie))
        writeHead(output, status, headers)
        output.write(body)
        output.flush()
    }

    private fun sendText(output: OutputStream, status: Int, text: String) {
        val body = text.toByteArray(Charsets.UTF_8)
        writeHead(output, status, listOf("Content-Type: text/plain; charset=utf-8", "Content-Length: " + body.size))
        output.write(body)
        output.flush()
    }

    private fun redirectHome(output: OutputStream, session: String?) {
        val headers = ArrayList<String>()
        headers.add("Location: /")
        headers.add("Content-Length: 0")
        if (session != null) headers.add(cookieHeader(session))
        writeHead(output, 303, headers)
        output.flush()
    }

    private fun writeHead(output: OutputStream, status: Int, headers: List<String>) {
        val sb = StringBuilder("HTTP/1.1 ").append(status).append(' ').append(REASONS[status] ?: "Status").append("\r\n")
        for (line in headers) sb.append(line.replace("\r", "").replace("\n", "")).append("\r\n")
        sb.append("Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\n")
        sb.append("Connection: close\r\n\r\n")
        output.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
    }

    // ------------------------------------------------------------------ files
    private fun sendFile(
        output: OutputStream,
        head: HttpHead,
        file: SharedFile,
        name: String,
        attachment: Boolean,
        kind: TransferKind,
        media: Boolean = false
    ) {
        val input = try {
            file.open()
        } catch (e: IOException) {
            sendText(output, 404, "Not found")
            return
        } catch (e: SecurityException) {
            sendText(output, 404, "Not found")
            return
        }
        input.use { stream ->
            val span = ShareHttp.parseRange(head.headers["range"], file.size)
            val headers = ArrayList<String>()
            headers.add("Content-Type: " + file.mime)
            headers.add("Content-Disposition: " + ShareHttp.contentDisposition(name, attachment))
            if (file.size >= 0) {
                headers.add("Accept-Ranges: bytes")
                headers.add("Content-Length: " + (span?.length ?: file.size))
            }
            if (span != null) headers.add("Content-Range: bytes ${span.first}-${span.last}/${file.size}")
            if (media) {
                headers.add("contentFeatures.dlna.org: " + uz.pult.engine.tv.Dlna.features(file.mime))
                headers.add("transferMode.dlna.org: " + if (file.mime.startsWith("image/")) "Interactive" else "Streaming")
            }
            writeHead(output, if (span == null) 200 else 206, headers)
            if (head.method == "HEAD") {
                output.flush()
                return
            }
            if (span != null) {
                // Video players ask for many small pieces: they are not shown as separate transfers.
                ShareHttp.skipFully(stream, span.first)
                copy(stream, output, span.length) {}
            } else {
                track(kind, name, file.size) { progress -> copy(stream, output, file.size, progress) }
            }
            output.flush()
        }
    }

    private fun sendClosedFile(output: OutputStream, file: SharedFile, key: String) {
        val input = try {
            file.open()
        } catch (e: IOException) {
            sendText(output, 404, "Not found")
            return
        } catch (e: SecurityException) {
            sendText(output, 404, "Not found")
            return
        }
        input.use { stream ->
            val headers = arrayListOf("Content-Type: application/octet-stream")
            if (file.size >= 0) headers.add("Content-Length: " + SafeFile.sealedSize(file.size))
            writeHead(output, 200, headers)
            track(TransferKind.TO_SCREEN, file.name, file.size) { progress ->
                val closed = SafeFile.writer(output, key)
                copy(stream, closed, file.size, progress)
                closed.finish()
            }
        }
    }

    /** Copies [length] bytes (or everything when it is negative) and reports the running total. */
    private fun copy(input: InputStream, output: OutputStream, length: Long, progress: (Long) -> Unit) {
        val buffer = ByteArray(BUFFER)
        var done = 0L
        while (length < 0 || done < length) {
            val want = if (length < 0) buffer.size else minOf(buffer.size.toLong(), length - done).toInt()
            val n = input.read(buffer, 0, want)
            if (n < 0) {
                if (length >= 0) throw EOFException()
                break
            }
            output.write(buffer, 0, n)
            done += n
            progress(done)
        }
    }

    private fun track(kind: TransferKind, name: String, total: Long, work: ((Long) -> Unit) -> Unit) {
        val id = transferIds.incrementAndGet()
        var transfer = Transfer(id, kind, name, 0, total)
        var reported = clock()
        var ok = false
        backend.onTransfer(transfer)
        try {
            work { done ->
                transfer = transfer.copy(done = done)
                val now = clock()
                if (now - reported >= REPORT_MS) {
                    reported = now
                    backend.onTransfer(transfer)
                }
            }
            ok = true
        } finally {
            backend.onTransfer(transfer.copy(finished = true, failed = !ok))
        }
    }

    private fun receive(head: HttpHead, input: InputStream, output: OutputStream, batchKey: String = "") {
        // The custom header can not be sent by another web site without permission of this server.
        if (head.headers["x-pult"] != "1") {
            sendText(output, 403, "Forbidden")
            return
        }
        val length = head.contentLength
        if (length < 0) {
            sendText(output, 411, "Length required")
            return
        }
        val name = ShareHttp.safeFileName(head.query["name"].orEmpty())
        val number = head.query["sealed"]
        val size = if (number == null) length else head.query["size"]?.toLongOrNull() ?: -1
        // Over a closed link only closed files are taken.
        if (number == null && batchKey.isNotEmpty() || number != null && (batchKey.isEmpty() || size < 0)) {
            sendText(output, 400, "Bad request")
            return
        }
        var stored = false
        try {
            track(TransferKind.FROM_COMPUTER, name, size) { progress ->
                if (number == null) {
                    backend.receive(name, length, BodyStream(input, length, progress))
                } else {
                    val open = SafeFile.reader(BodyStream(input, length) {}, SafeFile.keyOf(batchKey, number))
                    backend.receive(name, size, BodyStream(open, size, progress))
                }
            }
            stored = true
        } catch (e: IOException) {
            // Reported to the app by track(); the browser gets an error below.
        }
        sendText(output, if (stored) 200 else 500, if (stored) "OK" else "Error")
    }

    /** Request body: ends after [length] bytes and fails when the connection breaks earlier. */
    private class BodyStream(
        private val source: InputStream,
        private val length: Long,
        private val progress: (Long) -> Unit
    ) : InputStream() {
        private var done = 0L

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (done >= length) return -1
            val n = source.read(b, off, minOf(len.toLong(), length - done).toInt())
            if (n < 0) throw EOFException()
            done += n
            progress(done)
            return n
        }
    }

    private fun closeQuietly(socket: Socket) {
        try {
            socket.close()
        } catch (e: IOException) {
            // Nothing can be done about it.
        }
    }

    private companion object {
        const val COOKIE = "pult"
        const val BUFFER = 64 * 1024
        const val MAX_CLIENTS = 24
        const val MAX_VISITORS = 4
        const val VISITOR_MS = 180_000L
        const val REFUSED_MS = 60_000L
        const val LOGIN_KEY_LENGTH = 16
        const val MAX_FORM = 1000L
        const val READ_TIMEOUT_MS = 30_000
        const val CLOSE_TIMEOUT_MS = 500
        const val MAX_LEFTOVER = 512 * 1024
        const val REPORT_MS = 250L
        val REASONS = mapOf(
            200 to "OK", 206 to "Partial Content", 303 to "See Other", 400 to "Bad Request", 403 to "Forbidden",
            404 to "Not Found", 411 to "Length Required", 429 to "Too Many Requests", 500 to "Error"
        )
    }
}
