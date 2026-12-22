package cavesurvey.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BacksightsTest {
    private var seq = 0L
    private fun shot(from: String, to: String?, d: Double, az: Double, inc: Double,
                     kind: ShotKind = ShotKind.SHOT, deleted: Boolean = false, flags: Set<ShotFlag> = emptySet()) =
        Shot(++seq, Instant.EPOCH, kind, from, to, d, az, inc, null, null, null, null, flags, null, deleted)

    private val metres = SurveyInfo("t")

    @Test
    fun aBric4BacksightNamedAsTheNextLegIsCaughtFromItsFirstReading() {
        val leg = List(3) { shot("2", "3", 6.02, 188.7, -3.1) }
        val firstBack = shot("3", null, 6.05, 8.2, 3.4)          // still a splay
        val back = List(2) { shot("3", "4", 6.0, 9.1, 2.9) }      // the app made it leg 3 to 4
        val found = Backsights.find(leg + firstBack + back, metres)
        assertEquals((listOf(firstBack) + back).map { it.id }.toSet(), found)
    }

    @Test
    fun aBacksightNamedTheOtherWayIsCaughtToo() {
        val leg = shot("2", "3", 10.0, 45.0, 10.0)
        val back = shot("3", "2", 10.1, 226.0, -9.0)
        assertEquals(setOf(back.id), Backsights.find(listOf(leg, back), metres))
    }

    @Test
    fun ordinaryShotsAreNotFlagged() {
        val shots = listOf(
            shot("1", "2", 5.0, 90.0, 0.0),
            shot("2", "3", 5.0, 95.0, 2.0),           // carries on the same way
            shot("3", null, 5.0, 285.0, -2.0),        // splay back, but 10° off
            shot("3", null, 2.0, 275.0, -2.0),        // splay back, much shorter
            shot("3", "4", 5.0, 270.0, -5.0, deleted = true),
            shot("5", "6", 5.0, 275.0, -2.0),         // not from the earlier leg's to-station
        )
        assertTrue(Backsights.find(shots, metres).isEmpty())
    }

    @Test
    fun onlyEarlierLegsCountAndExcludedOrDeletedLegsAreIgnored() {
        val laterBack = shot("3", "4", 5.0, 270.0, 0.0)
        val leg = shot("2", "3", 5.0, 90.0, 0.0)
        assertTrue(Backsights.find(listOf(laterBack, leg), metres).isEmpty())
        val excluded = shot("2", "3", 5.0, 90.0, 0.0, flags = setOf(ShotFlag.EXCLUDED))
        val gone = shot("2", "3", 5.0, 90.0, 0.0, deleted = true)
        val back = shot("3", "4", 5.0, 270.0, 0.0)
        assertTrue(Backsights.find(listOf(excluded, gone, back), metres).isEmpty())
    }

    @Test
    fun azimuthWrapsRoundNorthAndSteepShotsIgnoreIt() {
        assertTrue(Backsights.reverses(8.0, 2.0, 5.0, 8.0, 178.0, -5.0))
        assertTrue(Backsights.reverses(8.0, 358.0, 5.0, 8.0, 182.0, -5.0))
        assertFalse(Backsights.reverses(8.0, 10.0, 5.0, 8.0, 182.0, -5.0))
        // A pitch shot down then back up: azimuth barely matters.
        assertTrue(Backsights.reverses(12.0, 40.0, 88.0, 12.0, 300.0, -87.0))
        // Same direction is not a backsight.
        assertFalse(Backsights.reverses(8.0, 90.0, 0.0, 8.0, 90.0, 0.0))
    }

    @Test
    fun feetAndGradsSurveysUseTheirOwnUnits() {
        val feet = SurveyInfo("t", lengthUnit = "feet")
        val leg = shot("A1", "A2", 20.0, 120.0, -10.0)
        val back = shot("A2", "A3", 20.3, 300.5, 10.0)
        assertEquals(setOf(back.id), Backsights.find(listOf(leg, back), feet))
        val grads = SurveyInfo("t", angleUnit = "grads")
        val gLeg = shot("1", "2", 7.0, 100.0, 10.0)
        val gBack = shot("2", "3", 7.0, 300.0, -10.0)
        val gOff = shot("2", null, 7.0, 310.0, -10.0)   // 9° off
        assertEquals(setOf(gBack.id), Backsights.find(listOf(gLeg, gBack, gOff), grads))
    }
}
