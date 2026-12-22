package cavesurvey.core.store

import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import cavesurvey.core.SurveyInfo

/**
 * On Android 11 and later a reinstalled app can't open the files its earlier install made
 * (open fails with EACCES). Listing surveys used to throw in that case, which left the app
 * on its start-up spinner. Here an unreadable survey.txt is stood in for by a folder of
 * that name, which also fails to open, and works when the tests run as root.
 */
class UnreadableFolderTest {
    private fun root() = Files.createTempDirectory("lib").toFile()

    @Test
    fun listingKeepsGoingPastAFolderThatCantBeRead() {
        val root = root()
        val lib = SurveyLibrary(root)
        lib.create(SurveyInfo("good", LocalDate.parse("2026-12-21")))
        val bad = File(root, "sidrd").apply { mkdirs() }
        File(bad, SurveyInfoFile.NAME).mkdir()
        File(bad, SurveyFolder.LOG).writeText("# cave-survey shots.log v1\n")
        val before = snapshot(bad)

        val list = lib.list()

        assertEquals(setOf("good", "sidrd"), list.map { it.name }.toSet())
        assertNull(list.first { it.name == "good" }.problem)
        assertNotNull(list.first { it.name == "sidrd" }.problem)
        assertEquals(before, snapshot(bad), "listing must not change the unreadable folder")
    }

    @Test
    fun permissionErrorsGetAPlainReason() {
        val reason = SurveyLibrary.describe(FileNotFoundException("/x/survey.txt: open failed: EACCES (Permission denied)"))
        assertTrue("permission denied" in reason)
    }

    @Test
    fun aFileTheAppMayNotReadIsMarkedDenied() {
        val root = root()
        val lib = SurveyLibrary(root)
        val s = lib.create(SurveyInfo("old", LocalDate.parse("2026-12-21")))
        val info = File(s.folder, SurveyInfoFile.NAME)
        info.setReadable(false, false)
        try {
            org.junit.jupiter.api.Assumptions.assumeFalse(info.canRead(), "running as root: every file is readable")
            val e = lib.list().single()
            assertTrue(e.denied)
            assertNotNull(e.problem)
        } finally {
            info.setReadable(true, false)
        }
    }

    @Test
    fun foldersWithNoVisibleSurveyFilesAreFound() {
        val root = root()
        val lib = SurveyLibrary(root)
        lib.create(SurveyInfo("good", LocalDate.parse("2026-12-21")))
        File(root, "test").mkdirs()
        File(root, ".hidden").mkdirs()
        assertEquals(listOf("test"), lib.otherFolders().map { it.name })
    }

    private fun snapshot(dir: File) = dir.walkTopDown().map { it.relativeTo(dir).path + ":" + it.isFile + ":" + it.length() }.toList()
}
