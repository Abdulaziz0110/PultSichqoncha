package uz.pult.sichqoncha.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import uz.pult.engine.toHex
import uz.pult.sichqoncha.BuildConfig
import uz.pult.sichqoncha.PultApp

/** Description of the newest release (version.json next to the APK). */
data class Release(val code: Int, val name: String, val sha256: String, val size: Long, val notes: List<String>) {
    companion object {
        /** Null when the file is not a proper description. */
        fun parse(text: String): Release? = try {
            val json = JSONObject(text)
            val notes = json.optJSONArray("notes")
            Release(
                json.getInt("versionCode"), json.getString("versionName"), json.getString("sha256").lowercase(), json.optLong("size"),
                List(notes?.length() ?: 0) { notes?.optString(it).orEmpty() }
            ).takeIf { it.code > 0 && it.sha256.length == 64 }
        } catch (e: JSONException) {
            null
        }
    }
}

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val release: Release, val progress: Float) : UpdateState
    data class Ready(val release: Release, val file: File) : UpdateState
    data class Installing(val release: Release) : UpdateState
    data class Failed(val reason: Reason) : UpdateState

    enum class Reason { NETWORK, DAMAGED, INSTALL }
}

/**
 * Updates the app from GitHub Releases. The check is made when the app is opened, at most once in six hours. A
 * downloaded version is installed when the app goes to the background and nothing is connected, or when the user asks.
 */
