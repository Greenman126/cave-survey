package cavesurvey.core.sketch

import java.io.BufferedReader
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LineEditTest {
    private fun line(vararg xy: Double, closed: Boolean = false) =
        LineItem(1, "wall", Ink(2.0), xy.toList().chunked(2).map { Node(P2(it[0], it[1])) }, closed = closed)

    private fun close(a: P2, b: P2, tol: Double = 1e-9) = assertTrue(a.distance(b) <= tol, "$a vs $b")

    @Test
    fun movingOnePointLeavesTheOthersAndTheirTies() {
        val tie = listOf(LegAnchor(5, 0.5, 1.0, 1.0))
        val item = LineItem(1, "wall", Ink(2.0), listOf(Node(P2(0.0, 0.0), anchors = tie), Node(P2(1.0, 0.0), anchors = tie), Node(P2(2.0, 0.0), anchors = tie)))
        val moved = LineEdit.move(item, 1, P2(0.0, 0.5)) as LineItem
        close(moved.nodes[1].p, P2(1.0, 0.5))
        assertTrue(moved.nodes[1].anchors.isEmpty(), "a moved point is tied again later")
        assertEquals(item.nodes[0], moved.nodes[0])
        assertEquals(item.nodes[2], moved.nodes[2])
    }

    @Test
    fun aReachPullsNeighboursLessTheFurtherTheyAre() {
        val item = line(0.0, 0.0, 1.0, 0.0, 2.0, 0.0, 3.0, 0.0, 4.0, 0.0, 5.0, 0.0, 6.0, 0.0)
        val moved = LineEdit.move(item, 3, P2(0.0, 1.0), reach = 2.5) as LineItem
        val ys = moved.nodes.map { it.p.y }
        assertEquals(1.0, ys[3], 1e-9)
        assertTrue(ys[2] in 0.3..0.9 && ys[4] in 0.3..0.9 && ys[2] == ys[4], "neighbours follow part way: $ys")
        assertTrue(ys[1] > 0 && ys[1] < ys[2], "further ones less: $ys")
        assertEquals(0.0, ys[0]); assertEquals(0.0, ys[6])
        // Points that didn't move keep their x exactly; nothing slides sideways.
        moved.nodes.forEachIndexed { i, n -> assertEquals(i.toDouble(), n.p.x, 1e-12) }
    }

    @Test
    fun curveHandlesMoveWithTheirPoints() {
        val item = LineItem(1, "wall", Ink(2.0), listOf(
            Node(P2(0.0, 0.0)),
            Node(P2(3.0, 0.0), P2(1.0, 1.0), P2(2.0, 1.0)),
            Node(P2(6.0, 0.0), P2(4.0, -1.0), P2(5.0, -1.0)),
        ))
        val d = P2(0.0, 2.0)
        val m = LineEdit.move(item, 1, d) as LineItem
        close(m.nodes[1].c1!!, P2(1.0, 1.0), 1e-12) // belongs to point 0, stays
        close(m.nodes[1].c2!!, P2(2.0, 3.0))
        close(m.nodes[2].c1!!, P2(4.0, 1.0))         // leaves point 1, follows it
        close(m.nodes[2].c2!!, P2(5.0, -1.0), 1e-12)
    }

    @Test
    fun addingAPointOnACurveKeepsItsShape() {
        val item = LineItem(1, "wall", Ink(2.0), listOf(Node(P2(0.0, 0.0)), Node(P2(4.0, 0.0), P2(1.0, 2.0), P2(3.0, 2.0))))
        val (added, at) = LineEdit.insert(item, 1, 0.3)
        assertEquals(1, at)
        val n = (added as LineItem).nodes
        assertEquals(3, n.size)
        close(n[1].p, cubicAt(P2(0.0, 0.0), P2(1.0, 2.0), P2(3.0, 2.0), P2(4.0, 0.0), 0.3), 1e-9)
        // Sample both halves against the original curve.
        for (k in 0..10) {
            val t = k / 10.0
            val q = cubicAt(n[0].p, n[1].c1!!, n[1].c2!!, n[1].p, t)
            val orig = cubicAt(P2(0.0, 0.0), P2(1.0, 2.0), P2(3.0, 2.0), P2(4.0, 0.0), 0.3 * t)
            close(q, orig, 1e-9)
        }
        // insertAfter at the last point of an open line goes before it.
        val (b, i2) = LineEdit.insertAfter(line(0.0, 0.0, 2.0, 0.0), 1)
        assertEquals(1, i2); close((b as LineItem).nodes[1].p, P2(1.0, 0.0))
    }

    @Test
    fun theNearestPlaceOnTheLineIsFoundBetweenPoints() {
        val item = line(0.0, 0.0, 4.0, 0.0, 4.0, 4.0)
        val on = assertNotNull(LineEdit.nearestOnLine(item, P2(4.3, 3.0)))
        assertEquals(2, on.seg); assertEquals(0.75, on.t, 1e-9); assertEquals(0.3, on.distance, 1e-9)
        val sq = line(0.0, 0.0, 4.0, 0.0, 4.0, 4.0, 0.0, 4.0, closed = true)
        val closing = assertNotNull(LineEdit.nearestOnLine(sq, P2(-0.2, 1.0)))
        assertEquals(0, closing.seg, "the closing piece")
        val (added, at) = LineEdit.insert(sq, closing.seg, closing.t)
        assertEquals(4, at); close((added as LineItem).nodes[4].p, P2(0.0, 1.0))
    }

    @Test
    fun deletingKeepsTheFewestPointsAnItemNeeds() {
        val l = line(0.0, 0.0, 1.0, 0.0, 2.0, 0.0)
        val d = LineEdit.delete(l, 1) as LineItem
        assertEquals(listOf(P2(0.0, 0.0), P2(2.0, 0.0)), d.nodes.map { it.p })
        assertFalse(LineEdit.canDelete(d))
        assertEquals(d, LineEdit.delete(d, 0))
        val area = AreaItem(2, "water", Ink(2.0), listOf(P2(0.0, 0.0), P2(1.0, 0.0), P2(1.0, 1.0)).map { Node(it) })
        assertFalse(LineEdit.canDelete(area))
        // Taking out the first point of a curved line leaves the new first point without handles.
        val curved = LineItem(1, "wall", Ink(2.0), listOf(Node(P2(0.0, 0.0)), Node(P2(2.0, 0.0), P2(0.5, 1.0), P2(1.5, 1.0)), Node(P2(4.0, 0.0), P2(2.5, -1.0), P2(3.5, -1.0))))
        val first = LineEdit.delete(curved, 0) as LineItem
        assertEquals(null, first.nodes[0].c1)
        val mid = LineEdit.delete(curved, 1) as LineItem
        close(mid.nodes[1].c1!!, P2(0.5, 1.0)); close(mid.nodes[1].c2!!, P2(3.5, -1.0))
    }

    @Test
    fun splittingMakesTwoLinesOrOpensAClosedOne() {
        val l = line(0.0, 0.0, 1.0, 0.0, 2.0, 0.0, 3.0, 0.0)
        assertFalse(LineEdit.canSplit(l, 0)); assertFalse(LineEdit.canSplit(l, 3))
        val (a, b) = LineEdit.split(l, 2)
        assertEquals(3, a.nodes.size); assertEquals(2, b.nodes.size)
        assertEquals(1L, a.id); assertEquals(0L, b.id, "the second piece gets a new id")
        assertEquals(a.nodes.last().p, b.nodes.first().p)
        val sq = line(0.0, 0.0, 4.0, 0.0, 4.0, 4.0, 0.0, 4.0, closed = true)
        val open = LineEdit.split(sq, 2).single()
        assertFalse(open.closed)
        assertEquals(listOf(P2(4.0, 4.0), P2(0.0, 4.0), P2(0.0, 0.0), P2(4.0, 0.0), P2(4.0, 4.0)), open.nodes.map { it.p })
        assertTrue(open.nodes.all { it.c1 == null })
        assertTrue(LineEdit.canSplit(sq, 0))
        assertEquals(5, LineEdit.split(sq, 0).single().nodes.size)
    }

    @Test
    fun smoothAndSharpTurnCurvesOnAndOff() {
        val l = line(0.0, 0.0, 2.0, 2.0, 4.0, 0.0)
        assertFalse(LineEdit.isSmooth(l, 1))
        val s = LineEdit.smooth(l, 1) as LineItem
        assertTrue(LineEdit.isSmooth(s, 1))
        // The handles either side of the point line up: the line has no corner there.
        val inDir = (s.nodes[1].p - s.nodes[1].c2!!).normalized()
        val outDir = (s.nodes[2].c1!! - s.nodes[1].p).normalized()
        close(inDir, outDir, 1e-9)
        close(inDir, P2(1.0, 0.0), 1e-9)
        val back = LineEdit.sharpen(s, 1)
        assertFalse(LineEdit.isSmooth(back, 1))
        assertEquals(l.nodes.map { it.p }, (back as LineItem).nodes.map { it.p })
    }

    @Test
    fun onlyLoosePointsAreTiedAgain() {
        val legs = LegFrames(listOf(LegFrame(7, P2(0.0, 0.0), P2(10.0, 0.0))))
        val kept = listOf(LegAnchor(99, 0.1, 2.0, 1.0))
        val item = LineItem(1, "wall", Ink(2.0), listOf(Node(P2(0.0, 1.0), anchors = kept), Node(P2(5.0, 1.0))))
        val tied = anchorLoose(item, legs) as LineItem
        assertEquals(kept, tied.nodes[0].anchors)
        assertEquals(7L, tied.nodes[1].anchors.single().shot)
        assertEquals(item, anchorLoose(item, LegFrames.EMPTY))
    }

    @Test
    fun editsAreSavedAndUndoneThroughTheSketchFiles() {
        val dir = Files.createTempDirectory("lineedit").toFile()
        val s = SketchStore.open(dir, SketchView.PLAN)
        val start = line(0.0, 0.0, 1.0, 0.0, 2.0, 0.0, 3.0, 0.0)
        s.commit(listOf(SketchOp.Add(start)))
        val moved = LineEdit.move(start, 1, P2(0.0, 0.4), reach = 1.5)
        s.commit(listOf(SketchOp.Replace(moved)))
        val (added, _) = LineEdit.insertAfter(s.item(1)!!, 2)
        s.commit(listOf(SketchOp.Replace(added)))
        val pieces = LineEdit.split(s.item(1) as LineItem, 2)
        s.commit(listOf(SketchOp.Replace(pieces[0]), SketchOp.Add(pieces[1].copy(id = s.newId()))))
        val before = s.all.map { ItemCodec.encode(it) }
        assertEquals(2, before.size)

        val again = SketchStore.open(dir, SketchView.PLAN)
        assertEquals(before, again.all.map { ItemCodec.encode(it) }, "reopened after the edits")
        assertTrue(again.warnings.isEmpty(), "${again.warnings}")

        // One undo step per edit: the split comes back whole, then the added point goes.
        s.undo()
        assertEquals(1, s.all.size)
        assertEquals(ItemCodec.encode(ItemCodec.normalize(added)), ItemCodec.encode(s.item(1)!!))
        s.undo()
        assertEquals(ItemCodec.encode(ItemCodec.normalize(moved)), ItemCodec.encode(s.item(1)!!))
        assertEquals(s.all.map { ItemCodec.encode(it) }, SketchStore.open(dir, SketchView.PLAN).all.map { ItemCodec.encode(it) })
    }

    // ------------------------------------------------------------------ killed while editing

    private val rounds = maxOf(10, (System.getProperty("crash.rounds") ?: "40").toInt() / 4)

    @Test
    fun killingTheAppWhileEditingKeepsEverySavedEdit() {
        val dir = Files.createTempDirectory("editcrash").toFile()
        val rnd = Random(4417)
        var edits = 0
        repeat(rounds) { round ->
            val out = runAndKill(dir, round, rnd.nextLong(30, 400))
            val acked = out.lastOrNull { it.startsWith("ACK ") }?.removePrefix("ACK ")
            val tried = out.lastOrNull { it.startsWith("TRY ") }?.removePrefix("TRY ")
            edits += out.count { it.startsWith("ACK ") }
            val s = SketchStore.open(dir, SketchView.PLAN)
            val now = s.item(1)?.let { ItemCodec.encode(it) }
            assertNotNull(now, "round $round: the line is gone")
            if (acked != null) assertTrue(now == acked || now == tried, "round $round: a saved edit was lost")
            assertTrue(s.warnings.none { "damaged" in it || "could not" in it }, "round $round: ${s.warnings}")
        }
        println("$rounds kills, $edits saved edits, none lost")
        assertTrue(edits > rounds, "the stand-in hardly edited anything")
    }

    private fun runAndKill(dir: File, round: Int, ms: Long): List<String> {
        val javaBin = File(System.getProperty("java.home"), "bin/java").path
        val cmd = listOf(javaBin, "-cp", System.getProperty("java.class.path"), LineEditCrashHarness::class.java.name, dir.path, round.toString())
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
        assertTrue(first.await(60, TimeUnit.SECONDS), "the stand-in app never saved an edit")
        Thread.sleep(ms)
        p.destroyForcibly()
        assertTrue(p.waitFor(10, TimeUnit.SECONDS), "the stand-in app did not stop")
        reader.join(5_000)
        return lines.toList()
    }
}

