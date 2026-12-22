package cavesurvey.core

import java.time.Instant
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Backsights.checks finds the legs ending at a station through an index now; on random
 * surveys it must give exactly what looking through every earlier leg gave.
 */
class BacksightsSpeedTest {
    /** The search as it was: every earlier leg ending where this shot starts. */
    private fun reference(shots: List<Shot>, info: SurveyInfo): Map<Long, Backsights.Check> {
        val legs = LinkedHashMap<Pair<String, String>, MutableList<Shot>>()
        val out = LinkedHashMap<Long, Backsights.Check>()
        for (s in shots) {
            if (s.deleted || !s.isLeg || s.kind == ShotKind.SCAN || ShotFlag.EXCLUDED in s.flags || s.distance <= 0) continue
            val a = s.from!!.trim(); val b = s.to!!.trim()
            if (a == b) continue
            // Reuse the real code for one shot at a time by giving it only the legs this shot can see.
            val seen = legs.filterKeys { it == (b to a) || it.second == a }.values.flatten()
            val one = Backsights.checks(seen + s, info)[s.id]
            if (one != null) out[s.id] = one
            legs.getOrPut(a to b) { ArrayList() } += s
        }
        return out
    }

    @Test
    fun sameAnswersOnRandomSurveys() {
        val r = Random(11)
        repeat(30) { round ->
            val shots = ArrayList<Shot>()
            var id = 1L
            fun shot(from: String, to: String, d: Double, az: Double, inc: Double) {
                shots += Shot(id, Instant.EPOCH.plusSeconds(id), ShotKind.SHOT, from, to, d, (az % 360 + 360) % 360, inc,
                    null, null, null, null, emptySet(), null, false)
                id++
            }
            val n = r.nextInt(5, 60)
            for (i in 0 until n) {
                val d = r.nextDouble(1.0, 10.0); val az = r.nextDouble(0.0, 360.0); val inc = r.nextDouble(-80.0, 80.0)
                shot("$i", "${i + 1}", d, az, inc)
                if (r.nextInt(3) == 0) shot("${i + 1}", "$i", d + r.nextDouble(-0.2, 0.2), az + 180 + r.nextDouble(-3.0, 3.0), -inc)
                if (r.nextInt(4) == 0) shot("${i + 1}", "${i + 2}", d, az + 180 + r.nextDouble(-5.0, 5.0), -inc + r.nextDouble(-2.0, 2.0))
                if (r.nextInt(6) == 0) shot("${r.nextInt(i + 1)}", "${i + 1}", r.nextDouble(1.0, 10.0), r.nextDouble(0.0, 360.0), 0.0)
            }
            val info = SurveyInfo("r", angleUnit = if (round % 5 == 0) "grads" else "degrees", lengthUnit = if (round % 2 == 0) "feet" else "metres")
            val got = Backsights.checks(shots, info)
            val want = reference(shots, info)
            assertEquals(want.keys, got.keys, "round $round")
            for (k in want.keys) {
                val w = want.getValue(k); val g = got.getValue(k)
                assertEquals(w.foreFrom to w.foreTo, g.foreFrom to g.foreTo, "round $round shot $k")
                assertEquals(true, abs(w.inclinationOff - g.inclinationOff) < 1e-9)
            }
        }
    }
}
