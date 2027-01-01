package uz.pult.sichqoncha.share

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uz.pult.engine.FileTypes
import uz.pult.engine.Lan
import uz.pult.engine.PcProtocol
import uz.pult.engine.SafeFile
import uz.pult.engine.ShareHttp
import uz.pult.engine.ShareBackend
import uz.pult.engine.ShareServer
import uz.pult.engine.SharedFile
import uz.pult.engine.Transfer
import uz.pult.engine.TransferKind
import uz.pult.engine.Visitor
import uz.pult.engine.toHex
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.data.SettingsStore
import uz.pult.sichqoncha.link.PcInbox
import uz.pult.sichqoncha.net.NetLink

enum class ShareError { NONE, CANNOT_START, CANNOT_READ_FILE }

/** A file that came from a computer. */
data class ReceivedFile(val name: String, val uri: Uri, val mime: String)

data class ShareUiState(
    val running: Boolean = false,
    val port: Int = 0,
    val pin: String = "",
    /** Phone addresses a computer or screen can open, the most likely one first. */
    val addresses: List<String> = emptyList(),
    val files: List<SharedFile> = emptyList(),
    /** Newest first. */
    val transfers: List<Transfer> = emptyList(),
    /** False when this build was made without PultServer.exe. */
    val hasProgram: Boolean = false,
    val error: ShareError = ShareError.NONE,
    /** Browsers that ask to be let in. */
    val visitors: List<Visitor> = emptyList(),
    /** Part of the QR code that opens the page without questions. */
    val loginKey: String = "",
    /** Newest first. */
    val received: List<ReceivedFile> = emptyList()
)

/** Addresses of this phone in the network around it, the most likely one first. */
fun lanAddresses(): List<String> {
    val found = ArrayList<Pair<Int, String>>()
    try {
        for (network in NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()) {
            val rank = Lan.interfaceRank(network.name)
            if (rank < 0 || !network.isUp || network.isLoopback) continue
            for (address in network.inetAddresses.toList()) {
                val text = address.hostAddress
                if (address is Inet4Address && address.isSiteLocalAddress && text != null) found.add(Pair(rank, text))
            }
        }
    } catch (e: SocketException) {
        Log.w("ShareManager", "Cannot list network interfaces", e)
    }
    return found.sortedBy { it.first }.map { it.second }.distinct()
}

