package cavesurvey.core.store

import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.durable.Durable

class SurveyFolderTest {
    private fun newLibrary() = SurveyLibrary(Files.createTempDirectory("lib").toFile())
    private val info = SurveyInfo("Upper Series", LocalDate.parse("2026-12-21"), team = "Ana, Ben", declination = 15.2)

    @Test
    fun recordEditDeleteAndReopen() {
        val lib = newLibrary()
        val s = lib.create(info)
        assertEquals("Upper-Series", s.folder.name)
        assertIs<RecordResult.Saved>(s.record(ShotKind.MANUAL, 6.02, 188.7, -3.1, from = "4", to = "5"))
        assertIs<RecordResult.Saved>(s.record(ShotKind.MANUAL, 2.10, 90.0, 0.0, from = "5"))
        val third = s.record(ShotKind.MANUAL, 3.48, 204.0, -21.5, from = "5", to = "6") as RecordResult.Saved
        assertNull(s.edit(third.shot.id, mapOf("to" to "6a", "flags" to "dup", "comment" to "pit on left")))
        val first = s.shots.first()
        assertNull(s.delete(first.id))
        assertNull(s.restore(first.id))
        assertNull(s.delete(first.id))

        val again = lib.open(s.folder)
        assertTrue(again.check.isClean, again.check.problems.toString())
        assertEquals(s.shots, again.shots)
        val edited = again.shots.single { it.id == third.shot.id }
        assertEquals("6a", edited.to)
        assertEquals(setOf(ShotFlag.DUPLICATE), edited.flags)
        assertEquals("pit on left", edited.comment)
        assertTrue(again.shots.first().deleted)
        assertTrue(again.shots[1].isSplay)
        assertEquals(listOf(info.name), lib.list().map { it.name })
    }

    @Test
    fun theSvxCopyFollowsEverySave() {
        val s = newLibrary().create(info)
        s.record(ShotKind.MANUAL, 6.02, 188.7, -3.1, from = "4", to = "5")
        s.record(ShotKind.SCAN, 2.1, 90.0, 5.0, from = "5", to = "ignored")
        val svx = File(s.folder, SurveyFolder.SVX).readText()
        assertTrue("*begin Upper_Series" in svx, svx)
        assertTrue("*date 2026.12.21" in svx)
        assertTrue("*declination 15.2 degrees" in svx)
        assertTrue("4 5 6.02 188.7 -3.1" in svx, svx)
        assertTrue("*flags splay\n5 - 2.1 90 5\n*flags not splay" in svx, svx)
        assertTrue("*team \"Ben\"" in svx)
    }

    @Test
    fun aReadingSentTwiceIsStoredOnce() {
        val s = newLibrary().create(info)
        assertIs<RecordResult.Saved>(s.record(ShotKind.SHOT, 4.3, 231.4, -12.6, source = "bric4-1", index = 57))
        assertIs<RecordResult.Duplicate>(s.record(ShotKind.SHOT, 4.3, 231.4, -12.6, source = "bric4-1", index = 57))
        assertIs<RecordResult.Saved>(s.record(ShotKind.SHOT, 4.3, 231.4, -12.6, source = "bric4-2", index = 57))
        val again = SurveyFolder.open(s.folder)
        assertEquals(2, again.shots.size)
        assertIs<RecordResult.Duplicate>(again.record(ShotKind.SHOT, 4.3, 231.4, -12.6, source = "bric4-1", index = 57))
    }

    @Test
    fun aFailedSaveIsHeldAndRetried() {
        val s = newLibrary().create(info)
        s.record(ShotKind.MANUAL, 1.0, 0.0, 0.0, from = "1", to = "2")
        // Make shots.log impossible to write: move it aside and put a folder in its place.
        val log = File(s.folder, SurveyFolder.LOG)
        val aside = File(s.folder, "shots.log.aside")
        assertTrue(log.renameTo(aside)); assertTrue(log.mkdir())

        val r = s.record(ShotKind.MANUAL, 2.0, 0.0, 0.0, from = "2", to = "3")
        assertIs<RecordResult.Pending>(r)
        assertTrue(r.shot.unsaved)
        assertNotNull(s.edit(r.shot.id, mapOf("comment" to "held")))
        assertEquals(2, s.pendingCount)
        assertEquals(2, s.shots.size)
        assertEquals(2, s.retryPending())

        assertTrue(log.delete()); assertTrue(aside.renameTo(log))
        assertEquals(0, s.retryPending())
        val again = SurveyFolder.open(s.folder)
        assertEquals(listOf("2", "3"), again.shots.map { it.to })
        assertEquals("held", again.shots.last().comment)
        assertTrue(again.shots.none { it.unsaved })
    }

