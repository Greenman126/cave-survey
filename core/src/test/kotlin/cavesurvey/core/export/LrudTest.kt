package cavesurvey.core.export

import cavesurvey.core.Lrud
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.SurveyLibrary
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Passage sizes at stations: typed in, kept in shots.log, estimated from splays, and exported. */
class LrudTest {
    private fun survey(unit: String = "feet"): SurveyFolder =
        SurveyLibrary(Files.createTempDirectory("lrud").toFile())
            .create(SurveyInfo("Lrud", LocalDate.of(2026, 12, 22), lengthUnit = unit))

    private fun SurveyFolder.splay(at: String, d: Double, az: Double, inc: Double) =
        record(ShotKind.SCAN, d, ((az % 360) + 360) % 360, inc, from = at)

    @Test
    fun typedSizesAreKeptInTheLogAndClearedSidesGoBackToTheSplays() {
        val s = survey()
        s.record(ShotKind.MANUAL, 20.0, 90.0, 0.0, from = "A1", to = "A2")
        assertNull(s.setLrud("A2", Lrud(3.5, null, 6.0, 1.25)))
        // Typing the same again writes nothing new.
        val lines = File(s.folder, SurveyFolder.LOG).readLines().size
        assertNull(s.setLrud("A2", Lrud(3.5, null, 6.0, 1.25)))
        assertEquals(lines, File(s.folder, SurveyFolder.LOG).readLines().size)
        assertTrue(File(s.folder, SurveyFolder.LOG).readText().contains(" lrud station=A2 l=3.5 r= u=6 d=1.25 "))

        val again = SurveyFolder.open(s.folder)
        assertTrue(again.check.isClean, again.check.problems.toString())
        assertEquals(Lrud(3.5, null, 6.0, 1.25), again.typedLruds["A2"])
        assertEquals(1, again.shots.size)

        // Clearing every side forgets the station's typed size.
        again.setLrud("A2", Lrud.NONE)
        assertNull(SurveyFolder.open(s.folder).typedLruds["A2"])
    }

    @Test
    fun aStraightPassageMeasuresSquareToTheLegs() {
        val s = survey()
        s.record(ShotKind.MANUAL, 20.0, 30.0, -3.0, from = "A1", to = "A2")
        s.record(ShotKind.MANUAL, 20.0, 30.0, 2.0, from = "A2", to = "A3")
        // A flat wall 4 ft to the left and 6 ft to the right: every splay to it measures the same across.
        for (off in listOf(-30.0, 0.0, 25.0)) s.splay("A2", 4.0 / cos(Math.toRadians(off)), 30.0 - 90 + off, 0.0)
        for (off in listOf(-20.0, 10.0)) s.splay("A2", 6.0 / cos(Math.toRadians(off)), 30.0 + 90 + off, 0.0)
        s.splay("A2", 5.0, 30.0, 85.0)
        s.splay("A2", 2.0, 210.0, -80.0)
        // Shots along the passage count for no side.
        s.splay("A2", 30.0, 30.0, 0.0)
        s.splay("A2", 25.0, 210.0, 5.0)
        val data = ExportData(s.info, s.shots)
        val l = assertNotNull(data.estimated["A2"])
        assertEquals(4.0, l.left!!, 0.01)
        assertEquals(6.0, l.right!!, 0.01)
        assertEquals(5.0 * sin(Math.toRadians(85.0)), l.up!!, 0.01)
        assertEquals(2.0 * sin(Math.toRadians(80.0)), l.down!!, 0.01)
        assertEquals(30.0, data.facing.getValue("A2"), 0.01)
    }

