package cavesurvey.core.stats

import cavesurvey.core.durable.Durable
import cavesurvey.core.Lengths
import cavesurvey.core.store.RecordResult
import cavesurvey.core.ShotKind
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyLibrary
import cavesurvey.core.plot.Xyz
import cavesurvey.core.survex.Cavern
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.math.hypot
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SurveyStatsTest {
    private val exe = File(System.getProperty("cavern.exe") ?: "build/cavern-host/cavern")
    private val lib = File(System.getProperty("survex.lib") ?: "../survex/assets/survex")
    private fun needCavern() = assumeTrue(exe.canExecute(), "cavern not built for this computer: ${exe.path}")
    private fun cavern() = Cavern(exe, lib, Files.createTempDirectory("cavern-work").toFile())

    private fun survey(unit: String, name: String = "Stats Cave"): SurveyFolder =
        SurveyLibrary(Files.createTempDirectory("lib").toFile())
            .create(SurveyInfo(name, LocalDate.of(2026, 12, 22), lengthUnit = unit))

    private fun SurveyFolder.shot(from: String, to: String?, d: Double, az: Double, inc: Double): Long {
        val r = record(ShotKind.MANUAL, d, az, inc, from = from, to = to)
        assertTrue(r is RecordResult.Saved)
        return r.shot.id
    }

    /** Survex's own figure from its closing lines, in metres, e.g. "Vertical range = 12.29m". */
    private fun survexFigure(summary: List<String>, starts: String): Double {
        val line = summary.first { it.startsWith(starts) }
        return Regex("""=\s*([\d.]+)m""").find(line)!!.groupValues[1].toDouble()
    }

    /**
     * A loop down a slope, each leg shot three times the way a BRIC4 takes it, one leg shot back
     * the other way, splays, a duplicate leg and a surface leg.
     */
    private fun recordCave(s: SurveyFolder) {
        for (d in listOf(99.8, 100.0, 100.2)) s.shot("1", "2", d, 0.0, -10.0)
        s.shot("2", "1", 100.0, 180.0, 10.0) // backsight
        for (d in listOf(80.0, 80.0, 80.0)) s.shot("2", "3", d, 90.0, -30.0)
        s.shot("3", "4", 120.0, 200.0, 5.0)
        s.shot("4", "1", 70.0, 290.0, 20.0)
        s.shot("3", "5", 50.0, 90.0, -60.0)
        s.shot("3", null, 5.0, 0.0, 0.0)
        s.shot("3", null, 6.0, 180.0, 0.0)
        s.shot("5", null, 3.0, 0.0, 80.0)
        val dup = s.shot("5", "6", 40.0, 90.0, 0.0)
        assertTrue(s.edit(dup, mapOf("flags" to "dup")) == null)
        val surf = s.shot("1", "7", 25.0, 0.0, 0.0)
        assertTrue(s.edit(surf, mapOf("flags" to "surf")) == null)
        val gone = s.shot("5", "8", 999.0, 0.0, 0.0)
        assertTrue(s.delete(gone) == null)
    }

    @Test
    fun eachLegCountsOnceAndSplaysDuplicatesAndSurfaceAreLeftOut() {
        val s = survey(Lengths.FEET)
        recordCave(s)
        val st = SurveyStats.of(s.info, s.shots)
        assertEquals(5, st.legs)
        val feet = 100.0 + 80.0 + 120.0 + 70.0 + 50.0
        assertEquals(feet, Lengths.fromMetres(st.length, "feet"), 1e-9)
        assertEquals(1, st.duplicateLegs)
        assertEquals(40.0, Lengths.fromMetres(st.duplicateLength, "feet"), 1e-9)
        assertEquals(1, st.surfaceLegs)
        assertEquals(25.0, Lengths.fromMetres(st.surfaceLength, "feet"), 1e-9)
        assertEquals(12, st.legReadings)
        assertEquals(3, st.splays)
        assertEquals(7, st.stations)
        assertEquals("3", st.longestLeg!!.from)
        assertEquals(1, st.loops)
        val plan = 100 * Math.cos(Math.toRadians(10.0)) + 80 * Math.cos(Math.toRadians(30.0)) +
            120 * Math.cos(Math.toRadians(5.0)) + 70 * Math.cos(Math.toRadians(20.0)) + 50 * Math.cos(Math.toRadians(60.0))
        assertEquals(plan, Lengths.fromMetres(st.planLength, "feet"), 1e-6)
        assertEquals(StatsFormat.length(st.length, "feet"), "420 ft")
        // Without Survex the lineplot gives the positions.
        assertEquals(SurveyStats.Source.LINEPLOT, st.positionsFrom)
        assertEquals("5", st.lowest!!.station)
    }

    @Test
    fun heightsAndExtentsMatchSurvexOwnFigures() {
        needCavern()
        val s = survey(Lengths.FEET)
        recordCave(s)
        val r = cavern().process(s.info, s.shots)
        assertTrue(r.processed, r.log)
        val st = SurveyStats.of(s.info, s.shots, r)
        assertEquals(SurveyStats.Source.SURVEX, st.positionsFrom)
        assertEquals("1", st.start)
        assertEquals(survexFigure(r.summary, "Vertical range"), st.verticalRange!!, 0.006, r.summary.joinToString("\n"))
        assertEquals(survexFigure(r.summary, "North-South range"), st.northSouth!!, 0.006)
        assertEquals(survexFigure(r.summary, "East-West range"), st.eastWest!!, 0.006)
        // Survex's line names the lowest station too.
        assertTrue(r.summary.first { it.startsWith("Vertical range") }.contains("to ${st.lowest!!.station} at"))
        // The repeat readings make Survex list tiny loops of their own; only the real loop is reported.
        assertEquals(1, st.loops)
        val worst = assertNotNull(st.worstLoop)
        assertTrue(worst.stations.distinct().size >= 3, worst.toString())
        // Shot list changed since Survex ran: the old answer isn't used.
        s.shot("5", "9", 10.0, 0.0, -90.0)
        assertEquals(SurveyStats.Source.LINEPLOT, SurveyStats.of(s.info, s.shots, r).positionsFrom)
    }

    @Test
    fun lengthMatchesSurvexTotalWhenEachLegIsShotOnce() {
        needCavern()
        for (unit in listOf(Lengths.FEET, Lengths.METRES)) {
            val s = survey(unit)
            s.shot("a", "b", 12.3, 10.0, -5.0)
            s.shot("b", "c", 7.25, 100.0, 40.0)
            s.shot("c", "d", 20.0, 200.0, -85.0)
            s.shot("d", "a", 15.5, 300.0, 10.0)
            s.shot("c", null, 2.0, 0.0, 0.0)
            val r = cavern().process(s.info, s.shots)
            assertTrue(r.processed, r.log)
            val st = SurveyStats.of(s.info, s.shots, r)
            assertEquals(survexFigure(r.summary, "Total length of survey legs"), st.length, 0.006, unit)
            assertEquals(survexFigure(r.summary, "Total plan length"), st.planLength, 0.006, unit)
            assertEquals(survexFigure(r.summary, "Total vertical length"), st.verticalLength, 0.006, unit)
        }
    }

    @Test
    fun aBric4BacksightNamedAsTheNextLegAddsNoLength() {
        val s = survey(Lengths.METRES)
        s.shot("6", "7", 2.95, 247.2, -6.0)
        val before = SurveyStats.of(s.info, s.shots)
        // Shot back along 6 to 7, but named 7 to 8 as the BRIC4 names it, three readings.
        repeat(3) { s.shot("7", "8", 2.96, 71.1, 6.2) }
        val after = SurveyStats.of(s.info, s.shots)
        assertEquals(1, after.legs)
        assertEquals(before.length, after.length, 0.01)
        assertEquals(4, after.legReadings)
        // A real next leg still counts.
        s.shot("7", "9", 4.0, 120.0, 0.0)
        assertEquals(before.length + 4.0, SurveyStats.of(s.info, s.shots).length, 0.01)
    }

    @Test
    fun anEmptySurveyHasNoFigures() {
        val s = survey(Lengths.METRES)
        val st = SurveyStats.of(s.info, s.shots)
        assertEquals(0, st.legs)
        assertEquals(0.0, st.length)
        assertNull(st.verticalRange)
        assertNull(st.positionsFrom)
        assertNull(st.horizontalExtent)
    }

    @Test
    fun widestPairIsFoundOnTheHull() {
        val rnd = Random(7)
        repeat(50) {
            val pts = (0 until rnd.nextInt(2, 60)).associate {
                "s$it" to Xyz(rnd.nextDouble(-100.0, 100.0), rnd.nextDouble(-100.0, 100.0), 0.0)
            }
            var best = 0.0
            for (a in pts.values) for (b in pts.values) best = maxOf(best, hypot(a.x - b.x, a.y - b.y))
            assertEquals(best, SurveyStats.widest(pts)!!.distance, 1e-9)
        }
        // Points in a line.
        val line = (0..5).associate { "p$it" to Xyz(it * 2.0, it * 1.0, 0.0) }
        val w = SurveyStats.widest(line)!!
        assertEquals(hypot(10.0, 5.0), w.distance, 1e-9)
    }

    @Test
    fun readingAFolderChangesNothing() {
        val s = survey(Lengths.FEET)
        s.shot("1", "2", 10.0, 0.0, 0.0)
        val leftover = File(s.folder, "shots.log" + Durable.TMP_MARK + "x")
        leftover.writeText("left by a write in progress")
        val before = s.folder.walkTopDown().filter { it.isFile }.associate { it.path to it.readBytes().toList() }
        val (info, shots) = SurveyStats.readFolder(s.folder)!!
        assertEquals("Stats Cave", info.name)
        assertEquals(1, shots.size)
        val after = s.folder.walkTopDown().filter { it.isFile }.associate { it.path to it.readBytes().toList() }
        assertEquals(before, after)
    }

    @Test
    fun totalsAcrossFeetAndMetres() {
        val a = survey(Lengths.FEET, "A").apply { shot("1", "2", 100.0, 0.0, -90.0) }
        val b = survey(Lengths.METRES, "B").apply { shot("1", "2", 10.0, 0.0, 0.0) }
        val sa = SurveyStats.of(a.info, a.shots)
        val sb = SurveyStats.of(b.info, b.shots)
        val t = StatsTotals.of(listOf(sa, sb))
        assertEquals(30.48 + 10.0, t.length, 1e-9)
        assertEquals(Lengths.FEET, t.mainUnit)
        assertEquals("A", t.deepest!!.name)
        assertEquals("A", t.longest!!.name)
        assertEquals("133 ft", StatsFormat.length(t.length, "feet"))
        assertEquals("40.5 m", StatsFormat.length(t.length, "metres"))
    }

    @Test
    fun formatting() {
        assertEquals("1,234 ft", StatsFormat.length(Lengths.toMetres(1234.4, "feet"), "feet"))
        assertEquals("−41.0 ft", StatsFormat.height(Lengths.toMetres(-41.0, "feet"), "feet"))
        assertEquals("+3.2 m", StatsFormat.height(3.2, "metres"))
        assertEquals("0.0 m", StatsFormat.height(0.01, "metres"))
        assertEquals("1.4%", StatsFormat.percent(1.42))
    }
}
