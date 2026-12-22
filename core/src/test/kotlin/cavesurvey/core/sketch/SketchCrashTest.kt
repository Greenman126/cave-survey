package cavesurvey.core.sketch

import java.io.BufferedReader
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Kill-the-app test for sketches. A stand-in app draws strokes as fast as it can, rewriting
 * the SVG every 50 strokes, and prints ACK only once a stroke's log line is synced, which is
 * when the screen shows it as saved. It is killed with SIGKILL at random moments, including
 * in the middle of SVG rewrites and log trims, and every acknowledged stroke must be there
 * when the sketch is opened again. The stand-in also undoes and redoes now and then; it
 * prints UNDO before undoing a stroke and ACK again after redoing it, because a stroke that
 * was undone when the kill came is rightly gone.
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
            for (l in out) {
                if (l.startsWith("ACK ")) acked += l.removePrefix("ACK ").toLong()
                if (l.startsWith("UNDO ")) acked -= l.removePrefix("UNDO ").toLong()
            }
            val s = SketchStore.open(dir, SketchView.PLAN)
            val ids = s.all.map { it.id }.toSet()
            val missing = acked - ids
            assertTrue(missing.isEmpty(), "round $round: saved strokes lost: ${missing.take(10)}")
            assertTrue(s.warnings.none { "damaged" in it || "could not" in it }, "round $round: ${s.warnings}")
            assertTrue(dir.walkTopDown().none { it.name.contains(".tmp-") }, "round $round: temporary files left after opening")
        }
        println("$rounds kills, ${acked.size} saved strokes, none lost")
        assertTrue(acked.size > rounds, "the stand-in hardly drew anything")
    }

    /**
     * The same with scraps: the stand-in draws in scrap 1 and a new scrap 2 by turns, each
     * with its own log and SVG, and no acknowledged stroke may be lost from either.
     */
    @Test
    fun killingTheAppWhileDrawingInTwoScrapsNeverLosesASavedStroke() {
        val dir = Files.createTempDirectory("scrapcrash").toFile()
        val rnd = Random(2026)
        val acked = mapOf(1 to HashSet<Long>(), 2 to HashSet())
        repeat(rounds) { round ->
            val out = runAndKill(listOf(dir.path, "scraps"), rnd.nextLong(30, 500))
            for (l in out) {
                val w = l.split(' ')
                if (w.size != 3) continue
                val set = acked[w[1].toInt()] ?: continue
                if (w[0] == "ACK") set += w[2].toLong()
                if (w[0] == "UNDO") set -= w[2].toLong()
            }
            assertTrue(SketchStore.scraps(dir, SketchView.PLAN) == listOf(1, 2), "round $round: scraps ${SketchStore.scraps(dir, SketchView.PLAN)}")
            for ((n, ids) in acked) {
                val s = SketchStore.open(dir, SketchView.PLAN, scrap = n)
                val missing = ids - s.all.map { it.id }.toSet()
                assertTrue(missing.isEmpty(), "round $round: scrap $n lost saved strokes: ${missing.take(10)}")
                assertTrue(s.warnings.none { "damaged" in it || "could not" in it }, "round $round scrap $n: ${s.warnings}")
            }
            assertTrue(dir.walkTopDown().none { it.name.contains(".tmp-") }, "round $round: temporary files left after opening")
        }
        println("$rounds kills, ${acked.values.sumOf { it.size }} saved strokes in two scraps, none lost")
        assertTrue(acked.values.all { it.size > rounds / 2 }, "the stand-in hardly drew anything")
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
        assertTrue(p.waitFor(10, TimeUnit.SECONDS), "the stand-in app did not stop")
        reader.join(5_000)
        return lines.toList()
    }
}

/** The stand-in app that [SketchCrashTest] kills. */
object SketchCrashHarness {
    @JvmStatic
    fun main(args: Array<String>) {
        if (args.getOrNull(1) == "scraps") return scraps(File(args[0]))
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
            val replaced = k % 11 == 5
            if (replaced) s.commit(listOf(SketchOp.Replace(item.copy(symbol = "chimney"))))
            if (k % 17 == 9) {
                // Undo takes back the last change: the new stroke itself, unless it was just replaced.
                if (!replaced) { out.println("UNDO $id"); out.flush() }
                s.undo(); s.redo()
                if (!replaced) { out.println("ACK $id"); out.flush() }
            }
            if (s.snapshotDue) s.snapshot(r)
            k++
        }
    }

    /** Draws in scraps 1 and 2 by turns, printing ACK scrap id once a stroke is synced. */
    private fun scraps(dir: File) {
        val stores = listOf(1, 2).associateWith { SketchStore.open(dir, SketchView.PLAN, scrap = it) }
        val r = SketchRenderer()
        val out = System.out
        var k = 0
        while (true) {
            val n = 1 + k % 2
            val s = stores.getValue(n)
            val id = s.newId()
            val y = id * 0.2 + n * 100
            val item = LineItem(id, "wall", Ink(2.0), (0..20).map { Node(P2(it * 0.25, y + 0.1 * kotlin.math.sin(it.toDouble()))) })
            val err = s.commit(listOf(SketchOp.Add(item)))
            if (err != null) { System.err.println("not saved: $err"); return }
            out.println("ACK $n $id"); out.flush()
            if (k % 13 == 7) {
                out.println("UNDO $n $id"); out.flush()
                s.undo(); s.redo()
                out.println("ACK $n $id"); out.flush()
            }
            if (s.snapshotDue) s.snapshot(r, title = "Crash test, scrap $n")
            k++
        }
    }
}
