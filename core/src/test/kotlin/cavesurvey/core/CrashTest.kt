package cavesurvey.core

import java.io.BufferedReader
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Kill-the-app tests. A separate program stands in for the app: it records readings (or
 * rewrites survey.txt) as fast as it can and prints ACK only after each save returns, which
 * is the moment the app would tell the instrument the reading arrived. This test kills it
 * with SIGKILL at random moments, starts it again, and checks that nothing acknowledged was
 * lost, nothing was stored twice and every file still opens cleanly.
 *
 * SIGKILL is the same as Android ending the app or the app crashing. A power cut, which can
 * also lose data the disk had not finished writing, is covered by the cut-file tests in
 * [ShotLogTest].
 */
class CrashTest {
    private val rounds = (System.getProperty("crash.rounds") ?: "40").toInt()

    @Test
    fun killingTheAppWhileRecordingNeverLosesAnAcknowledgedReading() {
        val folder = Files.createTempDirectory("crash").toFile()
        SurveyFolder.create(File(folder, "s"), SurveyInfo("Crash test", LocalDate.parse("2026-12-21")))
        val dir = File(folder, "s")
        val rnd = Random(2026)
        var lastAcked = 0L
        var totalAcks = 0
        repeat(rounds) { round ->
            // Like a DistoX that never got its acknowledgement, resend the last three readings.
            val start = maxOf(1L, lastAcked - 2)
            val acks = runAndKill(listOf("record", dir.path, start.toString()), rnd.nextLong(20, 400))
            for (line in acks) {
                if (line.startsWith("ACK ")) {
                    val i = line.removePrefix("ACK ").toLong()
                    lastAcked = maxOf(lastAcked, i)
                    totalAcks++
                }
            }
            val s = SurveyFolder.open(dir)
            assertTrue(s.check.isClean, "round $round: ${s.check.problems}")
            val stored = s.shots.map { it.index!! }
            assertEquals(stored.size, stored.toSet().size, "round $round: a reading was stored twice")
            assertEquals((1L..stored.size).toList(), stored, "round $round: readings missing or out of order")
            assertTrue(stored.size >= lastAcked, "round $round: acknowledged $lastAcked but only ${stored.size} stored")
            val svx = File(dir, SurveyFolder.SVX).readText()
            assertTrue(svx.trimEnd().endsWith("*end Crash_test"), "round $round: survey.svx is incomplete")
        }
        println("$rounds kills, $totalAcks acknowledged readings, $lastAcked distinct, none lost")
        assertTrue(lastAcked > rounds, "the writer hardly ran; the test proved little")
    }

    @Test
    fun killingTheAppWhileItRewritesSurveyTxtLeavesAGoodCopy() {
        val folder = Files.createTempDirectory("crashinfo").toFile()
        val dir = File(folder, "s")
        SurveyFolder.create(dir, SurveyInfo("Info test", LocalDate.parse("2026-12-21"), comment = "0"))
        val rnd = Random(7)
        var lastAcked = 0
        repeat(maxOf(10, rounds / 2)) { round ->
            val out = runAndKill(listOf("info", dir.path, (lastAcked + 1).toString()), rnd.nextLong(20, 300))
            out.filter { it.startsWith("ACK ") }.forEach { lastAcked = maxOf(lastAcked, it.removePrefix("ACK ").toInt()) }
            val loaded = SurveyInfoFile(dir).read()
            assertNull(loaded.problem, "round $round: ${loaded.problem}")
            val n = loaded.info!!.comment.toInt()
            assertTrue(n >= lastAcked, "round $round: survey.txt went back from $lastAcked to $n")
            val leftovers = dir.walkTopDown().filter { Durable.TMP_MARK in it.name }.count()
            // A temporary file may be left by the kill; opening the survey clears it.
            SurveyFolder.open(dir).also { assertTrue(it.check.isClean, it.check.problems.toString()) }
            assertEquals(0, dir.walkTopDown().count { Durable.TMP_MARK in it.name }, "leftovers: $leftovers")
        }
        assertTrue(lastAcked > 10, "the writer hardly ran")
    }

    /** Starts the stand-in app, waits for its first ACK, lets it run [ms] more, then kills it. */
    private fun runAndKill(args: List<String>, ms: Long): List<String> {
        val javaBin = File(System.getProperty("java.home"), "bin/java").path
        val cmd = listOf(javaBin, "-cp", System.getProperty("java.class.path"), CrashHarness::class.java.name) + args
        val p = ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val lines = java.util.Collections.synchronizedList(ArrayList<String>())
        val firstAck = java.util.concurrent.CountDownLatch(1)
        val reader = Thread {
            val br: BufferedReader = p.inputStream.bufferedReader()
            while (true) {
                val l = br.readLine() ?: break
                lines += l
                if (l.startsWith("ACK")) firstAck.countDown()
            }
        }.apply { isDaemon = true; start() }
        assertTrue(firstAck.await(30, TimeUnit.SECONDS), "the stand-in app never saved anything")
        Thread.sleep(ms)
        p.destroyForcibly()                 // SIGKILL: no clean-up code runs
        assertNotNull(p.waitFor(10, TimeUnit.SECONDS))
        reader.join(5_000)
        return lines.toList()
    }
}

/** The stand-in app that [CrashTest] kills. */
object CrashHarness {
    @JvmStatic
    fun main(args: Array<String>) {
        val dir = File(args[1])
        var i = args[2].toLong()
        val out = System.out
        when (args[0]) {
            "record" -> {
                val s = SurveyFolder.open(dir)
                while (true) {
                    val r = s.record(ShotKind.SHOT, 1.0 + (i % 50) / 10.0, (i * 7 % 360).toDouble(), -5.0,
                        from = "$i", to = "${i + 1}", source = "bric4-test", index = i)
                    when (r) {
                        is RecordResult.Saved, is RecordResult.Duplicate -> { out.println("ACK $i"); out.flush() }
                        is RecordResult.Pending -> { System.err.println("pending: ${r.error}"); return }
                    }
                    if (i % 7 == 0L && r is RecordResult.Saved) s.edit(r.shot.id, mapOf("comment" to "edited $i"))
                    i++
                }
            }
            "info" -> {
                val f = SurveyInfoFile(dir)
                val base = f.read().info!!
                while (true) {
                    f.write(base.copy(comment = i.toString()))
                    out.println("ACK $i"); out.flush()
                    i++
                }
            }
        }
    }
}
