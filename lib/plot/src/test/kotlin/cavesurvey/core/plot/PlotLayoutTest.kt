package cavesurvey.core.plot

import cavesurvey.core.plot.ExtendedProfile
import cavesurvey.core.plot.SimpleTraverse
import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo

class PlotLayoutTest {
    private var nextId = 1L
    private fun shot(
        from: String?, to: String?, d: Double, az: Double, inc: Double,
        deleted: Boolean = false, flags: Set<ShotFlag> = emptySet(), extend: String? = null,
    ) = Shot(nextId++, Instant.EPOCH, ShotKind.MANUAL, from, to, d, az, inc, null, null, null, null,
        flags, extend, deleted)

    private val info = SurveyInfo("t", LocalDate.parse("2026-12-21"))

    private fun near(expected: Double, actual: Double, tol: Double = 1e-6) =
        assertTrue(abs(expected - actual) < tol, "expected $expected, got $actual")

    @Test
    fun walksLegsFromTheFirstStation() {
        val l = SimpleTraverse.layout(info, listOf(
            shot("0", "1", 10.0, 90.0, 0.0),
            shot("1", "2", 5.0, 0.0, 0.0),
            shot("2", "3", 4.0, 0.0, -90.0),
        ))
        assertEquals("0", l.origin)
        near(10.0, l.stations["1"]!!.at.x); near(0.0, l.stations["1"]!!.at.y)
        near(10.0, l.stations["2"]!!.at.x); near(5.0, l.stations["2"]!!.at.y)
        near(-4.0, l.stations["3"]!!.at.z)
        near(19.0, l.totalLegLength)
        assertTrue(l.misclosures.isEmpty())
    }

    @Test
    fun theUsersFirstSurvey() {
        // The two legs in the screenshot from the phone: 0-1 25 m 6° +12°, 1-2 5 m 25° 0°.
        val l = SimpleTraverse.layout(info, listOf(shot("0", "1", 25.0, 6.0, 12.0), shot("1", "2", 5.0, 25.0, 0.0)))
        val p1 = l.stations["1"]!!.at
        near(25 * Math.cos(Math.toRadians(12.0)) * Math.sin(Math.toRadians(6.0)), p1.x)
        near(25 * Math.sin(Math.toRadians(12.0)), p1.z)
    }

    @Test
    fun backwardsLegsAndSplays() {
        val l = SimpleTraverse.layout(info, listOf(
            shot("0", "1", 10.0, 0.0, 0.0),
            shot("2", "1", 3.0, 270.0, 0.0), // shot back from 2 to 1, so 2 is east of 1
            shot("2", null, 1.0, 180.0, 0.0),
        ))
        near(3.0, l.stations["2"]!!.at.x); near(10.0, l.stations["2"]!!.at.y)
        assertEquals(1, l.splays.size)
        near(9.0, l.splays[0].end.y)
    }

    @Test
    fun deletedAndExcludedShotsAreLeftOut() {
        val l = SimpleTraverse.layout(info, listOf(
            shot("0", "1", 10.0, 0.0, 0.0),
            shot("1", "2", 99.0, 0.0, 0.0, deleted = true),
            shot("1", "3", 99.0, 0.0, 0.0, flags = setOf(ShotFlag.EXCLUDED)),
        ))
        assertEquals(setOf("0", "1"), l.stations.keys)
        assertEquals(1, l.legs.size)
    }

    @Test
    fun repeatedShotsAreAveraged() {
        val l = SimpleTraverse.layout(info, listOf(
            shot("0", "1", 10.0, 0.0, 0.0),
            shot("0", "1", 10.2, 0.0, 0.0),
            shot("1", "0", 9.8, 180.0, 0.0),
        ))
        near(10.0, l.stations["1"]!!.at.y, 1e-9)
        assertEquals(1, l.legs.size)
        assertEquals(3, l.legs[0].shotIds.size)
        assertTrue(l.misclosures.isEmpty())
    }

