package uz.pult.sichqoncha

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.rules.ActivityScenarioRule
import java.io.File
import java.time.Duration
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.robolectric.Shadows.shadowOf
import uz.pult.engine.tv.AndroidTv
import uz.pult.engine.tv.FakePlayer
import uz.pult.engine.tv.FoundTv
import uz.pult.engine.tv.LgTv
import uz.pult.engine.tv.Renderer
import uz.pult.engine.tv.SamsungTv
import uz.pult.engine.tv.TvKind
import uz.pult.sichqoncha.hid.HidStatus
import uz.pult.sichqoncha.hid.HidUiState
import uz.pult.sichqoncha.ui.MainActivity

typealias Rule = AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>

/** A program of its own whose lines are read. */
open class Helper(command: List<String>) {
    private val log = LinkedBlockingQueue<String>()
    private val process = ProcessBuilder(command).directory(File("build").apply { mkdirs() }).redirectErrorStream(true).start()
    val seen = ArrayList<String>()

    init {
        Thread { process.inputStream.bufferedReader().forEachLine { log.add(it) } }.apply { isDaemon = true }.start()
        Runtime.getRuntime().addShutdownHook(Thread { process.destroyForcibly() })
    }

    /** Waits for a line that contains [text]; null when it does not come. */
    fun line(text: String, seconds: Long = 15): String? {
        val end = System.nanoTime() + seconds * 1_000_000_000
        while (System.nanoTime() < end) {
            val line = log.poll(100, TimeUnit.MILLISECONDS) ?: continue
            seen.add(line)
            if (text in line) return line
        }
        return null
    }

    fun saw(text: String, seconds: Long = 15): Boolean = line(text, seconds) != null

    /** Takes what was printed meanwhile, without waiting. */
    fun take(): List<String> {
        while (true) seen.add(log.poll() ?: return seen)
    }

    /** Forgets what was printed so far. */
    fun forget() {
        while (log.poll(60, TimeUnit.MILLISECONDS) != null) Unit
        seen.clear()
    }

    fun say(text: String) = process.outputStream.let {
        it.write((text + "\n").toByteArray())
        it.flush()
    }

    fun stop() {
        process.destroyForcibly().waitFor(5, TimeUnit.SECONDS)
    }
}

/** TVs that exist only on this machine; they use the TLS of desktop Java, the app the one of Android (Conscrypt). */
object Room {
    val player = FakePlayer()
    val all: List<FoundTv> = listOf(
        FoundTv(TvKind.ANDROID, "Zaldagi TV", "127.0.0.1", AndroidTv.REMOTE_PORT, "android:zal"),
        FoundTv(TvKind.SAMSUNG, "Samsung Q60 yotoqxona", "127.0.0.1", SamsungTv.SECURE_PORT, "samsung:aa:bb:cc:dd:ee:ff"),
        FoundTv(TvKind.LG, "LG oshxona", "127.0.0.1", LgTv.SECURE_PORT, "lg:oshxona")
    )

    @Volatile
    var found: List<FoundTv> = all

    @Volatile
    var addresses: List<String> = listOf("192.168.1.24")

    @Volatile
    var screens: List<Renderer> = listOf(player.screen)

    /** Starts the TVs anew. */
    fun open(): Helper {
        val java = File(System.getProperty("java.home").orEmpty(), "bin/java").path
        val tvs = Helper(listOf(java, "-cp", System.getProperty("java.class.path").orEmpty(), "uz.pult.engine.tv.FakeTvMainKt"))
        check(tvs.saw("READY", 30)) { tvs.seen.joinToString("\n") }
        return tvs
    }
}

class TestApp : PultApp() {
    override fun onCreate() {
        // FileProvider remembers the folders of the first app that ran in this process.
        val cache = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null) as MutableMap<*, *>
        cache.clear()
        super.onCreate()
    }

    override fun create(): AppContainer = AppContainer(this, { Room.found }, { Room.screens }, addresses = { Room.addresses })
}

/** The real program for Windows, which only writes down what it would press. */
class Computer(secret: String, name: String = "KOMPYUTER", frame: File? = null, port: Int = 47822) : Helper(
    listOfNotNull(
        "python3", "-u", File("../pc/pult_server.py").absolutePath, "--dry-run", "--no-window", "--no-bluetooth", "--phone", "127.0.0.1", "--code", secret,
        "--name", name, "--port", port.toString(), frame?.let { "--frame" }, frame?.absolutePath
    )
) {
    companion object {
        val available: Boolean by lazy { runCatching { ProcessBuilder("python3", "--version").start().waitFor() == 0 }.getOrDefault(false) }
    }
}

