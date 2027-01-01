package uz.pult.engine.tv

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvRemoteTest {
    private val closing = ArrayList<() -> Unit>()

    @After
    fun closeAll() = closing.forEach { it() }

    private class Events : (TvEvent) -> Unit {
        private val all = LinkedBlockingQueue<TvEvent>()
        override fun invoke(event: TvEvent) {
            all.add(event)
        }

        inline fun <reified T : TvEvent> wait(crossinline fits: (T) -> Boolean = { true }): T = next { it is T && fits(it) } as T

        private val seen = ArrayList<TvEvent>()

        /** Events may come in any order: the others stay for the next question. */
        fun next(fits: (TvEvent) -> Boolean): TvEvent {
            seen.firstOrNull(fits)?.let {
                seen.remove(it)
                return it
            }
            while (true) {
                val event = all.poll(8, TimeUnit.SECONDS) ?: throw AssertionError("Not in $seen")
                if (fits(event)) return event
                seen.add(event)
            }
        }
    }

    private fun LinkedBlockingQueue<String>.next(): String = poll(8, TimeUnit.SECONDS) ?: throw AssertionError("The TV got nothing")

    private fun LinkedBlockingQueue<String>.until(part: String): String {
        while (true) next().let { if (part in it) return it }
    }

    @Test
    fun certificateIsSelfSignedAndSurvivesStorage() {
        val identity = TvIdentity.create()
        identity.certificate.verify(identity.certificate.publicKey)
        identity.certificate.checkValidity()
        val again = TvIdentity.fromText(identity.toText())
        assertEquals(identity.certificate, again?.certificate)
        assertEquals(identity.key, again?.key)
        assertNull(TvIdentity.fromText("buzilgan"))
        assertNull(TvIdentity.fromText("a.b"))
    }

    @Test
    fun androidTvIsPairedWithTheCodeAndControlled() {
        val tv = FakeAndroidTv().also { closing.add(it::close) }
        val phone = TvIdentity.create()

        // Not paired yet: the TV refuses the phone.
        val refused = Events()
        AndroidTv("127.0.0.1", tv.remotePort, phone, TvSecret(), refused).start().also { closing.add(it::close) }
        assertEquals(TvError.NOT_PAIRED, refused.wait<TvEvent.Closed>().reason)

        AndroidTvPairing("127.0.0.1", tv.pairingPort, phone, "Redmi").use { pairing ->
            pairing.start()
            val code = tv.codes.next()
            assertFalse(pairing.finish("zzzzzz"))
            assertFalse(pairing.finish("00"))
            assertTrue(pairing.finish(code))
        }

        val events = Events()
        val remote = AndroidTv("127.0.0.1", tv.remotePort, phone, TvSecret(), events).start().also { closing.add(it::close) }
        val secret = events.wait<TvEvent.Paired>().secret
        assertEquals(64, secret.pin.length)
        assertEquals("Artel TV", events.wait<TvEvent.Ready>().name)
        val state = events.wait<TvEvent.State> { it.state.app != null }.state
        assertEquals(12, state.volume)
        assertEquals(50, state.volumeMax)
        assertEquals(TvApp("com.google.android.youtube.tv", "YouTube", "market://launch?id=com.google.android.youtube.tv"), state.apps.single())
        assertEquals("pong 99", tv.done.next())

        remote.press(TvKey.OK)
        remote.hold(TvKey.LEFT, true)
        remote.hold(TvKey.LEFT, false)
        remote.press(TvKey.digit(7))
        remote.text("Salom dunyo")
        remote.launch(state.apps.single())
        remote.open("https://youtu.be/abc")
        assertEquals("key 23 3", tv.done.next())
        assertEquals("key 21 1", tv.done.next())
        assertEquals("key 21 2", tv.done.next())
        assertEquals("key 14 3", tv.done.next())
        assertEquals("text 3 7 Salom dunyo", tv.done.next())
        assertEquals("link market://launch?id=com.google.android.youtube.tv", tv.done.next())
        assertEquals("link https://youtu.be/abc", tv.done.next())

        tv.volume(13, 50, true)
        assertEquals(TvState(13, 50, true, state.app, true, state.apps), events.wait<TvEvent.State> { it.state.volume == 13 }.state)
        tv.drop()
        assertEquals(TvError.LOST, events.wait<TvEvent.Closed>().reason)

        // The next time no code is needed; another device at the same address is refused.
        val later = Events()
        AndroidTv("127.0.0.1", tv.remotePort, phone, secret, later).start().also { closing.add(it::close) }
        later.wait<TvEvent.Ready>()
        val wrong = Events()
        AndroidTv("127.0.0.1", tv.remotePort, phone, TvSecret(pin = "00"), wrong).start().also { closing.add(it::close) }
        assertEquals(TvError.CHANGED, wrong.wait<TvEvent.Closed>().reason)
    }

    @Test
    fun wrongCodeIsRefusedByTheTv() {
        val tv = FakeAndroidTv().also { closing.add(it::close) }
        val phone = TvIdentity.create()
        AndroidTvPairing("127.0.0.1", tv.pairingPort, phone, "Redmi").use { pairing ->
            pairing.start()
            val code = tv.codes.next()
            // A code with a right check sum but other digits.
            val other = (0..0xFFFF).map { "%04X".format(it) }.first { it != code.substring(2) && (0..0).any { _ -> true } }
            val forged = (0..255).map { "%02X".format(it) + other }.first { it.substring(0, 2) != code.substring(0, 2) || other != code.substring(2) }
            assertFalse(pairing.finish(forged))
        }
    }

    @Test
    fun nothingAnswers() {
        val events = Events()
        AndroidTv("127.0.0.1", 9, TvIdentity.create(), TvSecret(), events).start()
        assertEquals(TvError.UNREACHABLE, events.wait<TvEvent.Closed>().reason)
        val samsung = Events()
        SamsungTv("127.0.0.1", "Redmi", TvSecret(), 9, 9, samsung).start()
        assertEquals(TvError.UNREACHABLE, samsung.wait<TvEvent.Closed>().reason)
    }

    @Test
    fun samsungAsksOnceAndKeepsTheToken() {
        val tv = FakeSamsung(TvIdentity.create()).start().also { closing.add(it::close) }
        val events = Events()
        val remote = SamsungTv("127.0.0.1", "Redmi Note", TvSecret(), tv.port, 9, events).start().also { closing.add(it::close) }
        events.wait<TvEvent.NeedsPermission>()
        val secret = events.wait<TvEvent.Paired>().secret
        assertEquals("12345678", secret.token)
        events.wait<TvEvent.Ready>()
        assertEquals(listOf("YouTube", "Internet"), events.wait<TvEvent.State>().state.apps.map { it.name })
        assertTrue("UmVkbWkgTm90ZQ%3D%3D" in tv.peers[0].path)

        tv.done.until("installedApp")
        remote.press(TvKey.VOLUME_UP)
        assertEquals("""{"method":"ms.remote.control","params":{"Cmd":"Click","DataOfCmd":"KEY_VOLUP","Option":"false","TypeOfRemote":"SendRemoteKey"}}""", tv.done.next())
        remote.move(5, -3)
        assertEquals("""{"method":"ms.remote.control","params":{"Cmd":"Move","Position":{"x":5,"y":-3,"Time":"0"},"TypeOfRemote":"ProcessMouseDevice"}}""", tv.done.next())
        remote.text("salom")
        tv.done.until("textReceived")
        assertTrue("c2Fsb20=" in tv.done.next())
        remote.launch(TvApp("111299001912", "YouTube", "2:111299001912"))
        assertTrue("DEEP_LINK" in tv.done.next())
        tv.peers[0].ping()
        assertEquals("pong 7, 8", tv.done.next())

        val later = Events()
        SamsungTv("127.0.0.1", "Redmi Note", secret, tv.port, 9, later).start().also { closing.add(it::close) }
        later.wait<TvEvent.Ready>()
        assertTrue("token=12345678" in tv.peers[1].path)
    }

    @Test
    fun samsungRefusal() {
        val tv = FakeSamsung(TvIdentity.create(), allow = false).start().also { closing.add(it::close) }
        val events = Events()
        SamsungTv("127.0.0.1", "Redmi", TvSecret(), tv.port, 9, events).start().also { closing.add(it::close) }
        assertEquals(TvError.REFUSED, events.wait<TvEvent.Closed>().reason)
    }

    @Test
    fun samsungIsRecognisedByItsPage() {
        val tv = FakeSamsung(null).start().also { closing.add(it::close) }
        val found = TvFinder.samsung("127.0.0.1", tv.port)
        assertEquals("Zaldagi \"katta\" TV", found?.name)
        assertEquals("samsung:aa:bb:cc:dd:ee:ff", found?.id)
        assertNull(TvFinder.samsung("127.0.0.1", 9))
    }

    @Test
    fun lgIsPairedAndControlledOverTwoSockets() {
        for (refusesSigned in listOf(true, false)) {
            val tv = FakeLg(TvIdentity.create(), refusesSigned = refusesSigned).start().also { closing.add(it::close) }
            val events = Events()
            val remote = LgTv("127.0.0.1", TvSecret(), tv.port, 9, events).start().also { closing.add(it::close) }
            events.wait<TvEvent.NeedsPermission>()
            val secret = events.wait<TvEvent.Paired>().secret
            assertEquals("kalit1", secret.token)
            events.wait<TvEvent.Ready>()
            val state = events.wait<TvEvent.State> { it.state.app == "netflix" && it.state.apps.size == 2 }.state
            assertEquals(17, state.volume)
            tv.done.until("getForegroundAppInfo")
            remote.press(TvKey.HOME)
            assertEquals("type:button\nname:HOME\n\n", tv.done.next())
            remote.move(4, 9)
            assertEquals("type:move\ndx:4\ndy:9\ndown:0\n\n", tv.done.next())
            remote.click()
            assertEquals("type:click\n\n", tv.done.next())
            remote.volume(33)
            assertTrue("\"volume\":33" in tv.done.until("setVolume"))
            remote.text("O'zbek")
            assertTrue("\"text\":\"O'zbek\"" in tv.done.until("insertText"))

            val later = Events()
            LgTv("127.0.0.1", secret, tv.port, 9, later).start().also { closing.add(it::close) }
            later.wait<TvEvent.Ready>()
        }
    }

    @Test
    fun protobufNumbersAndLengths() {
        val data = ProtoWriter().number(1, 300).text(2, "ab").message(15) { number(1, 1) }.toByteArray()
        assertEquals("08ac0212026162" + "7a020801", data.joinToString("") { "%02x".format(it.toInt() and 0xFF) })
        val parsed = ProtoMessage.parse(data)
        assertEquals(300, parsed.number(1))
        assertEquals("ab", parsed.text(2))
        assertEquals(1, parsed.message(15).number(1))
        assertFalse(parsed.has(3))
        for (broken in listOf(byteArrayOf(8), byteArrayOf(0x12, 5, 1), byteArrayOf(0x0B))) {
            assertNotNull(runCatching { ProtoMessage.parse(broken) }.exceptionOrNull())
        }
    }

    @Test
    fun jsonBothWays() {
        val text = """{"a":[1,2.5,-3e2,true,false,null],"b":{"c":"x\"\\\n\u0041"},"d":""}"""
        val value = Json.obj(text)
        assertEquals(listOf(1.0, 2.5, -300.0, true, false, null), value["a"])
        assertEquals("x\"\\\nA", value.obj("b").text("c"))
        assertEquals("""{"a":[1,2.5,-300,true,false,null],"b":{"c":"x\"\\\nA"},"d":""}""", Json.write(value))
        for (broken in listOf("", "{", "[1,]", "{\"a\"}", "tru", "\"abc", "{} x")) assertTrue(broken, runCatching { Json.parse(broken) }.isFailure)
        assertTrue(Json.obj("[1]").isEmpty())
    }
}
