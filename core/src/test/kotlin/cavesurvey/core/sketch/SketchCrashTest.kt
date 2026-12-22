package cavesurvey.core.sketch

import java.io.BufferedReader
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Kill-the-app test for sketches. A stand-in app draws strokes as fast as it can, rewriting
 * the SVG every 50 strokes, and prints ACK only once a stroke's log line is synced, which is
 * when the screen shows it as saved. It is killed with SIGKILL at random moments, including
 * in the middle of SVG rewrites and log trims, and every acknowledged stroke must be there
 * when the sketch is opened again.
 */
class SketchCrashTest {
    private val rounds = maxOf(10, (System.getProperty("crash.rounds") ?: "40").toInt() / 2)

    @Test
    fun killingTheAppWhileDrawingNeverLosesASavedStroke() {
        val dir = Files.createTempDirectory("sketchcrash").toFile()
        val rnd = Random(1922)
        val acked = HashSet<Long>()
        repeat(rounds) { round ->
            val out = runAndKill(listOf(dir.path), rnd.nextLong(30, 500))
            out.filter { it.startsWith("ACK ") }.forEach { acked += it.removePrefix("ACK ").toLong() }
            val s = SketchStore.open(dir, SketchView.PLAN)
            val ids = s.all.map { it.id }.toSet()
            val missing = acked - ids
            assertTrue(missing.isEmpty(), "round $round: saved strokes lost: ${missing.take(10)}")
            assertTrue(s.warnings.none { "damaged" in it || "could not" in it }, "round $round: ${s.warnings}")
            assertTrue(dir.walkTopDown().none { it.name.contains(".tmp-") }, "round $round: temporary files left after opening")
        }
        println("$rounds kills, ${acked.size} saved strokes, none lost")
        assertTrue(acked.size > rounds * 5, "the stand-in hardly drew anything")
    }

    private fun runAndKill(args: List<String>, ms: Long): List<String> {
        val javaBin = File(System.getProperty("java.home"), "bin/java").path
        val cmd = listOf(javaBin, "-cp", System.getProperty("java.class.path"), SketchCrashHarness::class.java.name) + args
        val p = ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val lines = java.util.Collections.synchronizedList(ArrayList<String>())
        val first = CountDownLatch(1)
        val reader = Thread {
            val br: BufferedReader = p.inputStream.bufferedReader()
            while (true) {
                val l = br.readLine() ?: break
                lines += l
                if (l.startsWith("ACK")) first.countDown()
            }
        }.apply { isDaemon = true; start() }
        assertTrue(first.await(60, TimeUnit.SECONDS), "the stand-in app never saved a stroke")
        Thread.sleep(ms)
        p.destroyForcibly()
        assertNotNull(p.waitFor(10, TimeUnit.SECONDS))
        reader.join(5_000)
        return lines.toList()
    }
}

/** The stand-in app that [SketchCrashTest] kills. */
object SketchCrashHarness {
    @JvmStatic
    fun main(args: Array<String>) {
        val s = SketchStore.open(File(args[0]), SketchView.PLAN)
        val r = SketchRenderer()
        val out = System.out
        var k = 0
        while (true) {
            val id = s.newId()
            val y = id * 0.2
            val item = LineItem(id, if (k % 3 == 0) "pit" else "wall", Ink(2.0),
                (0..20).map { Node(P2(it * 0.25, y + 0.1 * kotlin.math.sin(it.toDouble()))) })
            val err = s.commit(listOf(SketchOp.Add(item)))
            if (err != null) { System.err.println("not saved: $err"); return }
            out.println("ACK $id"); out.flush()
            if (k % 11 == 5) s.commit(listOf(SketchOp.Replace(item.copy(symbol = "chimney"))))
            if (k % 17 == 9) { s.undo(); s.redo() }
            if (s.snapshotDue) s.snapshot(r)
            k++
        }
    }
}
