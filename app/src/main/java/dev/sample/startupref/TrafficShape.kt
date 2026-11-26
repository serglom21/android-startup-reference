package dev.sample.startupref

/**
 * Request start times for the 172-span target.
 *
 * The placement is built so that, if each of the 75 paired requests produced
 * two http.client spans and each of the 22 singles produced one, the launch
 * activity would have 172 http.client spans: 77 starting before 2.55s and 95
 * after, with starts from 0.6s to 5.0s plus one straggler at 6.7s, and the
 * busiest window at 2.0–3.0s. 36 of the pairs are before the Path and 39 after.
 *
 * Whether a pair actually produces two spans is a guess. See Traffic.buildClient.
 */
object TrafficShape {
    data class Shot(val atMs: Long, val pair: Boolean)

    fun shots(): List<Shot> {
        val shots = ArrayList<Shot>(97)
        // 36 pairs before the Path (2.55s). Last start is 2.48s so a few
        // milliseconds of scheduler delay still lands before TTFD.
        linspace(600, 1_100, 6).forEach { shots += Shot(it, true) }
        linspace(1_200, 1_900, 8).forEach { shots += Shot(it, true) }
        linspace(2_000, 2_480, 22).forEach { shots += Shot(it, true) }
        // 5 singles before the Path.
        linspace(900, 2_400, 5).forEach { shots += Shot(it, false) }
        // 39 pairs after the Path. First start is 2.62s. One of them is the
        // 6.7s straggler.
        linspace(2_620, 3_000, 24).forEach { shots += Shot(it, true) }
        linspace(3_100, 5_000, 14).forEach { shots += Shot(it, true) }
        shots += Shot(6_700, true)
        // 17 singles after the Path.
        linspace(2_650, 2_950, 8).forEach { shots += Shot(it, false) }
        linspace(3_200, 4_900, 9).forEach { shots += Shot(it, false) }
        return shots.sortedBy { it.atMs }
    }

    private fun linspace(start: Long, end: Long, count: Int): List<Long> {
        if (count <= 1) return listOf(start)
        return (0 until count).map { index ->
            start + (end - start) * index / (count - 1)
        }
    }
}
