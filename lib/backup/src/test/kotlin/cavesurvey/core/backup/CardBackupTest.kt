package cavesurvey.core.backup

import cavesurvey.core.store.RecordResult
import cavesurvey.core.ShotKind
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyLibrary
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CardBackupTest {
    private fun tmp(name: String) = Files.createTempDirectory(name).toFile()
    private val info = SurveyInfo("Upper Passage", LocalDate.parse("2026-12-21"), team = "Ana, Ben")

    private fun shot(s: SurveyFolder, n: Int) =
        assertIs<RecordResult.Saved>(s.record(ShotKind.MANUAL, 3.0 + n, 10.0 * n, -2.0, from = "$n", to = "${n + 1}"))

    private fun done(r: CardBackup.Result) = assertIs<CardBackup.Result.Done>(r, r.toString())

    @Test
    fun copiesTheSurveyAndAfterThatOnlyWhatChanged() {
        val lib = SurveyLibrary(tmp("tablet"))
        val s = lib.create(info)
        shot(s, 1); shot(s, 2)
        val card = FileCardFolder(tmp("card"))
        val backup = CardBackup(card)

        val first = done(backup.backup(s.folder))
        assertEquals("Upper-Passage", first.dir)
        val onCard = File(card.root, "Upper-Passage")
        for (name in listOf("shots.log", "survey.txt", "survey.svx")) {
            assertContentEquals(File(s.folder, name).readBytes(), File(onCard, name).readBytes(), name)
        }
        assertTrue(File(onCard, CardBackup.MANIFEST).isFile)
        assertFalse(File(onCard, "backups").exists(), "the tablet's backups folder stays on the tablet")

        card.ops.clear()
        assertEquals(0, done(backup.backup(s.folder)).files, "nothing changed, nothing written")
        assertTrue(card.ops.isEmpty(), card.ops.toString())

        shot(s, 3)
        val third = done(backup.backup(s.folder))
        assertEquals(2, third.files, "shots.log and survey.svx changed")
        assertContentEquals(File(s.folder, "shots.log").readBytes(), File(onCard, "shots.log").readBytes())
        assertTrue(card.root.walkTopDown().none { it.name.endsWith(CardBackup.NEW) })
    }

    @Test
    fun sketchFilesInTheirFolderGoToo() {
        val s = SurveyLibrary(tmp("tablet")).create(info)
        File(s.folder, "sketches").mkdirs()
        File(s.folder, "sketches/plan-1.log").writeText("stroke 1\n")
        File(s.folder, "sketches/plan-1.svg").writeText("<svg/>")
        File(s.folder, "sketches/plan-1.svg.tmp-abc").writeText("half written")
        val card = FileCardFolder(tmp("card"))
        done(CardBackup(card).backup(s.folder))
        assertEquals("stroke 1\n", File(card.root, "Upper-Passage/sketches/plan-1.log").readText())
        assertEquals("<svg/>", File(card.root, "Upper-Passage/sketches/plan-1.svg").readText())
        assertFalse(File(card.root, "Upper-Passage/sketches/plan-1.svg.tmp-abc").exists())
    }

    @Test
    fun anotherSurveyWithTheSameNameNeverOverwritesAnOldTrip() {
        val card = FileCardFolder(tmp("card"))
        val old = SurveyLibrary(tmp("old-tablet")).create(info)
        shot(old, 1); shot(old, 2)
        done(CardBackup(card).backup(old.folder))
        val oldLog = File(card.root, "Upper-Passage/shots.log").readBytes()

        // A new tablet with the same card: a new survey that happens to have the same name.
        val fresh = SurveyLibrary(tmp("new-tablet")).create(info)
        shot(fresh, 7)
        val r = done(CardBackup(card).backup(fresh.folder))
        assertEquals("Upper-Passage-2", r.dir)
        assertContentEquals(oldLog, File(card.root, "Upper-Passage/shots.log").readBytes())
        assertContentEquals(File(fresh.folder, "shots.log").readBytes(), File(card.root, "Upper-Passage-2/shots.log").readBytes())

        // Two empty surveys with the same name are told apart by their dates.
        val emptyA = SurveyLibrary(tmp("a")).create(SurveyInfo("Dig", LocalDate.parse("2026-01-01")))
        val emptyB = SurveyLibrary(tmp("b")).create(SurveyInfo("Dig", LocalDate.parse("2026-02-01")))
        assertEquals("Dig", done(CardBackup(card).backup(emptyA.folder)).dir)
        assertEquals("Dig-2", done(CardBackup(card).backup(emptyB.folder)).dir)
        assertEquals("Dig", done(CardBackup(card).backup(emptyA.folder)).dir, "and each finds its own again")
    }

    @Test
    fun aSurveyRestoredOntoANewTabletCarriesOnInItsOwnCardFolder() {
        val card = FileCardFolder(tmp("card"))
        val s = SurveyLibrary(tmp("dead-tablet")).create(info)
        shot(s, 1); shot(s, 2); shot(s, 3)
        File(s.folder, "sketches").mkdirs()
        File(s.folder, "sketches/plan-1.svg").writeText("<svg>plan</svg>")
        done(CardBackup(card).backup(s.folder))

        val newRoot = tmp("new-tablet")
        val backup = CardBackup(card)
        val listed = backup.list().single()
        assertEquals("Upper Passage", listed.name)
        assertEquals(3, listed.readings)
        assertNull(listed.onTablet)

        val restored = backup.restore(listed.dir, newRoot)
        assertEquals("Upper-Passage", restored.name)
        val reopened = SurveyLibrary(newRoot).open(restored)
        assertTrue(reopened.check.isClean, reopened.check.problems.toString())
        assertEquals(s.shots, reopened.shots)
        assertEquals("<svg>plan</svg>", File(restored, "sketches/plan-1.svg").readText())
        assertFalse(File(newRoot, ".restoring").exists())
        assertEquals(restored, backup.list(listOf(restored)).single().onTablet)

        // Restoring again never replaces the folder that is there.
        assertEquals("Upper-Passage-2", backup.restore(listed.dir, newRoot).name)

        // Carrying on: the next shots go to the same card folder, not a new one.
        shot(reopened, 4)
        assertEquals("Upper-Passage", done(CardBackup(card).backup(restored)).dir)
        assertEquals(listOf("Upper-Passage"), card.root.list()!!.filter { !it.startsWith(".") })
    }

    @Test
    fun aMissingCardPausesAndCatchesUpWhenItIsBack() {
        val s = SurveyLibrary(tmp("tablet")).create(info)
        shot(s, 1)
        val card = FileCardFolder(tmp("card"))
        val backup = CardBackup(card)
        done(backup.backup(s.folder))
        val before = File(s.folder, "shots.log").readBytes()

        card.present = false
        shot(s, 2)
        val r = assertIs<CardBackup.Result.Failed>(backup.backup(s.folder))
        assertEquals(CardTrouble.MISSING, r.problem.trouble)
        assertEquals(2, s.shots.size, "the survey on the tablet carries on as normal")
        assertTrue(File(s.folder, "shots.log").length() > before.size)

        card.present = true
        done(backup.backup(s.folder))
        assertContentEquals(File(s.folder, "shots.log").readBytes(), File(card.root, "Upper-Passage/shots.log").readBytes())
    }

    @Test
    fun aFullCardKeepsTheLastGoodCopy() {
        val s = SurveyLibrary(tmp("tablet")).create(info)
        shot(s, 1)
        val card = FileCardFolder(tmp("card"))
        val backup = CardBackup(card)
        done(backup.backup(s.folder))
        val good = File(card.root, "Upper-Passage/shots.log").readBytes()

        // A card that says how much room it has: the backup stops before writing.
        card.capacity = card.root.walkTopDown().filter { it.isFile }.sumOf { it.length() } + 100
        repeat(5) { shot(s, it + 2) }
        val r1 = assertIs<CardBackup.Result.Failed>(backup.backup(s.folder))
        assertEquals(CardTrouble.FULL, r1.problem.trouble)

        // A card that doesn't say: the write itself fails part-way.
        card.reportsSpace = false
        val r2 = assertIs<CardBackup.Result.Failed>(backup.backup(s.folder))
        assertEquals(CardTrouble.FULL, r2.problem.trouble, r2.problem.detail)
        assertContentEquals(good, File(card.root, "Upper-Passage/shots.log").readBytes(), "the last good copy is untouched")
        assertTrue(card.root.walkTopDown().none { it.name.endsWith(CardBackup.NEW) }, "no half copy left behind")

        card.capacity = null
        done(backup.backup(s.folder))
        assertContentEquals(File(s.folder, "shots.log").readBytes(), File(card.root, "Upper-Passage/shots.log").readBytes())
    }

    @Test
    fun aSwapCutShortStillLeavesOneWholeCopy() {
        val s = SurveyLibrary(tmp("tablet")).create(info)
        shot(s, 1)
        val card = FileCardFolder(tmp("card"))
        done(CardBackup(card).backup(s.folder))
        shot(s, 2)
        // The tablet dies between deleting the old copy and renaming the new one.
        card.failNext = { op, path -> op == "rename" && path.endsWith("shots.log.new") }
        assertIs<CardBackup.Result.Failed>(CardBackup(card).backup(s.folder))
        val dir = File(card.root, "Upper-Passage")
        assertFalse(File(dir, "shots.log").exists())
        assertContentEquals(File(s.folder, "shots.log").readBytes(), File(dir, "shots.log.new").readBytes())

        // The card's copy can still be listed and restored from the .new file...
        val newRoot = tmp("new-tablet")
        val listed = CardBackup(card).list().single()
        assertEquals(2, listed.readings)
        val restored = CardBackup(card).restore(listed.dir, newRoot)
        assertEquals(2, SurveyLibrary(newRoot).open(restored).shots.size)

        // ...and the next backup finishes the swap rather than throwing that copy away.
        shot(s, 3)
        done(CardBackup(card).backup(s.folder))
        assertContentEquals(File(s.folder, "shots.log").readBytes(), File(dir, "shots.log").readBytes())
        assertFalse(File(dir, "shots.log.new").exists())
    }

    @Test
    fun backupAllCopiesEverySurvey() {
        val lib = SurveyLibrary(tmp("tablet"))
        val a = lib.create(info); shot(a, 1)
        val b = lib.create(SurveyInfo("Lower Series", LocalDate.parse("2026-12-20"))); shot(b, 1)
        val card = FileCardFolder(tmp("card"))
        val results = CardBackup(card).backupAll(lib.root)
        assertEquals(2, results.size)
        results.forEach { done(it) }
        assertEquals(setOf("Upper-Passage", "Lower-Series"), card.root.list()!!.toSet())
    }

    /**
     * Writes fail at random points over many rounds (a card pulled or a tablet dying mid-copy).
     * After every round the card must still hold one whole shots.log that the tablet's starts
     * with, and the tablet's survey must be exactly as it was.
     */
    @Test
    fun randomFailuresNeverLeaveTheCardWithoutAWholeCopy() {
        val rnd = Random(20261222)
        val s = SurveyLibrary(tmp("tablet")).create(info)
        val card = FileCardFolder(tmp("card"))
        var backup = CardBackup(card)
        shot(s, 0)
        done(backup.backup(s.folder))
        val dir = File(card.root, "Upper-Passage")
        for (round in 1..300) {
            repeat(rnd.nextInt(1, 4)) { shot(s, round) }
            if (rnd.nextInt(4) == 0) backup = CardBackup(card)   // the app restarted
            val failAt = rnd.nextInt(0, 12)
            var count = 0
            card.failNext = { op, _ -> op in setOf("create", "delete", "rename") && count++ == failAt }
            val local = File(s.folder, "shots.log").readBytes()
            backup.backup(s.folder)
            card.failNext = null
            val copy = File(dir, "shots.log").takeIf { it.exists() } ?: File(dir, "shots.log.new")
            assertTrue(copy.exists(), "round $round: no copy of shots.log on the card")
            val bytes = copy.readBytes()
            assertTrue(bytes.size <= local.size && local.copyOf(bytes.size).contentEquals(bytes),
                "round $round: the card's shots.log is not an earlier state of the tablet's")
            assertTrue(bytes.size > 40, "round $round: the card's copy lost its shots")
        }
        backup = CardBackup(card)
        done(backup.backup(s.folder))
        assertContentEquals(File(s.folder, "shots.log").readBytes(), File(dir, "shots.log").readBytes())
        assertEquals(listOf("Upper-Passage"), card.root.list()!!.toList(), "never a second folder for the same survey")
        val reopened = SurveyLibrary(tmp("restore")).let { lib -> lib.open(backup.restore("Upper-Passage", lib.root)) }
        assertNotNull(reopened)
        assertEquals(s.shots, reopened.shots)
    }
}
