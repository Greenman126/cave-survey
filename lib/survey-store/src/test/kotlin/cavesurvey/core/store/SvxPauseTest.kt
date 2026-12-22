package cavesurvey.core.store

import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo

/**
 * With a pause set, survey.svx is rewritten once after a burst of changes instead of after
 * each one, while shots.log still gets every change at once.
 */
class SvxPauseTest {
    private fun survey(): SurveyFolder {
        val dir = File(Files.createTempDirectory("pause").toFile(), "Pause")
        return SurveyFolder.create(dir, SurveyInfo("Pause", LocalDate.of(2026, 12, 22)))
    }

    private fun svx(s: SurveyFolder) = File(s.folder, SurveyFolder.SVX).let { if (it.exists()) it.readText() else "" }
    private fun log(s: SurveyFolder) = File(s.folder, SurveyFolder.LOG).readText()

    private fun waitFor(ms: Long, done: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (done()) return true; Thread.sleep(20) }
        return done()
    }

    @Test
    fun aBurstGivesOneRewriteAfterThePause() {
        val s = survey()
        s.svxDelayMs = 400
        val before = svx(s)
        // A BRIC4 leg: three readings, then the first two get the to-station.
        val ids = (1..3).map { (s.record(ShotKind.SHOT, 4.2, 10.0, -3.0, from = "1") as RecordResult.Saved).shot.id }
        s.edit(ids[0], mapOf("to" to "2"))
        s.edit(ids[1], mapOf("to" to "2"))
        assertEquals(5, log(s).lines().count { it.contains(" reading ") || it.contains(" edit ") }, "the log has every change at once")
        assertEquals(before, svx(s), "survey.svx waits for the pause")
        assertTrue(waitFor(3_000) { "1 2 4.2 10 -3" in svx(s) }, svx(s))
        assertFalse(s.flushSvx(), "nothing left to write")
    }

    @Test
    fun flushWritesAtOnce() {
        val s = survey()
        s.svxDelayMs = 60_000
        s.record(ShotKind.MANUAL, 6.02, 188.7, -3.1, from = "4", to = "5")
        assertFalse("4 5 6.02" in svx(s))
        assertTrue(s.flushSvx())
        assertTrue("4 5 6.02 188.7 -3.1" in svx(s), svx(s))
    }

    @Test
    fun aSteadyStreamIsNeverTooFarBehind() {
        val s = survey()
        s.svxDelayMs = 300
        val start = System.currentTimeMillis()
        // A change every 100 ms keeps putting the pause off; the longest wait still applies.
        var n = 0
        while (System.currentTimeMillis() - start < SurveyFolder.SVX_LONGEST_WAIT_MS + 1_500) {
            s.record(ShotKind.SCAN, 1.0 + n * 0.001, 0.0, 0.0, from = "1")
            n++
            if (svx(s).lines().any { it.startsWith("1 - ") }) break
            Thread.sleep(100)
        }
        assertTrue(svx(s).lines().any { it.startsWith("1 - ") }, "survey.svx was written during the stream")
        assertTrue(System.currentTimeMillis() - start <= SurveyFolder.SVX_LONGEST_WAIT_MS + 1_500)
    }

    @Test
    fun aStaleCopyIsCaughtUpWhenOpened() {
        val s = survey()
        s.svxDelayMs = 60_000
        s.record(ShotKind.MANUAL, 6.02, 188.7, -3.1, from = "4", to = "5")
        // The app stopped before the pause ran out: survey.svx is behind shots.log.
        val again = SurveyFolder.open(s.folder)
        assertFalse("4 5 6.02" in svx(again), "opening alone reads only")
        assertTrue(again.refreshSvxIfStale())
        assertTrue("4 5 6.02 188.7 -3.1" in svx(again))
        assertFalse(again.refreshSvxIfStale(), "an up-to-date copy is left alone")
    }

    @Test
    fun withNoPauseEveryChangeIsWritten() {
        val s = survey()
        s.record(ShotKind.MANUAL, 6.02, 188.7, -3.1, from = "4", to = "5")
        assertTrue("4 5 6.02 188.7 -3.1" in svx(s))
    }
}
