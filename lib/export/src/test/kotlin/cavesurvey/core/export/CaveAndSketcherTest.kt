package cavesurvey.core.export

import cavesurvey.core.LineCodec
import cavesurvey.core.store.RecordResult
import cavesurvey.core.ShotKind
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyLibrary
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The survey's cave and sketcher: kept in survey.txt, and written wherever an export has room. */
class CaveAndSketcherTest {
    private val exe = File(System.getProperty("cavern.exe") ?: "build/cavern-host/cavern")
    private val lib = File(System.getProperty("survex.lib") ?: "../survex/assets/survex")

    private fun survey(info: SurveyInfo): SurveyFolder {
        val s = SurveyLibrary(Files.createTempDirectory("cave").toFile()).create(info)
        assertTrue(s.record(ShotKind.MANUAL, 10.0, 40.0, -5.0, from = "1", to = "2") is RecordResult.Saved)
        assertTrue(s.record(ShotKind.MANUAL, 12.0, 80.0, 3.0, from = "2", to = "3") is RecordResult.Saved)
        assertTrue(s.record(ShotKind.SCAN, 2.0, 170.0, 0.0, from = "2") is RecordResult.Saved)
        return s
    }

    private val filled = SurveyInfo("Upper Passage", LocalDate.of(2026, 12, 21), team = "Sam Ortiz, Lee Park",
        lengthUnit = "feet", cave = "Spring Hollow Cave", sketcher = "Lee Park")

    @Test
    fun aSurveyTxtFromBeforeHasNoCaveOrSketcher() {
        // Exactly what the app wrote before these fields: every key but cave and sketcher.
        val body = "# cave-survey survey.txt v1\nname=Old\ndate=2026-12-20\nteam=Ana\nlength=feet\n" +
            "angles=degrees\ndeclination=\ninstrument=\ncomment=\n"
        val info = SurveyInfo.parse((body + "crc=" + LineCodec.crcHex(body.toByteArray()) + "\n").toByteArray())!!
        assertEquals("", info.cave)
        assertEquals("", info.sketcher)
        assertEquals("Ana", info.team)
        assertEquals(emptyList(), info.caveAndSketcher())
    }

    @Test
    fun caveAndSketcherAreKeptAndCanBeAddedLater() {
        val s = survey(filled.copy(cave = "", sketcher = ""))
        s.updateInfo(s.info.copy(cave = "Spring Hollow Cave", sketcher = "Lee Park"))
        val again = SurveyFolder.open(s.folder)
        assertEquals("Spring Hollow Cave", again.info.cave)
        assertEquals("Lee Park", again.info.sketcher)
        assertEquals(3, again.shots.size, "shots untouched")
        assertEquals(filled, SurveyInfo.parse(filled.toText().toByteArray()))
    }

    @Test
    fun exportsNameTheCaveAndSketcher() {
        val s = survey(filled)
        val data = ExportFormat.entries.filter { !it.sketch }
        val files = SurveyExport.writeAll(s.folder, data, s.info, s.shots, "test")
        val f = data.zip(files).toMap()
        val svx = f.getValue(ExportFormat.SURVEX).readText()
        assertTrue("; Cave: Spring Hollow Cave\n" in svx, svx)
        assertTrue("*team \"Sam Ortiz\"\n" in svx, svx)
        assertTrue("*team \"Lee Park\" pictures\n" in svx, "the sketcher's Survex role is pictures:\n$svx")
        val srv = f.getValue(ExportFormat.WALLS).readText()
        assertTrue("; Cave: Spring Hollow Cave\r\n" in srv, srv)
        assertTrue("; Sketcher: Lee Park\r\n" in srv, srv)
        val dat = f.getValue(ExportFormat.COMPASS).readText().split("\r\n")
        assertEquals("Spring Hollow Cave", dat[0], "a Compass file starts with the cave's name")
        assertTrue(dat[2].contains("COMMENT:Sketcher: Lee Park"), dat[2])
        assertEquals("Sam Ortiz, Lee Park", dat[4])
        val sheet = String(f.getValue(ExportFormat.SHEET).readBytes(), Charsets.ISO_8859_1)
        assertTrue("(Spring Hollow Cave)" in sheet, "the sheet's Cave line")
        assertTrue("(Lee Park)" in sheet, "the sheet's Sketcher line")
        if (exe.canExecute()) assertEquals(0, cavern(f.getValue(ExportFormat.SURVEX)), "cavern reads the .svx")
    }

    @Test
    fun aSketcherNotOnTheTeamGetsTheirOwnTeamLine() {
        val svx = SvxWriterText(filled.copy(sketcher = "Kim"))
        assertTrue("*team \"Lee Park\"\n" in svx && "*team \"Kim\" pictures\n" in svx, svx)
        if (exe.canExecute()) {
            val file = Files.createTempFile("kim", ".svx").toFile().apply { writeText(svx) }
            assertEquals(0, cavern(file))
        }
    }

    @Test
    fun surveysWithoutThemStillExportWithBlanks() {
        val s = survey(filled.copy(cave = "", sketcher = ""))
        val data = ExportFormat.entries.filter { !it.sketch }
        val files = SurveyExport.writeAll(s.folder, data, s.info, s.shots, "test")
        val f = data.zip(files).toMap()
        assertFalse("Cave:" in f.getValue(ExportFormat.SURVEX).readText())
        assertFalse("pictures" in f.getValue(ExportFormat.SURVEX).readText())
        assertFalse("Sketcher" in f.getValue(ExportFormat.WALLS).readText())
        // Compass needs a cave name on its first line; the survey's name stands in.
        assertEquals("Upper Passage", f.getValue(ExportFormat.COMPASS).readText().split("\r\n")[0])
        assertTrue(f.getValue(ExportFormat.SHEET).length() > 1000)
    }

    private fun SvxWriterText(info: SurveyInfo) = cavesurvey.core.formats.SvxWriter.write(info, survey(info).shots, "test")

    private fun cavern(svx: File): Int {
        assumeTrue(exe.canExecute())
        val work = Files.createTempDirectory("cavern-out").toFile()
        val input = svx.copyTo(File(work, "survey.svx"))
        val p = ProcessBuilder(exe.path, input.name).directory(work).redirectErrorStream(true)
        p.environment()["SURVEXLIB"] = lib.absolutePath
        val proc = p.start()
        val log = proc.inputStream.bufferedReader().readText()
        assertTrue(proc.waitFor(60, TimeUnit.SECONDS))
        assertFalse(log.contains("warning", ignoreCase = true), log)
        return proc.exitValue()
    }
}
