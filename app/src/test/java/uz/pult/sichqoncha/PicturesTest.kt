package uz.pult.sichqoncha

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import uz.pult.sichqoncha.ui.MainActivity

/** Walks through every page and takes a picture of it, to look at them all. */
@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, qualifiers = "w360dp-h740dp-xhdpi")
abstract class Pictures(private val folder: String, private val fontScale: Float = 1f) {
    @get:org.junit.Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    @get:org.junit.Rule(order = 0)
    val scale = FontScale(fontScale)

    private val phone by lazy { Phone(rule) }
    private var computer: Computer? = null
    private var tvs: Helper? = null
    private val frame = File("/home/claude/zd/desktop.jpg").takeIf { it.exists() }

    @Before
    fun start() {
        assumeTrue("faqat so'ralganda", System.getenv("PICTURES") != null)
        org.robolectric.shadows.ShadowLog.stream = System.out
        phone.bars()
    }

    @After
    fun stop() {
        rule.runOnUiThread { phone.app.hub.stopAll() }
        computer?.stop()
        tvs?.stop()
    }

    /** The answers of the computer come over a real connection. */
    private fun settle(name: String) {
        phone.pass(500)
        if (name == "Ijro") phone.see("35%")
        if (name == "Ekran") phone.until(what = "ekran") { !phone.shows("Ekran kelmoqda") }
    }

    private fun shot(name: String) = phone.save("$folder/$name")

    @Test
    fun firstStartAndAdding() {
        tvs = Room.open()
        shot("01-boshi")
        phone.tap("Kompyuter")
        phone.pass(300)
        shot("02-kompyuter")
        phone.tap("Brauzer")
        shot("02-kompyuter-brauzer")
        phone.tap("Fleshka")
        shot("02-kompyuter-fleshka")
        phone.tap("Kod bilan ulash")
        phone.pass(3000)
        shot("03-kod")
        phone.back()
        phone.tap("Dastur va Bluetooth")
        shot("04-dastur-bluetooth")
        phone.back()
        phone.back()
        phone.tap("Televizor")
        phone.pass(300)
        phone.see("LG oshxona")
        shot("05-televizor")
        phone.tap("Zaldagi TV")
        phone.until(what = "kod") { phone.shows("Televizor ekranidagi kodni yozing") }
        phone.keyboard(260)
        shot("06-tv-kod")
        phone.keyboard(0)
        phone.back()
        phone.tap("Bluetooth sichqoncha")
        phone.pass(300)
        shot("07-bluetooth")
    }

    @Test
    fun computer() {
        assumeTrue(Computer.available)
        phone.tap("Kompyuter")
        computer = Computer(phone.app.settings.phoneSecret(), "KOMPYUTER-ZAL", frame)
        phone.until(what = "ulanish") { phone.app.hub.state.value.connected && phone.can("Chap") }
        phone.pass(800)
        shot("10-sichqon")
        phone.tap("Klaviatura")
        phone.keyboard(260)
        shot("11-sichqon-klaviatura")
        phone.keyboard(0)
        phone.tap("Klaviaturani yopish")
        phone.hold("Esc")
        phone.pass(300)
        shot("12-tugma-tanlash")
        phone.back()
        phone.pass(300)
        for ((i, name) in listOf("Yozish", "Ijro", "Ekran", "Yana").withIndex()) {
            phone.tap(name)
            settle(name)
            shot("2$i-$name")
        }
        phone.tap("Yozish")
        phone.keyboard(260)
        shot("25-yozish-klaviatura")
        phone.keyboard(0)
        for (group in listOf("Tahrir", "Raqam", "Brauzer", "F1-F12")) {
            phone.tap(group)
            shot("26-$group")
        }
        phone.tap("Ijro")
        phone.tap("Kino")
        shot("27-kino")
        phone.tap("Musiqa")
        shot("27-musiqa")
        phone.tap("YouTube")
        phone.tap("YouTube'dan qidirish")
        phone.pass(300)
        phone.keyboard(260)
        shot("28-youtube")
        phone.keyboard(0)
        phone.back()
        phone.pass(300)
        phone.tap("Yana")
        for (name in listOf("Oynalar", "Quvvat", "Nusxa")) {
            phone.tap(name)
            phone.pass(1500)
            shot("30-$name")
            phone.back()
            phone.pass(300)
        }
        phone.tap("Quvvat")
        phone.pass(300)
        phone.tap("O'chirish")
        phone.pass(300)
        shot("31-savol")
        phone.back()
        phone.pass(300)
        phone.back()
        phone.pass(300)
        for (name in listOf("Slayd", "Dasturlar", "Fayllar", "TV'da ochish", "O'yin", "Sozlamalar", "O'z tugmangizni yasang")) {
            phone.tap(name)
            phone.pass(600)
            shot("4-$name")
            if (name == "O'z tugmangizni yasang") {
                phone.tap("Kino")
                phone.pass(200)
                shot("41-tugma")
                phone.tap("Qadam qo'shish")
                phone.pass(300)
                shot("42-qadam")
                phone.tap("Tugma")
                shot("43-qadam-tugma")
                phone.back()
                phone.pass(300)
                phone.tap("Saqlash")
                phone.pass(300)
                shot("44-tugmalar")
            } else phone.back()
            phone.pass(200)
        }
        phone.tap("KOMPYUTER-ZAL")
        phone.pass(300)
        shot("50-qurilmalar")
    }

