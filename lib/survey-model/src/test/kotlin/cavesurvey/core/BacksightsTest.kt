package cavesurvey.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BacksightsTest {
    private var seq = 0L
    private fun shot(from: String, to: String?, d: Double, az: Double, inc: Double,
                     kind: ShotKind = ShotKind.SHOT, deleted: Boolean = false, flags: Set<ShotFlag> = emptySet()) =
        Shot(++seq, Instant.EPOCH, kind, from, to, d, az, inc, null, null, null, null, flags, null, deleted)

    private val metres = SurveyInfo("t")

    @Test
    fun aNamedBacksightWithin2DegreesAgrees() {
        val fore = shot("2", "3", 10.0, 45.0, 10.0)
        val back = shot("3", "2", 10.1, 226.9, -11.5)
        val c = Backsights.checks(listOf(fore, back), metres)[back.id]!!
        assertEquals(1.9, c.azimuthOff!!, 1e-9)
        assertEquals(-1.5, c.inclinationOff, 1e-9)
        assertTrue(c.agrees)
        assertTrue(Backsights.disagreeing(listOf(fore, back), metres).isEmpty())
    }

    @Test
    fun aNamedBacksightMoreThan2DegreesOffDisagreesHoweverFarOff() {
        val fore = shot("2", "3", 10.0, 45.0, 10.0)
        val azOff = shot("3", "2", 10.0, 227.5, -10.0)
        val incOff = shot("3", "2", 10.0, 225.0, -7.5)
        val wayOff = shot("3", "2", 10.0, 260.0, -10.0)
        assertEquals(setOf(azOff.id, incOff.id, wayOff.id),
            Backsights.disagreeing(listOf(fore, azOff, incOff, wayOff), metres))
    }

    @Test
    fun aBric4BacksightNamedAsTheNextLegIsJudgedAgainstTheLegItPointsAlong() {
        val fore = List(3) { shot("2", "3", 6.02, 188.7 + it * 0.2, -3.1) }
        val good = List(3) { shot("3", "4", 6.0, 9.4, 3.0) }
        val all = fore + good
        assertEquals(good.map { it.id }.toSet(), Backsights.checks(all, metres).keys)
        assertTrue(Backsights.disagreeing(all, metres).isEmpty())
        val bad = List(3) { shot("3", "4", 6.0, 13.0, 3.0) }       // about 4° off
        assertEquals(bad.map { it.id }.toSet(), Backsights.disagreeing(fore + bad, metres))
    }

    @Test
    fun ordinaryShotsAreNotBacksights() {
        val shots = listOf(
            shot("1", "2", 5.0, 90.0, 0.0),
            shot("2", "3", 5.0, 95.0, 2.0),           // carries on the same way
            shot("3", "4", 5.0, 295.0, -2.0),         // turns back, but 20° off
            shot("4", null, 5.0, 115.0, 2.0),         // a splay is never judged
            shot("4", "5", 1.0, 115.0, 2.0),          // back along 3 to 4 but far shorter
            shot("4", "6", 5.0, 115.0, 2.0, deleted = true),
            shot("7", "8", 5.0, 275.0, -2.0),         // not from the earlier leg's to-station
        )
        assertTrue(Backsights.checks(shots, metres).isEmpty())
    }

    @Test
    fun onlyEarlierShotsCountAndExcludedOrDeletedShotsAreIgnored() {
        val laterBack = shot("3", "4", 5.0, 270.0, 0.0)   // taken before the leg it would reverse
        val leg = shot("2", "3", 5.0, 90.0, 0.0)
        assertTrue(Backsights.checks(listOf(laterBack, leg), metres).isEmpty())
        val excluded = shot("2", "3", 5.0, 90.0, 0.0, flags = setOf(ShotFlag.EXCLUDED))
        val gone = shot("2", "3", 5.0, 90.0, 0.0, deleted = true)
        val back = shot("3", "2", 5.0, 280.0, 0.0)
        assertTrue(Backsights.checks(listOf(excluded, gone, back), metres).isEmpty())
    }

    @Test
    fun azimuthWrapsRoundNorthAndSteepLegsJudgeOnlyInclination() {
        val fore = shot("1", "2", 8.0, 179.0, -5.0)
        val back = shot("2", "1", 8.0, 0.5, 5.0)
        assertEquals(1.5, Backsights.checks(listOf(fore, back), metres)[back.id]!!.azimuthOff!!, 1e-9)
        val pitch = shot("5", "6", 12.0, 40.0, -88.0)
        val up = shot("6", "5", 12.0, 300.0, 87.0)
        val c = Backsights.checks(listOf(pitch, up), metres)[up.id]!!
        assertNull(c.azimuthOff)
        assertTrue(c.agrees)
    }

    @Test
    fun foresightIsTheMeanOfItsShots() {
        val fore = listOf(shot("1", "2", 8.0, 359.0, 0.0), shot("1", "2", 8.0, 1.0, 0.0))
        val back = shot("2", "1", 8.0, 181.8, 0.0)
        assertEquals(1.8, Backsights.checks(fore + back, metres)[back.id]!!.azimuthOff!!, 1e-6)
    }

    @Test
    fun gradsSurveysAreJudgedInDegrees() {
        val grads = SurveyInfo("t", angleUnit = "grads")
        val fore = shot("1", "2", 7.0, 100.0, 10.0)
        val ok = shot("2", "1", 7.0, 302.0, -10.0)      // 1.8° off
        val off = shot("2", "1", 7.0, 303.0, -10.0)     // 2.7° off
        assertEquals(setOf(off.id), Backsights.disagreeing(listOf(fore, ok, off), grads))
    }

    @Test
    fun aLegRowIsJudgedOnTheAverageOfItsShots() {
        val fore = shot("1", "2", 8.0, 90.0, 0.0)
        val backs = listOf(shot("2", "1", 8.0, 271.9, 0.0), shot("2", "1", 8.0, 272.1, 0.0), shot("2", "1", 8.0, 271.9, 0.0))
        val checks = Backsights.checks(listOf(fore) + backs, metres)
        assertEquals(true, Backsights.agree(backs.map { checks[it.id]!! }))
        assertNull(Backsights.agree(emptyList()))
    }
}
