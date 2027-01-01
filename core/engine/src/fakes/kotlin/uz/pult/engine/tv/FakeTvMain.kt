package uz.pult.engine.tv

import kotlin.concurrent.thread

/**
 * Runs the fake TVs in a process of their own, on the ports of real TVs, so that the app and other remote control
 * programs can be tried with them. What the TVs are told is printed; lines on the standard input make them talk.
 * With the word "android" only the Android TV runs: one address can not be three televisions at once.
 */
fun main(args: Array<String>) {
    val android = FakeAndroidTv(pairingPort = AndroidTv.PAIRING_PORT, remotePort = AndroidTv.REMOTE_PORT)
    val others = if ("android" in args) emptyList() else {
        FakeSamsung(null, SamsungTv.PLAIN_PORT).start()
        listOf("samsung" to FakeSamsung(TvIdentity.create(), SamsungTv.SECURE_PORT).start().done, "lg" to FakeLg(TvIdentity.create(), LgTv.SECURE_PORT).start().done)
    }
    println("READY")
    thread(isDaemon = true) {
        while (true) {
            val words = (readlnOrNull() ?: break).split(' ')
            when (words[0]) {
                "volume" -> android.volume(words[1].toInt(), words[2].toInt(), words[3] == "1")
                "app" -> android.app(words[1], words[2], words[3].toInt(), words[4].toInt())
                "drop" -> android.drop()
                "forget" -> android.forgetEveryone()
            }
        }
    }
    while (true) {
        android.codes.poll()?.let { println("CODE $it") }
        for ((name, queue) in listOf("android" to android.done) + others) {
            while (true) println(name + " " + (queue.poll() ?: break).replace("\n", "|"))
        }
        System.out.flush()
        Thread.sleep(50)
    }
}