    @Test
    fun atABendTheWallsAreSquareToTheBisector() {
        val s = survey()
        // North, then east: the passage turns right, so it faces north-east at A2.
        s.record(ShotKind.MANUAL, 20.0, 0.0, 0.0, from = "A1", to = "A2")
        // Shot backwards from A3, as a surveyor sometimes does: still the leg out of A2.
        s.record(ShotKind.MANUAL, 20.0, 270.0, 0.0, from = "A3", to = "A2")
        s.splay("A2", 3.0, 315.0, 0.0)
        s.splay("A2", 5.0, 135.0, 0.0)
        val data = ExportData(s.info, s.shots)
        assertEquals(45.0, data.facing.getValue("A2"), 0.01)
        val l = data.estimated.getValue("A2")
        assertEquals(3.0, l.left!!, 0.01)
        assertEquals(5.0, l.right!!, 0.01)
        assertNull(l.up)
        assertNull(l.down)
        // The end of the line faces the way it was walked in.
        assertEquals(90.0, data.facing.getValue("A3"), 0.01)
    }

    @Test
    fun oneOddSplayDoesNotThrowOffASideWithSeveralSplays() {
        val s = survey()
        s.record(ShotKind.MANUAL, 20.0, 0.0, 0.0, from = "A1", to = "A2")
        s.splay("A2", 2.0, 90.0, 0.0)
        s.splay("A2", 2.1, 95.0, 2.0)
        s.splay("A2", 1.9, 85.0, -3.0)
        // Straight into a side passage.
        s.splay("A2", 18.0, 91.0, 0.0)
        val l = ExportData(s.info, s.shots).estimated.getValue("A2")
        assertEquals(2.0, l.right!!, 0.15)
        assertNull(l.left)
    }

    @Test
    fun typedSidesWinAndUntypedSidesComeFromTheSplays() {
        val s = survey()
        s.record(ShotKind.MANUAL, 20.0, 0.0, 0.0, from = "A1", to = "A2")
        s.splay("A2", 3.0, 270.0, 0.0)
        s.splay("A2", 4.0, 90.0, 0.0)
        s.setLrud("A2", Lrud(null, 6.5, 8.0, null))
        s.setLrud("A1", Lrud(1.0, 2.0, 3.0, 4.0))
        val data = ExportData(s.info, s.shots, s.typedLruds)
        assertEquals(Lrud(3.0, 6.5, 8.0, null), data.lrud["A2"])
        assertEquals(Lrud(1.0, 2.0, 3.0, 4.0), data.lrud["A1"])
        // No splays and nothing typed: no LRUD at all.
        val bare = survey()
        bare.record(ShotKind.MANUAL, 20.0, 0.0, 0.0, from = "A1", to = "A2")
        assertTrue(ExportData(bare.info, bare.shots).lrud.isEmpty())
    }

    @Test
    fun wallsAndCompassCarryTheLrudOfEveryStationIncludingTheLast() {
        val s = survey()
        s.record(ShotKind.MANUAL, 20.0, 0.0, 0.0, from = "A1", to = "A2")
        s.record(ShotKind.MANUAL, 15.0, 90.0, 0.0, from = "A2", to = "A3")
        s.setLrud("A1", Lrud(1.0, 2.0, 3.0, 4.0))
        s.setLrud("A2", Lrud(5.0, null, null, null))
        s.splay("A3", 2.5, 0.0, 0.0)
        val data = ExportData(s.info, s.shots, s.typedLruds)

        val srv = WallsExport.write(data, "t")
        assertTrue(srv.lines().any { it == "A1\t<1.0,2.0,3.0,4.0,0.0>" }, srv)
        assertTrue(srv.lines().any { it == "A2\t<5.0,--,--,--,45.0>" }, srv)
        // At A3 the passage faces east, so a splay north is to the left.
        assertTrue(srv.lines().any { it == "A3\t<2.5,--,--,--,90.0>" }, srv)

        val dat = CompassExport.write(data, "t").lines()
        // Left, up, down, right on the leg leaving each station.
        val a1 = dat.first { it.trim().startsWith("A1 ") }.trim().split(Regex("\\s+"))
        assertEquals(listOf("1.00", "3.00", "4.00", "2.00"), a1.subList(5, 9))
        // A3 is left by no leg, so it gets a zero-length shot to itself.
        val a3 = dat.first { it.trim().startsWith("A3 ") }.trim().split(Regex("\\s+"))
        assertEquals(listOf("A3", "A3", "0.00", "0.00", "0.00", "2.50", "-9.90", "-9.90", "-9.90"), a3.subList(0, 9))
    }
}
