package uz.pult.sichqoncha

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import uz.pult.sichqoncha.update.Release
import uz.pult.sichqoncha.update.UpdateState
import uz.pult.sichqoncha.update.Updater
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.security.MessageDigest
import kotlin.concurrent.thread

/** Answers GET requests; null means 404. */
private class TinyServer(private val answer: (String) -> ByteArray?) {
    private val socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
    val port: Int = socket.localPort

    init {
        thread(isDaemon = true) {
            try {
                while (true) socket.accept().use { s ->
                    val r = s.getInputStream().bufferedReader()
                    val path = (r.readLine() ?: "").split(' ').getOrElse(1) { "" }
                    while (!r.readLine().isNullOrEmpty()) Unit
                    val b = answer(path)
                    val o = s.getOutputStream()
                    o.write("HTTP/1.1 ${if (b == null) "404 Not Found" else "200 OK"}\r\nContent-Length: ${b?.size ?: 0}\r\nConnection: close\r\n\r\n".toByteArray())
                    if (b != null) o.write(b)
                    o.flush()
                }
            } catch (e: SocketException) {
                // closed
            }
        }
    }

    fun close() = socket.close()
}

/** The updater against a small web server. */
@RunWith(AndroidJUnit4::class)
class UpdateTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val apk = ByteArray(300_000) { (it * 31).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    private lateinit var server: TinyServer
    private var version: String? = null
    private var asked = 0
    private var busy = false

    @Before
    fun start() {
        server = TinyServer { path ->
            when (path) {
                "/version.json" -> {
                    asked++
                    version?.toByteArray()
                }
                "/PultSichqoncha.apk" -> apk
                else -> null
            }
        }
    }

    @After
    fun stop() = server.close()

    private fun updater(current: Int) = Updater(context, CoroutineScope(Dispatchers.Main), "http://127.0.0.1:${server.port}/", current) { busy }

    private fun wait(u: Updater, f: (UpdateState) -> Boolean): UpdateState {
        val end = System.currentTimeMillis() + 40000
        while (!f(u.state.value)) {
            if (System.currentTimeMillis() > end) throw AssertionError("state ${u.state.value}")
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        return u.state.value
    }

    private fun describe(code: Int, hash: String = sha) {
        version = """{"versionCode":$code,"versionName":"4.0.109","sha256":"$hash","size":${apk.size},"notes":["Bir","Ikki"]}"""
    }

    @Test
    fun nothingNew() {
        val u = updater(105)
        u.check(true)
        assertEquals(UpdateState.UpToDate, wait(u) { it != UpdateState.Checking })
        describe(105)
        u.check(true)
        assertEquals(UpdateState.UpToDate, wait(u) { it != UpdateState.Checking })
    }

    @Test
    fun downloadsChecksAndInstalls() {
        describe(109)
        val u = updater(105)
        u.check(true)
        val a = wait(u) { it is UpdateState.Available } as UpdateState.Available
        assertEquals(listOf("Bir", "Ikki"), a.release.notes)
        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        var created = 0
        val watch = object : android.content.pm.PackageInstaller.SessionCallback() {
            override fun onCreated(sessionId: Int) {
                created++
            }
            override fun onBadgingChanged(sessionId: Int) = Unit
            override fun onActiveChanged(sessionId: Int, active: Boolean) = Unit
            override fun onProgressChanged(sessionId: Int, progress: Float) = Unit
            override fun onFinished(sessionId: Int, success: Boolean) = Unit
        }
        context.packageManager.packageInstaller.registerSessionCallback(watch, android.os.Handler(Looper.getMainLooper()))
        u.update()
        wait(u) { created > 0 }
        assertTrue(u.state.value is UpdateState.Installing)
        // the system refuses: the file stays ready
        u.answered(android.content.pm.PackageInstaller.STATUS_FAILURE_ABORTED, null)
        assertTrue(u.state.value is UpdateState.Ready)
        assertEquals(sha, Updater.hash((u.state.value as UpdateState.Ready).file))
    }

    @Test
    fun damagedFileIsNotInstalled() {
        describe(109, "0".repeat(64))
        val u = updater(105)
        u.check(true)
        wait(u) { it is UpdateState.Available }
        u.update()
        assertEquals(UpdateState.Failed(UpdateState.Reason.DAMAGED), wait(u) { it is UpdateState.Failed })
    }

    @Test
    fun checksOnceInSixHours() {
        val u = updater(105)
        u.opened()
        wait(u) { it == UpdateState.Idle && asked == 1 }
        u.opened()
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(100)
        assertEquals(1, asked)
        u.opened(System.currentTimeMillis() + Updater.PERIOD_MS + 1)
        wait(u) { asked == 2 }
    }

    @Test
    fun noInternetIsQuiet() {
        server.close()
        val u = updater(105)
        u.check(false)
        assertEquals(UpdateState.Idle, wait(u) { it != UpdateState.Checking })
        u.check(true)
        assertEquals(UpdateState.Failed(UpdateState.Reason.NETWORK), wait(u) { it != UpdateState.Checking })
    }

    /** The installation would cut a connection, so it has to wait. */
    @Test
    fun connectionIsNotInterrupted() {
        describe(109)
        val u = updater(105)
        busy = true
        u.opened()
        u.check(true)
        wait(u) { it is UpdateState.Available }
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        u.update()
        wait(u) { it is UpdateState.Ready || it is UpdateState.Installing || it is UpdateState.Failed }
        u.answered(android.content.pm.PackageInstaller.STATUS_FAILURE_ABORTED, null)
        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        u.closed()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(u.state.value is UpdateState.Ready)
        busy = false
        u.closed()
        wait(u) { it is UpdateState.Installing }
    }

    /** News are shown once, and not after the very first installation. */
    @Test
    fun newsOnce() {
        context.getSharedPreferences("update", 0).edit().clear().commit()
        context.getSharedPreferences("pult_settings", 0).edit().clear().commit()
        assertFalse(uz.pult.sichqoncha.update.News(context, "4.0.7").due.value)
        assertFalse(uz.pult.sichqoncha.update.News(context, "4.0.9").due.value)
        val next = uz.pult.sichqoncha.update.News(context, "4.1.12")
        assertTrue(next.due.value)
        next.seen()
        assertFalse(uz.pult.sichqoncha.update.News(context, "4.1.12").due.value)
        // Version 3 knew nothing about news, but it left its settings.
        context.getSharedPreferences("update", 0).edit().clear().commit()
        context.getSharedPreferences("pult_settings", 0).edit().putString("phone_code", "123456").commit()
        assertTrue(uz.pult.sichqoncha.update.News(context, "4.0.7").due.value)
    }

    @Test
    fun badDescriptions() {
        for (s in listOf("", "[]", "{}", """{"versionCode":5}""", """{"versionCode":0,"versionName":"a","sha256":"$sha"}""", """{"versionCode":7,"versionName":"a","sha256":"12"}""")) assertNull(s, Release.parse(s))
        assertNotNull(Release.parse("""{"versionCode":7,"versionName":"a","sha256":"$sha"}"""))
    }
}