class Updater(
    private val context: Context,
    private val scope: CoroutineScope,
    private val base: String = "https://github.com/${BuildConfig.REPO}/releases/latest/download/",
    private val current: Int = BuildConfig.VERSION_CODE,
    /** True while the installation would interrupt the user. */
    private val inUse: () -> Boolean = { false }
) {
    private val prefs = context.getSharedPreferences("update", Context.MODE_PRIVATE)
    private val folder = File(context.cacheDir, "update")
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** The app is not on the screen. */
    @Volatile
    private var hidden = true

    private val busy get() = _state.value.let { it is UpdateState.Checking || it is UpdateState.Downloading || it is UpdateState.Installing }

    fun opened(now: Long = System.currentTimeMillis()) {
        hidden = false
        if (busy || _state.value is UpdateState.Ready) return
        val last = prefs.getLong(LAST, 0)
        if (now - last in 0 until PERIOD_MS && _state.value !is UpdateState.Available && prefs.getInt(PENDING, 0) <= current) return
        check(manual = false)
    }

    fun check(manual: Boolean) {
        if (busy) return
        _state.value = UpdateState.Checking
        scope.launch {
            val release = try {
                withContext(Dispatchers.IO) { fetch() }
            } catch (e: IOException) {
                _state.value = if (manual) UpdateState.Failed(UpdateState.Reason.NETWORK) else UpdateState.Idle
                return@launch
            }
            prefs.edit().putLong(LAST, System.currentTimeMillis()).apply()
            if (release == null || release.code <= current) {
                _state.value = if (manual) UpdateState.UpToDate else UpdateState.Idle
                withContext(Dispatchers.IO) { folder.deleteRecursively() }
                return@launch
            }
            _state.value = UpdateState.Available(release)
            // Mobile data belongs to the user: there the file is loaded only on request.
            if (!manual && !metered()) load(release)
        }
    }

    /** The user pressed "update". */
    fun update() {
        when (val now = _state.value) {
            is UpdateState.Available -> scope.launch { if (load(now.release)) install() }
            is UpdateState.Ready -> scope.launch { install() }
            else -> Unit
        }
    }

    /** The app went to the background: a good moment for a silent installation. */
    fun closed() {
        hidden = true
        val ready = _state.value as? UpdateState.Ready ?: return
        if (inUse() || Build.VERSION.SDK_INT < 31 || !canInstall() || prefs.getInt(ASKED, 0) == ready.release.code) return
        scope.launch { install() }
    }

    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun permissionSettings(): Intent = Intent(ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))

    private fun metered(): Boolean = context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true

    private fun open(name: String): HttpURLConnection {
        val link = URL(base + name).openConnection() as HttpURLConnection
        link.connectTimeout = 10_000
        link.readTimeout = 20_000
        link.useCaches = false
        link.setRequestProperty("User-Agent", "PultSichqoncha")
        return link
    }

    /** Null when nothing has been released yet. */
    private fun fetch(): Release? {
        val link = open("version.json")
        try {
            val code = link.responseCode
            if (code == 404) return null
            if (code != 200) throw IOException("HTTP $code")
            return Release.parse(link.inputStream.bufferedReader().use { it.readText() })
        } finally {
            link.disconnect()
        }
    }

    private fun fileOf(release: Release) = File(folder, "PultSichqoncha-${release.code}.apk")

    private suspend fun load(release: Release): Boolean {
        _state.value = UpdateState.Downloading(release, 0f)
        val file = fileOf(release)
        val end = withContext(Dispatchers.IO) {
            try {
                folder.mkdirs()
                folder.listFiles()?.forEach { if (it != file) it.delete() }
                if (!(file.isFile && hash(file) == release.sha256)) download(release, file)
                if (hash(file) == release.sha256) UpdateState.Ready(release, file) else {
                    file.delete()
                    UpdateState.Failed(UpdateState.Reason.DAMAGED)
                }
            } catch (e: IOException) {
                file.delete()
                UpdateState.Failed(UpdateState.Reason.NETWORK)
            }
        }
        if (end is UpdateState.Ready) prefs.edit().putInt(PENDING, release.code).apply()
        _state.value = end
        return end is UpdateState.Ready
    }

    private fun download(release: Release, file: File) {
        val link = open("PultSichqoncha.apk")
        try {
            if (link.responseCode != 200) throw IOException("HTTP ${link.responseCode}")
            val total = link.contentLengthLong.takeIf { it > 0 } ?: release.size
            var done = 0L
            var shown = 0f
            link.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        val progress = if (total > 0) (done.toFloat() / total).coerceAtMost(1f) else 0f
                        if (progress - shown > 0.01f) {
                            shown = progress
                            _state.value = UpdateState.Downloading(release, progress)
                        }
                    }
                }
            }
        } finally {
            link.disconnect()
        }
    }

    private suspend fun install() {
        val ready = _state.value as? UpdateState.Ready ?: return
        _state.value = UpdateState.Installing(ready.release)
        try {
            withContext(Dispatchers.IO) { commit(ready.file) }
        } catch (e: IOException) {
            _state.value = UpdateState.Failed(UpdateState.Reason.INSTALL)
        } catch (e: SecurityException) {
            _state.value = UpdateState.Failed(UpdateState.Reason.INSTALL)
        }
    }

    private fun commit(file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(file.length())
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, file.length()).use { output ->
                file.inputStream().use { it.copyTo(output) }
                session.fsync(output)
            }
            val intent = Intent(context, InstallReceiver::class.java).setPackage(context.packageName)
            // The system writes the result into the intent, so it must be mutable.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
        }
    }

    /** Answer of the system about the installation. */
    fun answered(status: Int, confirm: Intent?) {
        val now = _state.value
        val release = (now as? UpdateState.Installing)?.release ?: (now as? UpdateState.Ready)?.release ?: return
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // The system wants to ask: next time only on request, not in the background.
                prefs.edit().putInt(ASKED, release.code).apply()
                _state.value = UpdateState.Ready(release, fileOf(release))
                if (confirm != null && !hidden) context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> _state.value = UpdateState.Idle
            PackageInstaller.STATUS_FAILURE_ABORTED -> _state.value = UpdateState.Ready(release, fileOf(release))
            else -> _state.value = UpdateState.Failed(UpdateState.Reason.INSTALL)
        }
    }

    companion object {
        const val PERIOD_MS = 6 * 60 * 60 * 1000L
        private const val LAST = "last"
        private const val ASKED = "asked"

        /** Version that was downloaded but not installed yet. */
        private const val PENDING = "pending"

        fun hash(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().toHex()
        }
    }
}

/** Receives the result of an installation from the system. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? PultApp ?: return
        val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        app.container.updater.answered(intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE), confirm)
    }
}

/** What is new: shown once after an update that brought something; small corrections have only another last number. */
class News(context: Context, versionName: String = BuildConfig.VERSION_NAME) {
    private val version = versionName.substringBeforeLast('.')
    private val prefs = context.getSharedPreferences("update", Context.MODE_PRIVATE)
    private val firstStart = !prefs.contains(SEEN) && !context.getSharedPreferences("pult_settings", Context.MODE_PRIVATE).contains("phone_code")

    private val _due = MutableStateFlow(!firstStart && prefs.getString(SEEN, null) != version)
    val due: StateFlow<Boolean> = _due.asStateFlow()

    init {
        if (firstStart) seen()
    }

    fun seen() {
        prefs.edit().putString(SEEN, version).apply()
        _due.value = false
    }

    private companion object {
        const val SEEN = "news"
    }
}
