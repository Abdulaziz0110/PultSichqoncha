package uz.pult.sichqoncha

import android.content.Intent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import uz.pult.engine.PowerAction
import uz.pult.engine.tv.TvKey
import uz.pult.sichqoncha.data.Device
import uz.pult.sichqoncha.data.DeviceKind
import uz.pult.sichqoncha.data.MyButton
import uz.pult.sichqoncha.data.Step
import uz.pult.sichqoncha.data.VolumeKeysMode
import uz.pult.sichqoncha.link.LinkPhase
import uz.pult.sichqoncha.outside.OutsideKey
import uz.pult.sichqoncha.outside.PultWidget
import uz.pult.sichqoncha.service.PultService
import uz.pult.sichqoncha.ui.MainActivity

/** The app with the real PC program and with pretend TVs: what is pressed here must arrive there. */
@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, qualifiers = "w360dp-h740dp-xhdpi")
class RemoteTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()
    private val phone by lazy { Phone(rule) }
    private val helpers = ArrayList<Helper>()

    @Before
    fun start() = phone.bars()

    @After
    fun stop() {
        // The next test has an app of its own, but the same ports.
        rule.runOnUiThread { phone.app.hub.stopAll() }
        helpers.forEach { it.stop() }
    }

    private fun computer(): Computer {
        assumeTrue("python3 kerak", Computer.available)
        phone.tap("Kompyuter")
        val pc = Computer(phone.app.settings.phoneSecret())
        helpers.add(pc)
        phone.until(what = "ulanish") { phone.app.hub.state.value.connected && phone.can("Chap") }
        phone.pass(300)
        return pc
    }

    private fun Helper.hears(text: String, action: () -> Unit) {
        forget()
        action()
        phone.until(10_000, text) { take().any { text in it } }
    }

    @Test
    fun keysArriveAtTheComputer() {
        val pc = computer()
        val link = phone.app.hub.state.value
        assertTrue("aloqa shifrlangan bo'lsin", link.sealed)
        assertEquals("KOMPYUTER", link.name)
        pc.hears("('button', 1, True)") { phone.tap("Chap") }
        pc.hears("('button', 2, False)") { phone.tap("O'ng") }
        pc.hears("('key', 0, 41)") { phone.tap("Esc") }
        pc.hears("('consumer', 205)") { phone.tap("Pauza") }
        phone.tap("Klaviatura")
        pc.hears("('text', 'Salom o')") { phone.write("Salom o") }
        pc.hears("('key', 0, 42)") { phone.tap("Tozalash"); phone.tap("Yozish"); phone.tap("Oxirgisini o'chirish") }
        pc.hears("('key', 1, 6)") { phone.tap("Tahrir"); phone.tap("Nusxa") }
        pc.hears("('key', 0, 36)") { phone.tap("Raqam"); phone.tap("7") }
        pc.hears("('key', 0, 69)") { phone.tap("F1-F12"); phone.tap("F12") }
        phone.tap("Ijro")
        phone.see("35%")
        pc.hears("('key', 0, 14)") { phone.tap("Pauza") }
        pc.hears("('mute', True)") { phone.tap("Ovozsiz") }
        phone.tap("YouTube'dan qidirish")
        phone.pass(300)
        phone.write("Jasur Umirov qo'shiqlari")
        pc.hears("('run', 'https://www.youtube.com/results?search_query=Jasur+Umirov+qo%27shiqlari')") { phone.tap("Qidirish") }
        phone.pass(400)
        phone.tap("Yana")
        phone.tap("Oynalar")
        phone.see("Darslik - PowerPoint")
        pc.hears("('window', 102, 'close')") { phone.tap("YouTube - Google Chrome: oynani yopish") }
        phone.until(what = "oyna ro'yxatdan ketsin") { !phone.shows("YouTube - Google Chrome") }
        pc.hears("('window', 103, 'focus')") { phone.tap("Hisobot.docx - Word") }
        phone.pass(400)
        phone.tap("Quvvat")
        phone.pass(300)
        pc.hears("('power', 'lock', 0)") { phone.tap("Qulflash") }
        phone.pass(400)
        phone.tap("Quvvat")
        phone.pass(300)
        phone.tap("O'chirish")
        phone.pass(400)
        phone.see("Kompyuter o'chirilsinmi?")
        pc.hears("('power', 'shutdown', 10)") { phone.tap("O'chirish") }
        phone.pass(400)
        phone.tap("Dasturlar")
        pc.hears("('run', 'calc')") { phone.tap("Kalkulyator") }
        phone.back()
        phone.tap("Slayd")
        pc.hears("('key', 0, 79)") { phone.tap("Keyingi") }
        pc.hears("('key', 1, 15)") { phone.tap("Lazer") }
    }

    /** Volume keys of the phone, the switch of the strip, and the way back. */
    @Test
    fun volumeKeysAndTheSwitch() {
        val pc = computer()
        pc.hears("('consumer', 233)") { assertTrue(rule.activity.onKeyDown(android.view.KeyEvent.KEYCODE_VOLUME_UP, null)) }
        phone.app.settings.update { it.copy(volumeKeys = VolumeKeysMode.SLIDES) }
        pc.hears("('key', 0, 79)") { assertTrue(rule.activity.onKeyDown(android.view.KeyEvent.KEYCODE_VOLUME_DOWN, null)) }
        phone.app.settings.update { it.copy(volumeKeys = VolumeKeysMode.OFF) }
        assertFalse(rule.activity.onKeyUp(android.view.KeyEvent.KEYCODE_VOLUME_DOWN, null))
        phone.tap("Ulanish")
        phone.until(what = "uzilish") { phone.app.hub.state.value.phase == LinkPhase.OFF }
        phone.see("Ulanmagan")
        phone.tap("Qayta ulash")
        phone.until(what = "qayta ulanish") { phone.app.hub.state.value.connected }
        pc.hears("('button', 1, True)") { phone.tap("Chap") }
    }

    @Test
    fun ownButtonDoesItsStepsInOrder() {
        val pc = computer()
        phone.tap("Yana")
        phone.tap("O'z tugmangizni yasang")
        phone.tap("Kino")
        phone.tap("Saqlash")
        phone.pass(300)
        val button = phone.app.settings.buttons.value.single()
        assertEquals("Kino", button.name)
        assertEquals(4, button.steps.size)
        phone.app.settings.saveButton(button.copy(steps = listOf(Step.Open("calc"), Step.Wait(1), Step.Type("2+2"), Step.Press(0, 40), Step.Volume(25), Step.Power(PowerAction.LOCK))))
        phone.pass(200)
        pc.forget()
        phone.tap("Kino")
        val order = listOf("('run', 'calc')", "('text', '2+2')", "('key', 0, 40)", "('volume', 25)", "('power', 'lock', 10)")
        phone.until(20_000, "qadamlar") { order.all { step -> pc.take().any { step in it } } }
        val at = order.map { step -> pc.seen.indexOfLast { step in it } }
        assertEquals(at.sorted(), at)
        // Removing is done at once and can be undone.
        phone.hold("Kino")
        phone.tap("Tugmani olib tashlash")
        phone.pass(300)
        assertTrue(phone.app.settings.buttons.value.isEmpty())
        phone.tap("Qaytarish")
        assertEquals("Kino", phone.app.settings.buttons.value.single().name)
    }

    @Test
    fun televisionsListen() {
        val tvs = Room.open().also { helpers.add(it) }
        phone.tap("Televizor")
        phone.pass(300)
        phone.see("Samsung Q60 yotoqxona")
        phone.tap("Samsung Q60 yotoqxona")
        phone.until(what = "Samsung") { phone.app.hub.state.value.connected && phone.can("Bosh") }
        tvs.hears("KEY_HOME") { phone.tap("Bosh") }
        tvs.hears("KEY_VOLUP") { phone.tap("Ovoz +") }
        phone.tap("Raqamlar")
        phone.pass(300)
        tvs.hears("KEY_5") { phone.tap("5") }
        phone.back()
        phone.pass(300)
        phone.tap("Ilovalar")
        phone.see("YouTube")
        tvs.hears("111299001912") { phone.tap("YouTube") }
        // A second TV: the first one is let go.
        phone.tap("Samsung Q60 yotoqxona")
        phone.pass(300)
        phone.tap("Qurilma qo'shish")
        phone.tap("Televizor")
        phone.pass(500)
        phone.tap("Zaldagi TV")
        phone.until(what = "kod") { phone.shows("Televizor ekranidagi kodni yozing") }
        phone.write("000000")
        phone.until(what = "kod xato") { phone.shows("Kod to'g'ri kelmadi") && phone.shows("Televizor ekranidagi kodni yozing") }
        val code = generateSequence { tvs.line("CODE ", 2) }.last().substringAfter("CODE ")
        phone.write(code)
        phone.until(what = "Android TV") { phone.app.hub.state.value.let { it.connected && it.name == "Zaldagi TV" } && phone.can("Pult") }
        phone.tap("Pult")
        tvs.hears("android key 3 ") { phone.tap("Bosh") }
        // Both stand in the strip: one touch goes back to the other.
        phone.tap("Samsung Q60 yotoqxona")
        phone.until(what = "Samsung qaytdi") { phone.app.hub.state.value.let { it.connected && it.name == "Samsung Q60 yotoqxona" } }
        phone.tap("Samsung Q60 yotoqxona")
        phone.pass(300)
        phone.tap("Zaldagi TV: o'zgartirish")
        phone.pass(300)
        phone.tap("Ro'yxatdan olib tashlash")
        phone.pass(300)
        assertEquals(1, phone.app.settings.devices.value.size)
        phone.tap("Qaytarish")
        assertEquals(2, phone.app.settings.devices.value.size)
    }

    /** The computer was left at "Yana": a television added from there must still open with its remote. */
    @Test
    fun newTelevisionOpensWithItsRemote() {
        computer()
        phone.see("batareya 87%")
        helpers.add(Room.open())
        phone.tap("Yana")
        phone.pass(300)
        phone.tap(phone.app.hub.state.value.name.orEmpty())
        phone.pass(300)
        phone.tap("Qurilma qo'shish")
        phone.tap("Televizor")
        phone.pass(300)
        phone.see("Samsung Q60 yotoqxona")
        phone.tap("Samsung Q60 yotoqxona")
        phone.until(what = "TV pulti") { phone.app.hub.state.value.let { it.connected && it.name == "Samsung Q60 yotoqxona" } && phone.can("Bosh") }
        assertFalse("the battery of the computer is not the battery of the TV", phone.shows("batareya"))
    }

    /** A key of the widget connects the device used last and is pressed then. */
    @Test
    fun keysOutsideTheApp() {
        val pc = computer()
        phone.tap("Ulanish")
        phone.until(what = "uzilish") { phone.app.hub.state.value.phase == LinkPhase.OFF }
        val views = PultWidget.views(rule.activity)
        assertEquals(R.layout.widget_keys, views.layoutId)
        val intent = Intent(rule.activity, PultService::class.java).setAction(PultService.ACTION_KEY + OutsideKey.MUTE.name)
        pc.forget()
        val service = Robolectric.buildService(PultService::class.java, intent).create().startCommand(0, 1)
        phone.until(20_000, "vidjet") { pc.take().any { "('consumer', 226)" in it } }
        assertTrue(phone.app.hub.state.value.connected)
        service.destroy()
    }

    /** Computer, Bluetooth and settings of version 3 are still there. */
    @Test
    fun oldDevicesOfVersion3() {
        val prefs = rule.activity.getSharedPreferences("pult_settings", 0)
        prefs.edit().clear().putString("computers", """[{"name":"OFIS","host":"192.168.1.7","code":"123456","mac":"aa:bb:cc:dd:ee:01","seen":5},{"name":"UY","host":"192.168.1.9","code":"654321","mac":"","seen":3}]""")
            .putString("last_hid_host", "AA:BB:CC:00:11:22").putString("phone_code", "482913").putString("links", """[{"name":"Kun","target":"https://kun.uz"}]""")
            .putFloat("sensitivity", 2.25f).putString("theme", "DARK").putString("volume_keys", "SLIDES").commit()
        val store = uz.pult.sichqoncha.data.SettingsStore(rule.activity)
        assertEquals(listOf("OFIS", "UY", "AA:BB:CC:00:11:22"), store.devices.value.map { it.name })
        assertEquals("aa:bb:cc:dd:ee:01", store.devices.value[0].mac)
        assertEquals("123456", store.devices.value[0].secret)
        assertEquals(DeviceKind.BLUETOOTH, store.devices.value[2].kind)
        assertEquals("https://kun.uz", store.links.value.single().target)
        assertEquals(2.25f, store.state.value.sensitivity)
        assertEquals(VolumeKeysMode.SLIDES, store.state.value.volumeKeys)
        assertTrue(store.phoneSecret().startsWith("482913"))
        store.remember(Device("x", DeviceKind.LG_TV, "TV", "1.2.3.4", secret = "k"))
        store.saveButton(MyButton("b", "Kino", 2, listOf(Step.Wait(3), Step.Type("o'zbekcha \"matn\""))))
        val again = uz.pult.sichqoncha.data.SettingsStore(rule.activity)
        assertEquals(store.devices.value, again.devices.value)
        assertEquals(store.buttons.value, again.buttons.value)
    }

    /** Everything that can be pressed is pressed, on every page; nothing may crash. */
    @Test
    fun everyKeyOfEveryPage() {
        computer()
        phone.app.settings.saveButton(MyButton("b", "Sinov", 2, listOf(Step.Wait(1))))
        val leave = setOf("Ulanish", "Orqaga", "KOMPYUTER")
        val pressed = HashSet<String>()
        val missed = ArrayList<String>()
        fun press(names: List<String>, home: () -> Unit) {
            for (name in names.filter { it !in leave && it != "?" }.distinct()) {
                if (!phone.can(name)) home()
                // Another group of keys may have been chosen meanwhile.
                for (group in listOf("Asosiy", "YouTube", "Klaviaturani yopish")) if (!phone.can(name) && phone.can(group)) phone.tap(group)
                if (!phone.can(name)) {
                    missed.add(name)
                    continue
                }
                phone.tap(name)
                phone.pass(250)
                pressed.add(name)
            }
        }
        fun front() {
            var n = 0
            while (!(phone.can("Yana") && phone.can("Sichqon")) && n++ < 6) {
                phone.back()
                phone.pass(300)
            }
            assertTrue("bosh sahifa", phone.can("Yana"))
        }
        for (section in listOf("Sichqon", "Yozish", "Ijro", "Ekran", "Yana")) {
            val open = {
                front()
                phone.tap(section)
                phone.pass(200)
            }
            open()
            press(phone.keys(), open)
        }
        for (page in listOf("Slayd", "Dasturlar", "Fayllar", "TV'da ochish", "O'yin", "Sozlamalar", "Yangi tugma")) {
            val open = {
                front()
                phone.tap("Yana")
                phone.tap(page)
                phone.pass(300)
            }
            open()
            press(phone.keys(), open)
        }
        front()
        assertTrue(phone.app.hub.state.value.connected)
        println("bosildi: ${pressed.size}: $pressed")
        assertEquals("bosilmay qolgani", emptyList<String>(), missed)
        assertTrue("bosilgani: ${pressed.size}", pressed.size > 85)
    }

    @Test
    fun everyKeyOfTheTvRemote() {
        Room.open().also { helpers.add(it) }
        phone.tap("Televizor")
        phone.pass(300)
        phone.see("LG oshxona")
        phone.tap("LG oshxona")
        phone.until(what = "LG") { phone.app.hub.state.value.connected && phone.can("Bosh") }
        for (section in listOf("Pult", "Sichqon", "Yozish", "Ilovalar", "Yana")) {
            phone.tap(section)
            for (name in phone.keys().filter { it !in setOf("Ulanish", "?") && !it.startsWith("LG oshxona") }.distinct()) {
                if (!phone.can(name)) {
                    phone.back()
                    phone.pass(300)
                }
                if (!phone.can(section)) continue
                phone.tap(section)
                if (phone.can(name)) phone.tap(name)
                phone.pass(200)
            }
        }
        assertTrue(phone.app.hub.state.value.connected)
        assertEquals(TvKey.entries.size, TvKey.entries.distinct().size)
    }
}
