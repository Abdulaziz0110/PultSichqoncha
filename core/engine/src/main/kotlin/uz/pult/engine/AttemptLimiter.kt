package uz.pult.engine

/** Stops guessing of short codes: few wrong attempts per device and in total within [windowMs]. Thread safe. */
class AttemptLimiter(
    private val perPeer: Int = 5,
    private val total: Int = 20,
    private val windowMs: Long = 60_000L,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    private val failures = ArrayList<Pair<String, Long>>()

    @Synchronized
    fun fail(peer: String) {
        failures.add(Pair(peer, clock()))
    }

    @Synchronized
    fun isBlocked(peer: String): Boolean {
        val now = clock()
        failures.removeAll { now - it.second > windowMs }
        return failures.size >= total || failures.count { it.first == peer } >= perPeer
    }
}