/** Runs the HTTP server of the phone: hands out the PC program and chosen files, stores files sent from a browser. */
class ShareManager(
    context: Context,
    private val settings: SettingsStore,
    private val net: NetLink,
    inbox: PcInbox,
    private val addresses: () -> List<String> = ::lanAddresses
) {
    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val program: SharedFile? = findProgram()

    /** SHA-256 of the PC program inside the app, calculated when it is needed for the first time. */
    private val programHash: String? by lazy {
        program?.let { file ->
            val digest = MessageDigest.getInstance("SHA-256")
            file.open().use { input ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            digest.digest().toHex()
        }
    }
    private val _state = MutableStateFlow(ShareUiState(hasProgram = program != null))
    val state: StateFlow<ShareUiState> = _state.asStateFlow()

    private var server: ShareServer? = null

    private val backend = object : ShareBackend {
        override val pinPage: String by lazy { readPage("web/pin.html") }
        override val mainPage: String by lazy { readPage("web/main.html") }

        override fun files(): List<SharedFile> = _state.value.files

        override fun program(): SharedFile? = this@ShareManager.program

        override fun programCode(): String = settings.phoneSecret()

        override fun receive(name: String, length: Long, input: InputStream) = store(name, input)

        override fun onTransfer(transfer: Transfer) {
            _state.update { state ->
                val known = state.transfers.any { it.id == transfer.id }
                val next = if (known) {
                    state.transfers.map { if (it.id == transfer.id) transfer else it }
                } else {
                    (listOf(transfer) + state.transfers).take(MAX_TRANSFERS)
                }
                state.copy(transfers = next)
            }
            if (transfer.kind == TransferKind.FROM_COMPUTER && transfer.finished && !transfer.failed) {
                scope.launch(Dispatchers.Main) {
                    Toast.makeText(appContext, appContext.getString(R.string.file_arrived, transfer.name), Toast.LENGTH_LONG).show()
                }
            }
        }

        override fun onVisitors(visitors: List<Visitor>) {
            _state.update { it.copy(visitors = visitors) }
        }
    }

    init {
        inbox.onUploadRequest = { number, closed, reply ->
            scope.launch {
                val key = if (closed) SafeFile.newKey() else null
                if (ensureStarted()) uploadPath(key)?.let { reply(PcProtocol.uploadTicket(number, _state.value.port, it, key)) }
            }
        }
    }

    @Synchronized
    private fun uploadPath(key: String?): String? = server?.uploadTicket(key)

    fun answerVisitor(id: String, allow: Boolean) {
        scope.launch { answer(id, allow) }
    }

    @Synchronized
    private fun answer(id: String, allow: Boolean) {
        server?.answerVisitor(id, allow)
    }

    // ------------------------------------------------------------------ the PC program as a file
    /** Name of the program file: it carries the code and address, so the computer connects without questions. */
    fun programFileName(): String {
        val address = _state.value.addresses.firstOrNull() ?: addresses().firstOrNull() ?: NO_ADDRESS
        return ShareHttp.programName(settings.phoneSecret(), address)
    }

    /** Copy of the program that other apps (Telegram, mail) can read; null when it can not be made. */
    suspend fun programForSharing(): Uri? = withContext(Dispatchers.IO) {
        val source = program ?: return@withContext null
        try {
            val folder = File(appContext.cacheDir, PROGRAM_FOLDER)
            if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Cannot create folder")
            folder.listFiles()?.forEach { old -> if (!old.delete()) Log.w(TAG, "Cannot delete " + old.name) }
            val target = File(folder, programFileName())
            source.open().use { input -> FileOutputStream(target).use { input.copyTo(it, BUFFER) } }
            FileProvider.getUriForFile(appContext, appContext.packageName + ".files", target)
        } catch (e: IOException) {
            Log.w(TAG, "Cannot prepare the program", e)
            null
        }
    }

    /** Writes the program to a place the user picked, for example a USB stick. */
    suspend fun saveProgram(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val source = program ?: return@withContext false
        try {
            val output = appContext.contentResolver.openOutputStream(uri) ?: return@withContext false
            output.use { out -> source.open().use { it.copyTo(out, BUFFER) } }
            true
        } catch (e: IOException) {
            Log.w(TAG, "Cannot save the program", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot save the program", e)
            false
        }
    }

    // ------------------------------------------------------------------ server
    fun start() {
        scope.launch { ensureStarted() }
    }

    @Synchronized
    private fun ensureStarted(): Boolean {
        if (server != null) return true
        val random = SecureRandom()
        val pin = buildString { repeat(PIN_LENGTH) { append(random.nextInt(10)) } }
        val next = ShareServer(backend, pin)
        return try {
            val port = next.start(PORTS)
            server = next
            _state.update {
                it.copy(running = true, port = port, pin = pin, addresses = addresses(), error = ShareError.NONE, loginKey = next.loginKey)
            }
            true
        } catch (e: IOException) {
            Log.w(TAG, "Cannot start the share server", e)
            next.stop()
            _state.update { it.copy(running = false, error = ShareError.CANNOT_START) }
            false
        }
    }

    fun stop() {
        scope.launch { stopServer() }
    }

    @Synchronized
    private fun stopServer() {
        server?.stop()
        server = null
        _state.update { it.copy(running = false, pin = "", loginKey = "", addresses = emptyList(), visitors = emptyList()) }
    }

    /** The phone may join another network while the screen is open. */
    fun refreshAddresses() {
        if (!_state.value.running) return
        scope.launch {
            val found = addresses()
            _state.update { if (it.running && it.addresses != found) it.copy(addresses = found) else it }
        }
    }

    private fun readPage(path: String): String =
        appContext.assets.open(path).use { String(it.readBytes(), Charsets.UTF_8) }

    private fun findProgram(): SharedFile? = try {
        val size = appContext.assets.openFd(PROGRAM_ASSET).use { it.length }
        SharedFile("pc", "PultServer.exe", size, "application/octet-stream") { appContext.assets.open(PROGRAM_ASSET) }
    } catch (e: IOException) {
        Log.i(TAG, "This build has no PC program")
        null
    }

    // ------------------------------------------------------------------ files for the computer or screen
    fun addFiles(uris: List<Uri>) {
        scope.launch {
            var failed = false
            for (uri in uris) {
                val file = describe(uri)
                if (file == null) failed = true else _state.update { it.copy(files = it.files + file) }
            }
            _state.update { it.copy(error = if (failed) ShareError.CANNOT_READ_FILE else ShareError.NONE) }
        }
    }

    fun removeFile(id: String) {
        _state.update { state -> state.copy(files = state.files.filter { it.id != id }) }
    }

    /** Makes the connected PC program download the file, and open it when [open]. */
    fun sendToPc(id: String, open: Boolean) {
        scope.launch {
            val file = _state.value.files.firstOrNull { it.id == id } ?: return@launch
            if (ensureStarted()) offer(file, open)
        }
    }

    @Synchronized
    private fun offer(file: SharedFile, open: Boolean) {
        val current = server ?: return
        val key = if (net.state.value.sealed) SafeFile.newKey() else null
        net.sendFetch(_state.value.port, current.ticket(file, key), open, file.name, key)
    }

    /** Lets the connected PC program replace itself with the one inside this app. */
    fun updateProgram() {
        scope.launch {
            val file = program ?: return@launch
            val hash = try {
                programHash ?: return@launch
            } catch (e: IOException) {
                Log.w(TAG, "Cannot read the program", e)
                return@launch
            }
            if (ensureStarted()) offerProgram(file, hash)
        }
    }

    @Synchronized
    private fun offerProgram(file: SharedFile, hash: String) {
        val current = server ?: return
        val key = SafeFile.newKey()
        net.sendLine(PcProtocol.update(_state.value.port, current.ticket(file, key), hash, key))
    }

    /** Address under which the screen at [host] can load [file]; null when the phone is in no network. */
    suspend fun mediaAddress(file: SharedFile, host: String): String? = withContext(Dispatchers.IO) {
        if (!ensureStarted()) return@withContext null
        // The phone may be in several networks (Wi-Fi and hotspot): the one that leads to the screen counts.
        val own = try {
            DatagramSocket().use { socket ->
                socket.connect(InetAddress.getByName(host), 9)
                socket.localAddress.hostAddress
            }
        } catch (e: IOException) {
            null
        } ?: return@withContext null
        mediaPath(file)?.let { "http://$own:${_state.value.port}$it" }
    }

    @Synchronized
    private fun mediaPath(file: SharedFile): String? = server?.mediaPath(file)

    private fun describe(uri: Uri): SharedFile? {
        val resolver = appContext.contentResolver
        return try {
            var name: String? = null
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) name = cursor.getString(0)
            }
            // The length of the opened file is exact; sizes reported by some file providers are not.
            val size = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: return null
            val shown = name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: "fayl"
            val mime = resolver.getType(uri)?.takeIf { it != FileTypes.UNKNOWN && '/' in it && '*' !in it } ?: mimeOf(shown)
            SharedFile(UUID.randomUUID().toString(), shown, size, mime) {
                resolver.openInputStream(uri) ?: throw IOException("Cannot open $uri")
            }
        } catch (e: IOException) {
            Log.w(TAG, "Cannot read $uri", e)
            null
        } catch (e: RuntimeException) {
            // File providers of other apps throw all kinds of runtime exceptions (most often SecurityException).
            Log.w(TAG, "Cannot read $uri", e)
            null
        }
    }

    // ------------------------------------------------------------------ files from the computer
    private fun store(name: String, input: InputStream) {
        try {
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) storeInDownloads(name, input) else storeInAppFolder(name, input)
            _state.update { it.copy(received = (listOf(ReceivedFile(name, uri, mimeOf(name))) + it.received).take(MAX_RECEIVED)) }
        } catch (e: RuntimeException) {
            throw IOException("Cannot store $name", e)
        }
    }

    private fun mimeOf(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase(Locale.ROOT)) ?: FileTypes.of(name)

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun storeInDownloads(name: String, input: InputStream): Uri {
        val resolver = appContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(name))
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Pult")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Cannot create $name")
        var stored = false
        try {
            val output = resolver.openOutputStream(uri) ?: throw IOException("Cannot write $name")
            output.use { input.copyTo(it, BUFFER) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            stored = true
        } finally {
            if (!stored) resolver.delete(uri, null, null)
        }
        return uri
    }

    private fun storeInAppFolder(name: String, input: InputStream): Uri {
        val folder = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: throw IOException("No storage")
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Cannot create folder")
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        var target = File(folder, name)
        var number = 1
        while (!target.createNewFile()) {
            target = File(folder, "$base ($number)$ext")
            number++
        }
        var stored = false
        try {
            FileOutputStream(target).use { input.copyTo(it, BUFFER) }
            stored = true
        } finally {
            if (!stored && !target.delete()) Log.w(TAG, "Cannot delete partial file")
        }
        return FileProvider.getUriForFile(appContext, appContext.packageName + ".files", target)
    }

    private companion object {
        const val TAG = "ShareManager"
        const val PROGRAM_ASSET = "pc/PultServer.exe"
        const val PROGRAM_FOLDER = "pc"
        const val NO_ADDRESS = "0.0.0.0"
        const val PIN_LENGTH = 4
        const val MAX_RECEIVED = 20
        const val MAX_TRANSFERS = 8
        const val BUFFER = 64 * 1024
        val PORTS = listOf(8080, 8888, 8090, 0)
    }
}