    @Test
    fun television() {
        tvs = Room.open()
        phone.tap("Televizor")
        phone.pass(300)
        phone.see("LG oshxona")
        phone.tap("LG oshxona")
        phone.until(what = "LG") { phone.app.hub.state.value.connected && phone.can("Bosh") }
        phone.pass(600)
        shot("60-lg")
        phone.tap("Surish")
        shot("61-lg-surish")
        phone.tap("Tugmalar")
        phone.tap("Raqamlar")
        phone.pass(300)
        shot("62-raqamlar")
        phone.back()
        phone.pass(300)
        for ((i, name) in listOf("Sichqon", "Yozish", "Ilovalar", "Yana").withIndex()) {
            phone.tap(name)
            phone.pass(300)
            shot("63-$i-$name")
        }
        phone.tap("LG oshxona")
        phone.pass(300)
        phone.tap("Qurilma qo'shish")
        phone.tap("Televizor")
        phone.pass(500)
        phone.tap("Zaldagi TV")
        phone.until(what = "kod") { phone.shows("Televizor ekranidagi kodni yozing") }
        phone.write(tvs?.line("CODE ")?.substringAfter("CODE ") ?: error("kod yo'q"))
        phone.until(what = "Android TV") { phone.app.hub.state.value.connected && phone.can("Pult") }
        tvs?.say("volume 24 60 0")
        phone.pass(600)
        phone.tap("Pult")
        shot("65-android")
        phone.tap("Ijro")
        phone.pass(500)
        shot("66-android-ijro")
        phone.tap("Zaldagi TV")
        phone.pass(300)
        shot("67-qurilmalar")
        phone.tap("LG oshxona: o'zgartirish")
        phone.pass(300)
        shot("68-qurilma")
        phone.back()
        phone.pass(300)
        phone.back()
        phone.pass(300)
        phone.tap("Ulanish")
        phone.pass(300)
        shot("69-uzilgan")
    }

    @Test
    fun bluetooth() {
        phone.bluetooth("Ofisdagi noutbuk ASUS VivoBook 15")
        shot("70-bluetooth")
        for (name in listOf("Ijro", "Pult", "Yana")) {
            phone.tap(name)
            phone.pass(300)
            shot("71-$name")
        }
    }

    /** Files, the page for browsers, a visitor, pictures on a TV. */
    @Test
    fun files() {
        val dir = File(phone.rule.activity.cacheDir, "pc").apply { mkdirs() }
        val uris = listOf("Kiberxavfsizlik asoslari, 3-amaliy ish hisoboti.docx" to 245_000, "Dars videosi.mp4" to 48_300_000, "Rasm 2026-12-31.jpg" to 3_100_000).map { (name, size) ->
            File(dir, name).apply { java.io.RandomAccessFile(this, "rw").use { it.setLength(size.toLong()) } }
        }.map { androidx.core.content.FileProvider.getUriForFile(phone.rule.activity, phone.rule.activity.packageName + ".files", it) }
        phone.bluetooth("Zaldagi TV")
        phone.rule.runOnUiThread { phone.app.share.addFiles(uris) }
        phone.tap("Yana")
        phone.tap("Fayllar")
        phone.pass(500)
        shot("80-fayllar")
        phone.tap("Sahifani ochish")
        phone.pass(800)
        phone.see("Brauzerda shu manzilni oching")
        shot("81-sahifa")
        phone.back()
        phone.tap("TV'da ochish")
        phone.pass(800)
        shot("82-tvda")
        phone.tap("Dars videosi.mp4")
        phone.until(what = "ijro") { phone.app.cast.state.value.total > 0 }
        phone.pass(500)
        shot("83-ijro")
    }

