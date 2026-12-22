package cavesurvey.core

import cavesurvey.core.plot.ExtendedProfile
import cavesurvey.core.plot.ProjectedProfile
import cavesurvey.core.plot.Reach
import cavesurvey.core.plot.SimpleTraverse
import cavesurvey.core.plot.Turn
import cavesurvey.core.plot.Xyz
import cavesurvey.core.plot.bearingLabel
import cavesurvey.core.plot.compassPoint
import cavesurvey.core.sketch.ProjectedFacing
import cavesurvey.core.sketch.SketchPlacement
import cavesurvey.core.sketch.SketchView
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The turning view (3D line plot) and the projected profile built on it. */
class ProjectionTest {
    private var nextId = 1L
    private fun shot(from: String?, to: String?, d: Double, az: Double, inc: Double) =
        Shot(nextId++, Instant.EPOCH, ShotKind.MANUAL, from, to, d, az, inc, null, null, null, null, emptySet(), null, false)

    private val info = SurveyInfo("t", LocalDate.parse("2026-12-21"))

    private fun near(expected: Double, actual: Double, tol: Double = 1e-6) =
        assertTrue(abs(expected - actual) < tol, "expected $expected, got $actual")

    @Test
    fun lookingNorthLevelEastIsRightAndUpIsUp() {
        val t = Turn(0.0, 0.0)
        val s = t.see(Xyz(3.0, 5.0, 2.0))
        near(3.0, s.x); near(2.0, s.y); near(5.0, s.depth)
        near(90.0, t.rightBearing)
    }

    @Test
    fun lookingEastSouthIsOnTheRight() {
        val s = Turn(90.0, 0.0).see(Xyz(0.0, -4.0, 1.0)) // 4 m south
        near(4.0, s.x); near(1.0, s.y)
    }

    @Test
    fun lookingStraightDownNorthUpIsThePlan() {
        val t = Turn(0.0, 90.0)
        for (p in listOf(Xyz(3.0, 5.0, 2.0), Xyz(-7.0, 1.0, -30.0))) {
            val s = t.see(p)
            near(p.x, s.x); near(p.y, s.y)
            near(-p.z, s.depth) // higher is nearer the viewer above
        }
    }

    @Test
    fun turningKeepsLengths() {
        val a = Xyz(1.0, 2.0, 3.0); val b = Xyz(-4.0, 6.0, -1.5)
        for (facing in listOf(0.0, 33.0, 200.0)) for (tilt in listOf(-60.0, 0.0, 25.0, 90.0)) {
            val t = Turn(facing, tilt)
            val sa = t.see(a); val sb = t.see(b)
            val d = Math.sqrt((sa.x - sb.x).let { it * it } + (sa.y - sb.y).let { it * it } + (sa.depth - sb.depth).let { it * it })
            near((a - b).length, d, 1e-9)
        }
    }

    @Test
    fun aProjectedProfileKeepsLoopsClosedAndHeightsTrue() {
        // A square loop with a climb: the extended profile has to break it, the projection doesn't.
        val l = SimpleTraverse.layout(info, listOf(
            shot("0", "1", 10.0, 90.0, 0.0),
            shot("1", "2", 10.0, 0.0, 30.0),
            shot("2", "3", 10.0, 270.0, 0.0),
            shot("3", "0", 10.0, 180.0, -30.0),
        ))
        assertTrue(ExtendedProfile.unfold(l, emptyList()).legs.any { it.closesLoop })
        val p = ProjectedProfile.project(l, 0.0)
        assertTrue(p.legs.none { it.closesLoop })
        for ((name, st) in l.stations) {
            near(st.at.z, p.stations[name]!!.z)
            near(st.at.x, p.stations[name]!!.s) // facing north, east is to the right
        }
        // Each leg's ends are its stations' places.
        for (leg in p.legs) {
            near(p.stations[leg.from]!!.s, leg.start.s); near(p.stations[leg.to]!!.s, leg.end.s)
        }
        // Facing east, the passage running north shows its whole length; running east it shrinks to a point.
        val e = ProjectedProfile.project(l, 90.0)
        near(0.0, e.stations["1"]!!.s - e.stations["0"]!!.s)
        near(10 * Math.cos(Math.toRadians(30.0)), abs(e.stations["2"]!!.s - e.stations["1"]!!.s))
    }