    @Test
    fun aDamagedSurveyTxtComesBackFromItsBackup() {
        val s = newLibrary().create(info)
        s.updateInfo(info.copy(team = "Ana, Ben, Cy"))
        val txt = File(s.folder, SurveyInfoFile.NAME)
        txt.writeText(txt.readText().replace("Cy", "Cx")) // checksum no longer matches
        val again = SurveyFolder.open(s.folder)
        assertEquals("Ana, Ben", again.info.team) // the newest good copy
        assertTrue(again.check.problems.single().startsWith("survey.txt is damaged; restored from backup"))
        assertNotNull(SurveyInfo.parse(txt.readBytes()), "survey.txt was not rewritten")
        assertTrue(SurveyFolder.open(s.folder).check.isClean)
    }

    @Test
    fun aMissingSurveyTxtWithNoBackupStillOpens() {
        val s = newLibrary().create(info)
        s.record(ShotKind.MANUAL, 1.0, 0.0, 0.0, from = "1", to = "2")
        File(s.folder, SurveyInfoFile.NAME).delete()
        File(s.folder, SurveyFolder.BACKUPS).deleteRecursively()
        val again = SurveyFolder.open(s.folder)
        assertEquals("Upper-Series", again.info.name)
        assertEquals(1, again.shots.size)
        assertEquals(1, again.check.problems.size)
    }

    @Test
    fun leftoverTemporaryFilesAreCleared() {
        val s = newLibrary().create(info)
        File(s.folder, "survey.svx${Durable.TMP_MARK}abc").writeText("half written")
        val again = SurveyFolder.open(s.folder)
        assertEquals(listOf("survey.svx${Durable.TMP_MARK}abc"), again.check.leftoverTempFiles)
        assertTrue(again.check.isClean)
    }

    @Test
    fun aDamagedLineIsReportedAndNewEntriesNeverReuseItsNumber() {
        val s = newLibrary().create(info)
        repeat(5) { s.record(ShotKind.MANUAL, 1.0 + it, 0.0, 0.0, from = "$it", to = "${it + 1}") }
        val log = File(s.folder, SurveyFolder.LOG)
        val lines = log.readLines().toMutableList()
        lines[5] = lines[5].replace("dist=", "dist=7") // the last reading, the highest number
        log.writeText(lines.joinToString("\n", postfix = "\n"))
        val again = SurveyFolder.open(s.folder)
        assertEquals(1, again.check.damagedLines.size)
        assertEquals(4, again.shots.size)
        val r = again.record(ShotKind.MANUAL, 9.0, 0.0, 0.0, from = "9", to = "10") as RecordResult.Saved
        assertTrue(r.shot.id > 5, "reused number ${r.shot.id}")
    }

    @Test
    fun backupZipHoldsTheSurveyButNotOlderBackups() {
        val s = newLibrary().create(info)
        s.record(ShotKind.MANUAL, 1.0, 0.0, 0.0, from = "1", to = "2")
        SurveyBackup.zip(s.folder)
        val zip = SurveyBackup.zip(s.folder, clock = java.time.Clock.offset(java.time.Clock.systemUTC(), java.time.Duration.ofSeconds(5)))
        val names = ZipFile(zip).use { z -> z.entries().toList().map { it.name }.sorted() }
        assertEquals(listOf("shots.log", "survey.svx", "survey.txt"), names)
    }

    @Test
    fun folderNamesAreSafe() {
        assertEquals("Upper-Series", SurveyLibrary.folderName("Upper Series"))
        assertEquals("a-b", SurveyLibrary.folderName("../a/b"))
        assertEquals("survey", SurveyLibrary.folderName("///"))
    }
}
