package cavesurvey.core.export

import cavesurvey.core.LineCodec
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.RecordResult
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.store.SurveyLibrary
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The survey comment: kept in survey.txt over several lines, and written wherever an export has room. */
class SurveyCommentTest {
    private val note = "Pushed the upper passage past the squeeze.\n\nWet below station 6; bring a wetsuit."
    private val info = SurveyInfo("Upper Passage", LocalDate.of(2026, 12, 21), team = "Sam Ortiz",
        cave = "Spring Hollow Cave", comment = note)

    private fun survey(i: SurveyInfo): SurveyFolder {
        val s = SurveyLibrary(Files.createTempDirectory("note").toFile()).create(i)
        assertTrue(s.record(ShotKind.MANUAL, 10.0, 40.0, -5.0, from = "1", to = "2") is RecordResult.Saved)
        assertTrue(s.record(ShotKind.MANUAL, 12.0, 80.0, 3.0, from = "2", to = "3") is RecordResult.Saved)
        return s
    }

    @Test
    fun aCommentOverSeveralLinesIsKept() {
        val s = survey(info.copy(comment = ""))
        s.updateInfo(s.info.copy(comment = note))
        val again = SurveyFolder.open(s.folder)
        assertEquals(note, again.info.comment)
        assertEquals(2, again.shots.size, "shots untouched")
        assertEquals(listOf("Pushed the upper passage past the squeeze.", "Wet below station 6; bring a wetsuit."),
            again.info.commentLines())
        // survey.txt keeps one line per key: the line breaks are written as %0A.
        val txt = info.toText()
        assertEquals(1, txt.lines().count { it.startsWith("comment=") })
        assertTrue("%0A" in txt)
    }

    @Test
    fun anOlderSurveyOpensWithAnEmptyComment() {
        val body = "# cave-survey survey.txt v1\nname=Old\ndate=2026-12-20\nteam=Ana\nlength=feet\n" +
            "angles=degrees\ndeclination=\ninstrument=\n"
        val old = SurveyInfo.parse((body + "crc=" + LineCodec.crcHex(body.toByteArray()) + "\n").toByteArray())!!
        assertEquals("", old.comment)
        assertEquals(emptyList(), old.commentLines())
    }

    @Test
    fun exportsCarryTheComment() {
        val s = survey(info)
        val data = ExportFormat.entries.filter { !it.sketch }
        val files = SurveyExport.writeAll(s.folder, data, s.info, s.shots, "test")
        val f = data.zip(files).toMap()
        val svx = f.getValue(ExportFormat.SURVEX).readText()
        assertTrue("; Pushed the upper passage past the squeeze.\n; Wet below station 6; bring a wetsuit.\n" in svx, svx)
        val srv = f.getValue(ExportFormat.WALLS).readText()
        assertTrue("; Pushed the upper passage past the squeeze.\r\n; Wet below station 6; bring a wetsuit.\r\n" in srv, srv)
        val dat = f.getValue(ExportFormat.COMPASS).readText().split("\r\n")
        assertTrue(dat[2].contains("COMMENT:Pushed the upper passage past the squeeze. / Wet below"), dat[2])
        assertEquals("SURVEY TEAM:", dat[3], "the comment stays on its line")
        val sheet = String(f.getValue(ExportFormat.SHEET).readBytes(), Charsets.ISO_8859_1)
        assertTrue("(Comment: )" in sheet, "the sheet's comment label")
        assertTrue("squeeze." in sheet, "the sheet shows the comment")
        // The .svx file the app keeps beside the shots, which Survex reads, has it too.
        assertTrue("; Wet below station 6; bring a wetsuit.\n" in cavesurvey.core.formats.SvxWriter.write(s.info, s.shots, "test"))
    }

    @Test
    fun noCommentAddsNothing() {
        val s = survey(info.copy(comment = "  \n "))
        val data = ExportFormat.entries.filter { !it.sketch }
        val f = data.zip(SurveyExport.writeAll(s.folder, data, s.info, s.shots, "test")).toMap()
        assertFalse("Comment" in String(f.getValue(ExportFormat.SHEET).readBytes(), Charsets.ISO_8859_1))
        assertFalse(f.getValue(ExportFormat.WALLS).readText().contains(";  \r\n"))
    }
}
