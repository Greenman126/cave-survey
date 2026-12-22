package cavesurvey.core.survex

import cavesurvey.core.Lengths
import cavesurvey.core.store.RecordResult
import cavesurvey.core.ShotKind
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyLibrary
import cavesurvey.core.plot.SimpleTraverse
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * New surveys record in feet. Survex is told the tape is in feet, and its answers (which
 * cavern gives in metres) read back correctly. Surveys made in metres stay in metres.
 */
class FeetSurveyTest {
    private val exe = File(System.getProperty("cavern.exe") ?: "build/cavern-host/cavern")
    private val lib = File(System.getProperty("survex.lib") ?: "../survex/assets/survex")
    private fun needCavern() = assumeTrue(exe.canExecute(), "cavern not built for this computer: ${exe.path}")
    private fun cavern() = Cavern(exe, lib, Files.createTempDirectory("cavern-work").toFile())

    /** A square of 100 ft legs whose last leg is 102 ft, so the loop misses by 2 ft. */
    private fun recordLoop(s: SurveyFolder) {
        for ((from, to, d, az) in listOf(
            Quad("1", "2", 100.0, 0.0), Quad("2", "3", 100.0, 90.0),
            Quad("3", "4", 100.0, 180.0), Quad("4", "1", 102.0, 270.0),
        )) assertTrue(s.record(ShotKind.MANUAL, d, az, 0.0, from = from, to = to) is RecordResult.Saved)
    }

    private data class Quad(val from: String, val to: String, val d: Double, val az: Double)

    @Test
    fun aNewSurveyIsInFeetAndSurvexReadsItAsFeet() {
        needCavern()
        val library = SurveyLibrary(Files.createTempDirectory("lib").toFile())
        val s = library.create(SurveyInfo("Feet Cave", LocalDate.of(2026, 12, 22), lengthUnit = Lengths.NEW_SURVEY_UNIT))
        recordLoop(s)

        // Stored as typed, in feet, and survey.txt and survey.svx say so.
        assertTrue(File(s.folder, SurveyFolder.LOG).readText().contains("dist=100"), "shots.log keeps the feet as typed")
        assertTrue(File(s.folder, "survey.txt").readText().contains("length=feet"))
        val svx = File(s.folder, SurveyFolder.SVX).readText()
        assertTrue("*units tape feet" in svx, svx)

        // Reopened, it is still feet.
        val again = library.open(s.folder)
        assertEquals("feet", again.info.lengthUnit)
        assertEquals(100.0, again.shots.first().distance)

        // Real cavern: positions and loop figures come back in metres; shown in feet they match the tape.
        val r = cavern().process(again.info, again.shots)
        assertTrue(r.processed, r.log)
        assertTrue(r.errors.isEmpty(), r.log)
        val loop = r.loops.single()
        assertEquals(402.0, Lengths.fromMetres(loop.length, again.info.lengthUnit), 0.05, r.log)
        assertEquals(2.0, Lengths.fromMetres(loop.moved, again.info.lengthUnit), 0.05, r.log)
        assertEquals(0.5, loop.percent!!, 0.01)
        val one = r.stations["1"]!!
        val two = r.stations["2"]!!
        assertEquals(100.0, Lengths.fromMetres(two.y - one.y, "feet"), 1.0, "station 2 about 100 ft north of 1")

        // The lineplot's traverse agrees with cavern before adjustment, and the miss is 2 ft.
        val traverse = SimpleTraverse.layout(again.info, again.shots)
        val miss = traverse.misclosures.single()
        assertEquals(2.0, Lengths.fromMetres(miss.error.length, "feet"), 0.01)
        assertEquals(0.005, miss.relative, 0.0005)
        val layout = CavernLayout(r).layout(again.info, again.shots)
        assertEquals(CavernLayout.METHOD, layout.method)
        assertEquals(0.005, layout.misclosures.single().relative, 0.0005)
    }

    @Test
    fun aSurveyMadeInMetresStaysInMetres() {
        val dir = File(Files.createTempDirectory("old").toFile(), "test")
        val s = SurveyFolder.create(dir, SurveyInfo("test", LocalDate.of(2026, 12, 21), lengthUnit = "metres"))
        assertTrue(s.record(ShotKind.MANUAL, 3.48, 204.0, -21.5, from = "1", to = "2") is RecordResult.Saved)
        val logBefore = File(dir, SurveyFolder.LOG).readBytes()

        val again = SurveyFolder.open(dir)
        assertEquals("metres", again.info.lengthUnit)
        assertEquals(3.48, again.shots.single().distance)
        assertTrue("*units tape metres" in File(dir, SurveyFolder.SVX).readText())
        assertTrue(logBefore.contentEquals(File(dir, SurveyFolder.LOG).readBytes()), "opening never rewrites shots.log")
    }

    @Test
    fun aSurveyTxtThatNamesNoUnitIsMetres() {
        // The first version always wrote length=; a file without it is read as metres, never feet.
        val body = "# cave-survey survey.txt v1\nname=old\ndate=2026-12-20\n"
        val text = body + "crc=" + cavesurvey.core.LineCodec.crcHex(body.toByteArray()) + "\n"
        val info = SurveyInfo.parse(text.toByteArray())!!
        assertEquals("metres", info.lengthUnit)
    }

    @Test
    fun labelsAndLimitsFollowTheUnit() {
        assertEquals("ft", Lengths.short("feet"))
        assertEquals("m", Lengths.short("metres"))
        assertEquals(3.048, Lengths.toMetres(10.0, "feet"), 1e-9)
        assertEquals(10.0, Lengths.fromMetres(3.048, "feet"), 1e-9)
        assertEquals(1640.0, Lengths.longestShot("feet"))
        assertEquals(500.0, Lengths.longestShot("metres"))
    }
}