/** Small helpers that act like a finger. */
class Phone(val rule: Rule) {
    val app: AppContainer get() = (rule.activity.application as PultApp).container
    private var keyboard = 0

    private fun one(m: SemanticsMatcher): SemanticsNodeInteraction = rule.onAllNodes(m).onFirst()
    private fun count(m: SemanticsMatcher) = rule.onAllNodes(m).fetchSemanticsNodes().size
    private fun named(s: String) = (hasText(s) or hasContentDescription(s))

    /** Status bar, gesture bar and keyboard as on a real phone. */
    fun bars() {
        val d = rule.activity.resources.displayMetrics.density
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, (28 * d).toInt(), 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, (20 * d).toInt()))
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, (keyboard * d).toInt()))
            .setVisible(WindowInsetsCompat.Type.ime(), keyboard > 0)
            .build()
        rule.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(rule.activity.window.decorView, insets) }
        rule.waitForIdle()
    }

    fun keyboard(heightDp: Int) {
        keyboard = heightDp
        bars()
    }

    /** Presses the key or row with this text or name, scrolling to it when needed. */
    fun tap(s: String) {
        val m = named(s) and hasClickAction()
        until(what = s) { count(m) > 0 }
        val inList = m and SemanticsMatcher("inside a list") { n -> generateSequence(n.parent) { it.parent }.any { hasScrollAction().matches(it) } }
        if (count(inList) > 0) one(inList).performScrollTo()
        one(m).performClick()
        rule.waitForIdle()
    }

    fun hold(s: String) {
        val m = named(s) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)
        until(what = s) { count(m) > 0 }
        rule.runOnUiThread { one(m).fetchSemanticsNode().config[SemanticsActions.OnLongClick].action?.invoke() }
        rule.waitForIdle()
    }

    fun write(text: String, at: Int = 0) {
        rule.onAllNodes(hasSetTextAction())[at].performTextInput(text)
        rule.waitForIdle()
    }

    fun can(s: String) = count(named(s) and hasClickAction()) > 0
    fun shows(s: String) = count(hasText(s, substring = true) or hasContentDescription(s, substring = true)) > 0

    /** Everything that can be pressed now, by its text or name. */
    fun keys(): List<String> = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().map { nameOf(it) }

    private fun nameOf(n: SemanticsNode): String =
        n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ") ?: "?"

    fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    /** Waits for [f]; delayed work of the application gets its time too. */
    fun until(ms: Long = 30_000, what: String = "", f: () -> Boolean) = try {
        rule.waitUntil(ms) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(30))
            f()
        }
    } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
        save("timeout")
        throw AssertionError("kutilgan narsa bo'lmadi: $what; bosiladiganlar: ${keys()}", e)
    }

    fun pass(ms: Long) {
        rule.mainClock.advanceTimeBy(ms)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        rule.waitForIdle()
    }

    /** Pretends to be connected over Bluetooth: there is no Bluetooth on this machine. */
    fun bluetooth(name: String) {
        val field = app.hid.javaClass.getDeclaredField("_state").apply { isAccessible = true }

        @Suppress("UNCHECKED_CAST")
        (field.get(app.hid) as kotlinx.coroutines.flow.MutableStateFlow<HidUiState>).value = HidUiState(HidStatus.CONNECTED, name, "AA:BB:CC:00:11:22")
        pass(300)
    }

    fun see(text: String) = until(what = text) { shows(text) }

    fun shot(): Bitmap {
        val v: View = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(b)) }
        if (keyboard > 0) {
            val d = rule.activity.resources.displayMetrics.density
            val grey = Paint().apply { color = 0xFF9AA3AB.toInt() }
            Canvas(b).drawRect(0f, b.height - keyboard * d, b.width.toFloat(), b.height.toFloat(), grey)
        }
        return b
    }

    fun save(name: String) {
        val file = File("build/screens/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { shot().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun hideKeyboard() {
        val manager = rule.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        rule.runOnUiThread { manager.hideSoftInputFromWindow(rule.activity.window.decorView.windowToken, 0) }
    }
}