    /** What is seen while the computer is off or the network is gone. */
    @Test
    fun nothingAnswers() {
        phone.app.settings.remember(
            uz.pult.sichqoncha.data.Device("pc:x", uz.pult.sichqoncha.data.DeviceKind.PC, "KOMPYUTER-ZAL", "127.0.0.1", mac = "aa:bb:cc:dd:ee:01", safe = true, seen = 5)
        )
        phone.pass(1500)
        shot("90-ulanmagan")
        phone.tap("Qayta ulash")
        phone.pass(300)
        shot("91-ulanmoqda")
        Room.found = emptyList()
        try {
            phone.tap("Boshqa qurilma")
            phone.pass(300)
            phone.tap("Qurilma qo'shish")
            phone.tap("Televizor")
            phone.pass(600)
            shot("92-tv-yo'q")
        } finally {
            Room.found = Room.all
        }
    }
}

/** Keys outside the app: on the home screen and in the notification. */
@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, qualifiers = "w360dp-h740dp-xhdpi")
class OutsidePictures {
    private fun draw(context: android.content.Context, views: android.widget.RemoteViews, width: Int, height: Int, name: String, back: Int) {
        val d = context.resources.displayMetrics.density
        val frame = android.widget.FrameLayout(context).apply { setBackgroundColor(back) }
        val view = views.apply(context, frame)
        val pad = (12 * d).toInt()
        frame.setPadding(pad, pad, pad, pad)
        frame.addView(view, android.widget.FrameLayout.LayoutParams((width * d).toInt(), (height * d).toInt()))
        val w = (width * d).toInt() + 2 * pad
        val h = (height * d).toInt() + 2 * pad
        frame.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
        frame.layout(0, 0, w, h)
        val picture = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        frame.draw(android.graphics.Canvas(picture))
        File("build/screens/tashqari").mkdirs()
        File("build/screens/tashqari/$name.png").outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun outside() {
        assumeTrue(System.getenv("PICTURES") != null)
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<TestApp>()
        app.container.settings.remember(uz.pult.sichqoncha.data.Device("x", uz.pult.sichqoncha.data.DeviceKind.LG_TV, "LG oshxona", "1.2.3.4"))
        for (night in listOf(false, true)) {
            val config = android.content.res.Configuration(app.resources.configuration).apply {
                uiMode = (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or if (night) android.content.res.Configuration.UI_MODE_NIGHT_YES else android.content.res.Configuration.UI_MODE_NIGHT_NO
            }
            val context = app.createConfigurationContext(config)
            draw(context, uz.pult.sichqoncha.outside.PultWidget.views(app), 336, 84, "vidjet-$night", 0xFF6B8CAE.toInt())
            draw(context, uz.pult.sichqoncha.outside.OutsideKey.notification(app), 312, 44, "xabar-$night", if (night) 0xFF1F1F1F.toInt() else 0xFFFFFFFF.toInt())
        }
    }
}

/** The phone held sideways. */
@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, qualifiers = "w740dp-h360dp-land-xhdpi")
class SidewaysPictures {
    @get:org.junit.Rule
    val rule = createAndroidComposeRule<MainActivity>()
    private val phone by lazy { Phone(rule) }
    private var computer: Computer? = null

    @After
    fun stop() {
        rule.runOnUiThread { phone.app.hub.stopAll() }
        computer?.stop()
    }

    @Test
    fun sideways() {
        assumeTrue(System.getenv("PICTURES") != null && Computer.available)
        phone.save("yonbosh/01-boshi")
        phone.tap("Kompyuter")
        computer = Computer(phone.app.settings.phoneSecret(), "KOMPYUTER-ZAL", File("/home/claude/zd/desktop.jpg").takeIf { it.exists() })
        phone.until(what = "ulanish") { phone.app.hub.state.value.connected && phone.can("Chap") }
        phone.pass(800)
        phone.save("yonbosh/10-sichqon")
        for (name in listOf("Yozish", "Ijro", "Ekran", "Yana")) {
            phone.tap(name)
            phone.pass(500)
            if (name == "Ijro") phone.see("35%")
            if (name == "Ekran") phone.until(what = "ekran") { !phone.shows("Ekran kelmoqda") }
            phone.save("yonbosh/11-$name")
        }
        phone.tap("O'yin")
        phone.pass(500)
        phone.save("yonbosh/20-o'yin")
        phone.tap("Orqaga")
        phone.tap("Ekran")
        phone.tap("To'liq ekran")
        phone.pass(500)
        phone.until(what = "ekran") { !phone.shows("Ekran kelmoqda") }
        phone.save("yonbosh/21-to'liq")
    }
}

class FontScale(private val scale: Float) : org.junit.rules.ExternalResource() {
    override fun before() = RuntimeEnvironment.setFontScale(scale)
}

class LightPictures : Pictures("yorug")

@Config(qualifiers = "w360dp-h740dp-night-xhdpi")
class DarkPictures : Pictures("qorongi")

@Config(qualifiers = "w320dp-h600dp-xhdpi")
class SmallPictures : Pictures("kichik")

class LargeTextPictures : Pictures("katta", 1.5f)
