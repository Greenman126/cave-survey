package cavesurvey.core.instrument

import cavesurvey.core.SurveyFolder
import cavesurvey.core.SurveyInfo
import java.io.BufferedReader
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Kill-the-app test with a BRIC4. A separate program stands in for the app with a simulated
 * BRIC4 connected: the instrument keeps taking shots (some lost on the way), and the app saves
 * them. The test kills the program at random moments. The instrument's memory outlives each
 * kill, as a real BRIC4's does, so the next start catches up from it.
 *
 * Checked after every kill: the survey opens cleanly, no reading is stored twice, and every
 * reading the app said was saved is there. At the end, after one last catch-up, every shot
 * the instrument ever took is in the survey exactly once.
 *
 * The stand-in writes each shot number to a file before the instrument takes it, and the test
 * counts the shots taken from that file. Lines printed just before a kill can fail to reach
 * the test, which once made a shot the app had rightly saved look as if it was never taken.
 */
class Bric4CrashTest {
    private val rounds = maxOf(10, (System.getProperty("crash.rounds") ?: "40").toInt() / 2)

    @Test
    fun killingTheAppWithABric4ConnectedNeverLosesAShot() {
        val dir = Files.createTempDirectory("bric4crash").toFile().resolve("s")
        SurveyFolder.create(dir, SurveyInfo("BRIC4 crash test", LocalDate.parse("2026-12-22")))
        val rnd = Random(2412)
        var took = 0L
        val saved = HashSet<Long>()
        repeat(rounds) { round ->
            val out = run(listOf("live", dir.path, took.toString(), rnd.nextLong().toString()), killAfter = rnd.nextLong(30, 400))
            for (l in out) {
                if (l.startsWith("TOOK ")) took = maxOf(took, l.removePrefix("TOOK ").toLong())
                if (l.startsWith("SAVED ")) saved += l.removePrefix("SAVED ").toLong()
            }
            val tookFile = File(dir.parentFile, Bric4CrashHarness.TOOK_FILE)
            if (tookFile.exists()) tookFile.readLines().mapNotNull { it.trim().toLongOrNull() }.maxOrNull()?.let { took = maxOf(took, it) }
            val s = SurveyFolder.open(dir)
            assertTrue(s.check.isClean, "round $round: ${s.check.problems}")
            val stored = s.shots.mapNotNull { it.index }
            assertEquals(stored.size, stored.toSet().size, "round $round: a reading was stored twice")
            val lost = saved - stored.toSet()
            assertTrue(lost.isEmpty(), "round $round: saved but not stored: $lost")
            assertTrue(stored.all { it in 1..took }, "round $round: a shot the instrument never took: took=$took max=${stored.maxOrNull()} tail=${out.takeLast(4)}")
        }
        // One last start, left to finish: it must catch up on everything still in the memory.
        val out = run(listOf("catchup", dir.path, took.toString(), "1"), killAfter = null)
        assertTrue(out.contains("DONE"), "catch-up did not finish: ${out.takeLast(5)} dir=$dir")
        val stored = SurveyFolder.open(dir).shots.mapNotNull { it.index }
        assertEquals((1L..took).toList(), stored.sorted(), "every shot the instrument took is stored once")
        println("$rounds kills, ${took} shots taken by the instrument, all stored once")
        assertTrue(took > rounds, "the instrument hardly ran; the test proved little")
    }