    @Test
    fun theBestFacingSeesTheCaveBroadsideWithTheStartOnTheLeft() {
        // A passage heading east from station 0: look north (or south), with 0 on the left.
        val east = SimpleTraverse.layout(info, (0 until 6).map { shot("$it", "${it + 1}", 10.0, 85.0 + it * 2, -5.0) })
        assertEquals(0.0, nearest(ProjectedProfile.bestFacing(east), listOf(0.0, 180.0)))
        val f = ProjectedProfile.bestFacing(east)
        val p = ProjectedProfile.project(east, f)
        assertTrue(p.stations["0"]!!.s < p.stations["6"]!!.s, "start on the left facing $f")
        // Heading north-east: broadside is facing north-west or south-east.
        val ne = SimpleTraverse.layout(info, (0 until 5).map { shot("$it", "${it + 1}", 10.0, 45.0, 0.0) })
        val g = ProjectedProfile.bestFacing(ne)
        assertTrue(abs(g - 315.0) < 1.0 || abs(g - 135.0) < 1.0, "facing $g")
        val q = ProjectedProfile.project(ne, g)
        assertTrue(q.stations["0"]!!.s < q.stations["5"]!!.s)
        // The broadside profile is as long as the passage; any other bearing is shorter.
        val span = { facing: Double -> ProjectedProfile.project(ne, facing).stations.values.let { v -> v.maxOf { it.s } - v.minOf { it.s } } }
        near(50.0, span(g), 1e-6)
        assertTrue(span(g + 30) < span(g))
        // One station, or a straight shaft, has no spread to go by.
        assertEquals(0.0, ProjectedProfile.bestFacing(SimpleTraverse.layout(info, listOf(shot("0", "1", 20.0, 0.0, -90.0)))))
    }

    private fun nearest(v: Double, options: List<Double>) = options.minBy { abs(it - v) }.also {
        assertTrue(abs(it - v) < 3.0, "$v is not near $options")
    }.let { 0.0 }

    @Test
    fun reachIsTheSameAtEveryTurn() {
        val r = Reach.of(listOf(Xyz(0.0, 0.0, 0.0), Xyz(10.0, 0.0, -4.0), Xyz(10.0, 6.0, 2.0)))
        near(5.0, r.centre.x); near(3.0, r.centre.y); near(-1.0, r.centre.z)
        near(hypot(5.0, 3.0), r.horizontal)
        near(3.0, r.below); near(3.0, r.above)
        near(Math.sqrt(25.0 + 9 + 9), r.radius)
    }

    @Test
    fun bearingsAreWrittenTheSurveyorsWay() {
        assertEquals("045°", bearingLabel(45.0))
        assertEquals("000°", bearingLabel(359.8))
        assertEquals("270°", bearingLabel(-90.0))
        assertEquals("NE", compassPoint(45.0))
        assertEquals("N", compassPoint(355.0))
        assertEquals("WSW", compassPoint(250.0))
    }

    @Test
    fun theProjectedSketchFacesTheSavedBearing() {
        val folder = Files.createTempDirectory("projected").toFile()
        assertNull(ProjectedFacing.load(folder))
        ProjectedFacing.save(folder, 400.0)
        near(40.0, ProjectedFacing.load(folder)!!)
        ProjectedFacing.save(folder, 123.46)
        near(123.5, ProjectedFacing.load(folder)!!)

        val shots = listOf(shot("0", "1", 10.0, 90.0, 0.0), shot("1", "2", 10.0, 0.0, 20.0))
        val north = SketchPlacement.place(SketchView.PROJECTED, info, shots, null, facing = 0.0)
        val st = north.centreline.stations.toMap()
        near(10.0, st.getValue("1").x)                       // east is to the right
        near(-10 * Math.sin(Math.toRadians(20.0)), st.getValue("2").y) // up the page is up
        assertEquals(2, north.frames.frames.size)
        // Facing east the leg running east is end-on: no leg to tie strokes to there.
        val east = SketchPlacement.place(SketchView.PROJECTED, info, shots, null, facing = 90.0)
        assertEquals(1, east.frames.frames.size)
    }
}