    @Test
    fun loopsReportTheirMiss() {
        val l = SimpleTraverse.layout(info, listOf(
            shot("0", "1", 10.0, 0.0, 0.0),
            shot("1", "2", 10.0, 90.0, 0.0),
            shot("2", "3", 10.0, 180.0, 0.0),
            shot("3", "0", 10.5, 270.0, 0.0),
        ))
        assertEquals(1, l.misclosures.size)
        val m = l.misclosures[0]
        near(0.5, m.error.length, 1e-6)
        near(40.5, m.loopLength, 1e-6)
        assertEquals(4, l.legs.size)
    }

    @Test
    fun unitsAndDeclinationFollowTheSurvey() {
        val feet = info.copy(lengthUnit = "feet", angleUnit = "grads", declination = 10.0)
        val l = SimpleTraverse.layout(feet, listOf(shot("0", "1", 100.0, 100.0, 0.0)))
        // 100 grads is 90°, plus 10° declination = 100° true; 100 ft = 30.48 m.
        val p = l.stations["1"]!!.at
        near(30.48 * Math.sin(Math.toRadians(100.0)), p.x)
        near(30.48 * Math.cos(Math.toRadians(100.0)), p.y)
    }

    @Test
    fun separatePiecesAreDrawnApartWithANote() {
        val l = SimpleTraverse.layout(info, listOf(
            shot("0", "1", 10.0, 90.0, 0.0),
            shot("A", "B", 5.0, 90.0, 0.0),
        ))
        near(20.0, l.stations["A"]!!.at.x)
        assertEquals(1, l.notes.size)
        assertTrue("A" in l.notes[0])
    }

    @Test
    fun emptyAndSplayOnlySurveysDoNotFail() {
        assertTrue(SimpleTraverse.layout(info, emptyList()).stations.isEmpty())
        val l = SimpleTraverse.layout(info, listOf(shot("0", null, 2.0, 0.0, 0.0), shot("0", null, 2.0, 90.0, 0.0)))
        assertEquals(setOf("0"), l.stations.keys)
        assertEquals(2, l.splays.size)
        val p = ExtendedProfile.unfold(l, emptyList())
        assertEquals(2, p.splays.size)
    }

    @Test
    fun profileUnrollsAndHonoursExtend() {
        val shots = listOf(
            shot("0", "1", 10.0, 0.0, 0.0),
            shot("1", "2", 10.0, 180.0, -30.0), // doubles back: still drawn to the right
            shot("2", "3", 5.0, 90.0, 0.0, extend = "left"),
        )
        val l = SimpleTraverse.layout(info, shots)
        val p = ExtendedProfile.unfold(l, shots)
        near(0.0, p.stations["0"]!!.s)
        near(10.0, p.stations["1"]!!.s)
        near(10.0 + 10 * Math.cos(Math.toRadians(30.0)), p.stations["2"]!!.s)
        near(-5.0, p.stations["2"]!!.z)
        near(p.stations["2"]!!.s - 5.0, p.stations["3"]!!.s)
    }

    @Test
    fun profileDrawsLoopClosersFromOneEnd() {
        val shots = listOf(
            shot("0", "1", 10.0, 0.0, 0.0),
            shot("1", "2", 10.0, 90.0, 0.0),
            shot("2", "0", 14.0, 225.0, 0.0),
        )
        val p = ExtendedProfile.unfold(SimpleTraverse.layout(info, shots), shots)
        assertEquals(3, p.legs.size)
        assertEquals(1, p.legs.count { it.closesLoop })
        assertEquals(3, p.stations.size)
    }

    @Test
    fun largeSurveyIsQuick() {
        val shots = ArrayList<Shot>()
        for (i in 0 until 5000) {
            shots += shot("$i", "${i + 1}", 3.0, (i * 7 % 360).toDouble(), -2.0)
            repeat(3) { shots += shot("${i + 1}", null, 1.5, it * 120.0, 0.0) }
        }
        val t0 = System.nanoTime()
        val l = SimpleTraverse.layout(info, shots)
        ExtendedProfile.unfold(l, shots)
        val ms = (System.nanoTime() - t0) / 1e6
        assertEquals(5001, l.stations.size)
        assertTrue(ms < 2000, "took $ms ms")
    }
}