    private fun run(args: List<String>, killAfter: Long?): List<String> {
        val javaBin = File(System.getProperty("java.home"), "bin/java").path
        val cmd = listOf(javaBin, "-cp", System.getProperty("java.class.path"), Bric4CrashHarness::class.java.name) + args
        val p = ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val lines = java.util.Collections.synchronizedList(ArrayList<String>())
        val first = CountDownLatch(1)
        val reader = Thread {
            val br: BufferedReader = p.inputStream.bufferedReader()
            while (true) {
                val l = br.readLine() ?: break
                lines += l
                if (l.startsWith("SAVED") || l == "DONE") first.countDown()
            }
        }.apply { isDaemon = true; start() }
        if (killAfter == null) {
            assertTrue(p.waitFor(60, TimeUnit.SECONDS), "catch-up run hung")
        } else {
            assertTrue(first.await(30, TimeUnit.SECONDS), "the stand-in app never saved anything")
            Thread.sleep(killAfter)
            p.destroyForcibly()            // SIGKILL: no clean-up code runs
            assertTrue(p.waitFor(10, TimeUnit.SECONDS), "the stand-in app did not stop")
        }
        reader.join(5_000)
        return lines.toList()
    }
}

/** The stand-in app that [Bric4CrashTest] kills. */
object Bric4CrashHarness {
    /** Each shot number, written before the instrument takes the shot. */
    const val TOOK_FILE = "took.txt"

    /** Shot values follow from the shot number, so the instrument's memory can be rebuilt. */
    private fun shot(i: Long, start: java.time.LocalDateTime): SimulatedBric4.Shot {
        val leg = (i - 1) / 3
        return SimulatedBric4.Shot(i, start.plusSeconds(i * 7), 3.0 + leg % 7, (leg * 37 % 360).toDouble(), -5.0 + leg % 11, scan = false)
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val dir = File(args[1])
        val took = args[2].toLong()
        val rnd = Random(args[3].toLong())
        val start = java.time.LocalDateTime.of(2026, 12, 22, 9, 0)
        val memory = (1..took).map { shot(it, start) }.toMutableList()
        val sim = SimulatedBric4("BRIC4_CRASH", memory, start, rnd)
        val survey = SurveyFolder.open(dir)
        val out = System.out
        val loop = ExecutorLoop("bric4")
        val connected = CountDownLatch(1)
        val host = SurveyInstrumentHost(survey,
            onRecorded = { r -> if (r.outcome == SaveOutcome.SAVED) { out.println("SAVED ${r.shot!!.index}"); out.flush() } },
            stateChanged = { if (it is LinkState.Connected) connected.countDown() }, notice = {},
            ledger = InstrumentLedger(File(dir.parentFile, "ledger.txt")))
        val driver = Bric4Driver("BRIC4_CRASH", sim, host, loop)
        driver.connect()
        connected.await()
        when (args[0]) {
            "live" -> {
                var next = took + 1
                while (true) {
                    val i = next++
                    val done = CountDownLatch(1)
                    loop.post {
                        val s = shot(i, start)
                        // Not the survey's very first shot: with nothing saved before it, the app
                        // can't tell it from shots of an earlier survey (see docs/INSTRUMENTS.md).
                        if (i > 1 && rnd.nextInt(10) == 0) sim.dropOnce += i
                        // The instrument has it in memory from this moment, whatever the app does.
                        // A file write survives the kill once it returns; printed lines may not arrive.
                        File(dir.parentFile, TOOK_FILE).appendText("$i\n")
                        out.println("TOOK $i"); out.flush()
                        sim.takeShot(scan = false, distance = s.distance, azimuth = s.azimuth, clino = s.clino)
                        done.countDown()
                    }
                    done.await()
                    Thread.sleep(rnd.nextLong(0, 4))
                }
            }
            "catchup" -> {
                val deadline = System.currentTimeMillis() + 30_000
                while (System.currentTimeMillis() < deadline) {
                    val have = survey.shots.mapNotNull { it.index }.toSet()
                    if ((1..took).all { it in have }) { out.println("DONE"); out.flush(); return }
                    Thread.sleep(50)
                    // A gap the live stream never showed (the last shot lost) needs one more ask.
                    driver.fetchMissed()
                    Thread.sleep(200)
                }
                val have = survey.shots.mapNotNull { it.index }.toSet()
                out.println("TIMEOUT missing ${(1..took).filter { it !in have }} warnings ${survey.check.replayWarnings.size}"); out.flush()
            }
        }
    }
}
