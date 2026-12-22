package cavesurvey.core.backup

import cavesurvey.core.backup.CardBackup
import cavesurvey.core.backup.FileCardFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.store.SurveyInfoFile
import cavesurvey.core.store.SurveyLibrary

class ArchiveTest {
    private fun newLibrary() = SurveyLibrary(Files.createTempDirectory("lib").toFile())
    private val info = SurveyInfo("Upper Series", LocalDate.parse("2026-12-21"), team = "Ana", cave = "Big Cave")

    @Test
    fun archivingOnlyChangesSurveyTxtAndKeepsEverything() {
        val lib = newLibrary()
        val s = lib.create(info)
        s.record(ShotKind.MANUAL, 6.02, 188.7, -3.1, from = "4", to = "5")
        s.flushSvx()
        val log = File(s.folder, SurveyFolder.LOG).readBytes()
        val before = File(s.folder, SurveyInfoFile.NAME).readText()
        assertFalse("archived" in before, "an unarchived survey.txt has no archived key")

        lib.setArchived(s.folder, true)
        val entry = lib.list().single()
        assertTrue(entry.archived)
        assertEquals("Upper Series", entry.name)
        assertTrue(log.contentEquals(File(s.folder, SurveyFolder.LOG).readBytes()), "shots.log untouched")
        val again = lib.open(s.folder)
        assertTrue(again.check.isClean, again.check.problems.toString())
        assertEquals(1, again.shots.size)
        assertEquals(info.copy(archived = true), again.info)

        lib.setArchived(s.folder, false)
        assertFalse(lib.list().single().archived)
        assertEquals(before, File(s.folder, SurveyInfoFile.NAME).readText(), "unarchived survey.txt reads as before")
    }

    @Test
    fun archivedFlagSurvivesDetailEditsAndOlderFilesReadAsNotArchived() {
        val text = info.copy(archived = true).toText()
        assertEquals(true, SurveyInfo.parse(text.toByteArray())?.archived)
        assertEquals(false, SurveyInfo.parse(info.toText().toByteArray())?.archived)
        // A details edit is a copy, so it keeps the flag.
        val edited = SurveyInfo.parse(text.toByteArray())!!.copy(team = "Ana, Ben")
        assertEquals(true, SurveyInfo.parse(edited.toText().toByteArray())?.archived)
    }

    @Test
    fun onlyArchivedSurveysCanBeDeleted() {
        val lib = newLibrary()
        val keep = lib.create(info)
        val old = lib.create(info.copy(name = "Old trip"))
        old.record(ShotKind.MANUAL, 3.0, 10.0, 0.0, from = "1", to = "2")
        assertFailsWith<IOException> { lib.deleteArchived(old.folder) }
        assertTrue(old.folder.exists())

        lib.setArchived(old.folder, true)
        lib.deleteArchived(old.folder)
        assertFalse(old.folder.exists())
        assertEquals(listOf(keep.folder), lib.list().map { it.folder })
        assertTrue(lib.root.listFiles()!!.none { it.name.startsWith(".deleting-") }, "no hidden leftovers")
    }

    @Test
    fun aDeleteCutShortIsFinishedNextTimeAndNeverListed() {
        val lib = newLibrary()
        val a = lib.create(info.copy(name = "A"))
        val b = lib.create(info.copy(name = "B"))
        // As if the tablet died after the rename but before the files were removed.
        val leftover = File(lib.root, ".deleting-A-123")
        assertTrue(a.folder.renameTo(leftover))
        assertEquals(listOf("B"), lib.list().map { it.name })
        lib.setArchived(b.folder, true)
        lib.deleteArchived(b.folder)
        assertFalse(leftover.exists())
    }

    @Test
    fun cardBackupKeepsArchivedSurveysAndTheirFlag() {
        val lib = newLibrary()
        val s = lib.create(info)
        s.record(ShotKind.MANUAL, 6.02, 188.7, -3.1, from = "4", to = "5")
        lib.setArchived(s.folder, true)
        val cardRoot = Files.createTempDirectory("card").toFile()
        val backup = CardBackup(FileCardFolder(cardRoot))
        val results = backup.backupAll(lib.root)
        assertIs<CardBackup.Result.Done>(results.single())
        val onCard = backup.list(lib.list().map { it.folder }).single()
        assertEquals(s.folder, onCard.onTablet)

        // Restored, it comes back archived, as it was.
        val other = newLibrary()
        val restored = backup.restore(onCard.dir, other.root)
        assertTrue(other.list().single { it.folder == restored }.archived)

        // Unarchiving reaches the card on the next copy.
        lib.setArchived(s.folder, false)
        backup.backup(s.folder)
        val third = newLibrary()
        val back = backup.restore(onCard.dir, third.root)
        assertFalse(third.list().single { it.folder == back }.archived)
    }
}
