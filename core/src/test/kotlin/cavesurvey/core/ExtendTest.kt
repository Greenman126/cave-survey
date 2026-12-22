package cavesurvey.core

import cavesurvey.core.formats.CsvExport
import cavesurvey.core.Extend
import cavesurvey.core.plot.ExtendedProfile
import cavesurvey.core.ShotExtend
import cavesurvey.core.plot.SimpleTraverse
import cavesurvey.core.sketch.LegFrames
import cavesurvey.core.geom.P2
import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import cavesurvey.core.formats.SvxWriter

/** Which way legs run on the extended profile, and what the shot list shows for them. */
class ExtendTest {
    private var nextId = 1L
    private fun shot(from: String?, to: String?, d: Double, az: Double, inc: Double, extend: String? = null) =
        Shot(nextId++, Instant.EPOCH, ShotKind.MANUAL, from, to, d, az, inc, null, null, null, null,
            emptySet(), extend, false)

    private val info = SurveyInfo("Upper Passage", LocalDate.parse("2026-12-21"))

    private fun near(expected: Double, actual: Double, tol: Double = 1e-6) =
        assertTrue(abs(expected - actual) < tol, "expected $expected, got $actual")

    private fun profile(shots: List<Shot>) = ExtendedProfile.unfold(SimpleTraverse.layout(info, shots), shots)

    @Test
    fun legsWithNoExtendFollowThePassageBeforeThem() {
        val shots = listOf(
            shot("0", "1", 10.0, 0.0, 0.0),
            shot("1", "2", 10.0, 90.0, 0.0, extend = "left"),
            shot("2", "3", 10.0, 90.0, 0.0),
        )
        val p = profile(shots)
        near(0.0, p.stations["2"]!!.s)
        near(-10.0, p.stations["3"]!!.s)
        val dirs = ExtendedProfile.shotDirections(p, shots)
        assertEquals(ShotExtend(Extend.RIGHT, chosen = false), dirs[shots[0].id])
        assertEquals(ShotExtend(Extend.LEFT, chosen = true), dirs[shots[1].id])
        assertEquals(ShotExtend(Extend.LEFT, chosen = false), dirs[shots[2].id])
    }

    @Test
    fun extendIsSeenFromTheShotsOwnFromStation() {
        // Shot 2 was taken from 2 back to 1. "right" from 2 means 1 is right of 2, so 2 is left of 1.
        val shots = listOf(
            shot("0", "1", 10.0, 0.0, 0.0),
            shot("2", "1", 10.0, 270.0, 0.0, extend = "right"),
        )
        val p = profile(shots)
        near(0.0, p.stations["2"]!!.s)
        val dirs = ExtendedProfile.shotDirections(p, shots)
        assertEquals(ShotExtend(Extend.RIGHT, chosen = true), dirs[shots[1].id])
    }

    @Test
    fun verticalLegsStackAndThePassageCarriesOn() {
        val shots = listOf(
            shot("0", "1", 10.0, 0.0, 0.0, extend = "left"),
            shot("1", "2", 10.0, 0.0, -60.0, extend = "vertical"),
            shot("2", "3", 4.0, 0.0, 0.0),
        )
        val p = profile(shots)
        near(-10.0, p.stations["2"]!!.s)
        near(-14.0, p.stations["3"]!!.s)
        val dirs = ExtendedProfile.shotDirections(p, shots)
        assertEquals(Extend.VERTICAL, dirs[shots[1].id]!!.extend)
        assertEquals(Extend.LEFT, dirs[shots[2].id]!!.extend)
    }

    @Test
    fun theProfileStartsWhereTheShotsStartWhateverOrderSurvexListsStations() {
        val shots = listOf(shot("4", "5", 6.0, 190.0, 0.0), shot("5", "6", 3.0, 200.0, 0.0), shot("6", "2", 5.0, 10.0, 0.0))
        val l = SimpleTraverse.layout(info, shots)
        // Survex may list "2" first.
        val shuffled = l.copy(stations = l.stations.entries.sortedBy { it.key }.associate { it.key to it.value })
        val p = ExtendedProfile.unfold(shuffled, shots)
        near(0.0, p.stations["4"]!!.s)
        assertTrue(ExtendedProfile.shotDirections(p, shots).values.all { it.extend == Extend.RIGHT && !it.chosen })
    }

    @Test
    fun splaysHaveNoDirection() {
        val shots = listOf(shot("0", "1", 10.0, 0.0, 0.0), shot("1", null, 2.0, 90.0, 0.0))
        assertNull(ExtendedProfile.shotDirections(profile(shots), shots)[shots[1].id])
    }

    @Test
    fun aFlippedProfileLegKeepsTheRoofOnTop() {
        // A point 1 m above the middle of a leg stays above it when the leg is turned round.
        val right = LegFrames.profile(profile(listOf(shot("0", "1", 10.0, 0.0, 0.0))))
        val roof = P2(5.0, -1.0) // page y is down
        val anchors = right.anchor(roof)
        nextId = 1
        val left = LegFrames.profile(profile(listOf(shot("0", "1", 10.0, 0.0, 0.0, extend = "left"))))
        val moved = left.place(anchors)!!
        near(-5.0, moved.x)
        near(-1.0, moved.y)
    }

    @Test
    fun exportsCarryTheChosenDirection() {
        val shots = listOf(
            shot("0", "1", 10.0, 0.0, 0.0),
            shot("1", "2", 10.0, 90.0, 0.0, extend = "left"),
            shot("2", "3", 10.0, 90.0, 0.0, extend = "vertical"),
        )
        val svx = SvxWriter.write(info, shots)
        assertTrue("; *eleft Upper_Passage.1 Upper_Passage.2" in svx, svx)
        assertTrue("; vertical Upper_Passage.2 Upper_Passage.3" in svx, svx)
        // Cavern's own copy has none of it, so setting a direction doesn't rerun Survex.
        assertTrue("eleft" !in SvxWriter.build(info, shots, legsOnly = true).text)
        // No directions set, no block.
        nextId = 1
        assertTrue("extend" !in SvxWriter.write(info, listOf(shot("0", "1", 10.0, 0.0, 0.0))))

        val csv = CsvExport.write(info, shots).lines()
        val header = csv[0].split(',')
        val col = header.indexOf("Extend")
        assertTrue(col >= 0, csv[0])
        assertEquals(listOf("", "left", "vertical"), csv.drop(1).filter { it.isNotEmpty() }.map { it.split(',')[col] })
    }

    @Test
    fun oldSpellingsStillRead() {
        assertEquals(Extend.LEFT, Extend.parse("eleft"))
        assertEquals(Extend.RIGHT, Extend.parse(" R "))
        assertEquals(Extend.VERTICAL, Extend.parse("v"))
        assertNull(Extend.parse("ignore"))
        assertNull(Extend.parse(null))
    }
}