/** The stand-in app that [LineEditTest] kills: keeps reshaping one line with the Edit tool's changes. */
object LineEditCrashHarness {
    @JvmStatic
    fun main(args: Array<String>) {
        val s = SketchStore.open(File(args[0]), SketchView.PLAN)
        val rnd = Random(args[1].toLong())
        val r = SketchRenderer()
        val out = System.out
        if (s.item(1) == null) {
            val l = LineItem(1, "wall", Ink(2.0), (0..12).map { Node(P2(it * 0.5, 0.0)) })
            s.commit(listOf(SketchOp.Add(l)))
        }
        out.println("ACK ${ItemCodec.encode(s.item(1)!!)}"); out.flush()
        while (true) {
            val cur = s.item(1)!!
            val n = LineEdit.nodes(cur).size
            val i = rnd.nextInt(n)
            val next = when (rnd.nextInt(6)) {
                0 -> LineEdit.insertAfter(cur, i).first
                1 -> if (LineEdit.canDelete(cur) && n > 6) LineEdit.delete(cur, i) else LineEdit.insertAfter(cur, i).first
                2 -> if (LineEdit.isSmooth(cur, i)) LineEdit.sharpen(cur, i) else LineEdit.smooth(cur, i)
                else -> LineEdit.move(cur, i, P2(rnd.nextDouble(-0.3, 0.3), rnd.nextDouble(-0.3, 0.3)), rnd.nextDouble(0.0, 2.0))
            }.let { if (LineEdit.nodes(it).size > 40) LineEdit.delete(it, 0) else it }
            val before = ItemCodec.encode(cur)
            val text = ItemCodec.encode(ItemCodec.normalize(next))
            out.println("TRY $text"); out.flush()
            val err = s.commit(listOf(SketchOp.Replace(next)))
            if (err != null) { System.err.println("not saved: $err"); return }
            out.println("ACK $text"); out.flush()
            if (rnd.nextInt(9) == 0) {
                // Undo takes the edit just made back, to the line as it was before it.
                out.println("TRY $before"); out.flush()
                s.undo()
                out.println("ACK ${ItemCodec.encode(s.item(1)!!)}"); out.flush()
            }
            if (s.snapshotDue) s.snapshot(r)
        }
    }
}
