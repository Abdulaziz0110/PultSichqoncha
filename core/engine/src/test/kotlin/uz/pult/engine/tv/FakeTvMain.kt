package uz.pult.engine.tv

/** Runs the fake TVs on fixed ports so that other remote control programs can be tried with them. */
fun main() {
    val android = FakeAndroidTv(pairingPort = AndroidTv.PAIRING_PORT, remotePort = AndroidTv.REMOTE_PORT)
    val samsung = FakeSamsung(TvIdentity.create(), SamsungTv.SECURE_PORT).start()
    FakeSamsung(null, SamsungTv.PLAIN_PORT).start()
    val lg = FakeLg(TvIdentity.create(), LgTv.SECURE_PORT).start()
    println("READY")
    while (true) {
        android.codes.poll()?.let { println("CODE $it") }
        for ((name, queue) in listOf("android" to android.done, "samsung" to samsung.done, "lg" to lg.done)) {
            while (true) println(name + " " + (queue.poll() ?: break).replace("\n", "|"))
        }
        System.out.flush()
        Thread.sleep(50)
    }
}
