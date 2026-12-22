package cavesurvey.core.sketch

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import cavesurvey.core.geom.P2

class LineJoinTest {
    private val ink = Ink(2.0)
    private fun line(id: Long, sym: String, vararg xy: Pair<Double, Double>, reversed: Boolean = false) =
        LineItem(id, sym, ink, xy.map { Node(P2(it.first, it.second)) }, reversed = reversed)
    private fun nodes(vararg xy: Pair<Double, Double>) = xy.map { Node(P2(it.first, it.second)) }
    private fun pts(l: LineItem) = l.nodes.map { it.p.x to it.p.y }

    @Test
    fun aLineStartedNearAnEndContinuesIt() {
        val wall = line(4, "wall", 0.0 to 0.0, 5.0 to 0.0)
        val drawn = nodes(5.1 to 0.1, 8.0 to 1.0, 10.0 to 0.0)
        val j = assertNotNull(LineJoin.plan(listOf(wall), "wall", ink, drawn, P2(5.05, 0.05), P2(10.0, 0.0), 0.3))
        assertEquals(4, j.joined.id)
        assertEquals(listOf(0.0 to 0.0, 5.0 to 0.0, 8.0 to 1.0, 10.0 to 0.0), pts(j.joined))
        assertEquals(listOf(SketchOp.Replace(j.joined)), j.ops)
        assertEquals(P2(5.0, 0.0), j.at)
    }

    @Test
    fun startingAtALinesStartKeepsItsDirectionAndTickSide() {
        val pit = line(2, "pit", 0.0 to 0.0, 5.0 to 0.0, reversed = true)
        val drawn = nodes(0.1 to 0.0, -3.0 to 0.0)
        val j = assertNotNull(LineJoin.plan(listOf(pit), "pit", ink, drawn, P2(0.0, 0.1), P2(-3.0, 0.0), 0.3))
        assertEquals(listOf(-3.0 to 0.0, 0.0 to 0.0, 5.0 to 0.0), pts(j.joined))
        assertTrue(j.joined.reversed, "the pit keeps its reversed flag so its ticks stay where they were")
    }

    @Test
    fun aLineEndingNearAnEndJoinsToo() {
        val wall = line(3, "wall", 5.0 to 0.0, 9.0 to 0.0)
        val drawn = nodes(0.0 to 0.0, 4.9 to 0.1)
        val j = assertNotNull(LineJoin.plan(listOf(wall), "wall", ink, drawn, P2(0.0, 0.0), P2(4.95, 0.05), 0.3))
        assertEquals(listOf(0.0 to 0.0, 5.0 to 0.0, 9.0 to 0.0), pts(j.joined))
    }

    @Test
    fun aLineBridgingTwoLinesMakesOneAndRemovesTheSecond() {
        val a = line(1, "wall", 0.0 to 0.0, 5.0 to 0.0)
        val b = line(2, "wall", 10.0 to 0.0, 15.0 to 0.0)
        val drawn = nodes(5.0 to 0.1, 7.5 to 1.0, 10.0 to 0.1)
        val j = assertNotNull(LineJoin.plan(listOf(a, b), "wall", ink, drawn, P2(5.0, 0.0), P2(10.0, 0.0), 0.3))
        assertEquals(listOf(0.0 to 0.0, 5.0 to 0.0, 7.5 to 1.0, 10.0 to 0.0, 15.0 to 0.0), pts(j.joined))
        assertEquals(listOf(SketchOp.Replace(j.joined), SketchOp.Remove(2)), j.ops)
        // Bridging to the far line's end runs that line backwards into the join.
        val c = line(3, "wall", 15.0 to 0.0, 10.0 to 0.0)
        val k = assertNotNull(LineJoin.plan(listOf(a, c), "wall", ink, drawn, P2(5.0, 0.0), P2(10.0, 0.0), 0.3))
        assertEquals(listOf(0.0 to 0.0, 5.0 to 0.0, 7.5 to 1.0, 10.0 to 0.0, 15.0 to 0.0), pts(k.joined))
    }

    @Test
    fun otherSymbolsClosedLinesAndFarEndsNeverJoin() {
        val drawn = nodes(5.1 to 0.0, 9.0 to 0.0)
        assertNull(LineJoin.plan(listOf(line(1, "pit", 0.0 to 0.0, 5.0 to 0.0)), "wall", ink, drawn, P2(5.1, 0.0), P2(9.0, 0.0), 0.3))
        assertNull(LineJoin.plan(listOf(line(1, "wall", 0.0 to 0.0, 5.0 to 0.0)), "wall", ink, drawn, P2(5.5, 0.0), P2(9.0, 0.0), 0.3))
        val loop = line(1, "wall", 0.0 to 0.0, 5.0 to 0.0, 2.0 to 3.0).copy(closed = true)
        assertNull(LineJoin.plan(listOf(loop), "wall", ink, drawn, P2(5.1, 0.0), P2(9.0, 0.0), 0.3))
        // Near the middle of a line is not near its end.
        assertNull(LineJoin.plan(listOf(line(1, "wall", 0.0 to 0.0, 5.1 to 0.0, 10.0 to 0.0)), "wall", ink, drawn, P2(5.1, 0.0), P2(9.0, 3.0), 0.3))
    }

    @Test
    fun curvesKeepTheirShapeWhenReversed() {
        val n = listOf(Node(P2(0.0, 0.0)), Node(P2(3.0, 0.0), P2(1.0, 1.0), P2(2.0, 1.0)), Node(P2(6.0, 0.0), P2(4.0, -1.0), P2(5.0, -1.0)))
        val r = LineJoin.reverse(n)
        assertEquals(listOf(P2(6.0, 0.0), P2(3.0, 0.0), P2(0.0, 0.0)), r.map { it.p })
        assertEquals(P2(5.0, -1.0), r[1].c1); assertEquals(P2(4.0, -1.0), r[1].c2)
        assertEquals(P2(2.0, 1.0), r[2].c1); assertEquals(P2(1.0, 1.0), r[2].c2)
        assertEquals(n, LineJoin.reverse(r))
    }

    @Test
    fun joinIsOneUndoStepAndUnjoinPutsBackTheLineAsDrawn() {
        val dir = Files.createTempDirectory("linejoin").toFile()
        val s = SketchStore.open(dir, SketchView.PLAN)
        val a = line(s.newId(), "wall", 0.0 to 0.0, 5.0 to 0.0)
        val b = line(s.newId(), "wall", 10.0 to 0.0, 15.0 to 0.0)
        s.commit(listOf(SketchOp.Add(a))); s.commit(listOf(SketchOp.Add(b)))
        val drawn = nodes(5.0 to 0.2, 7.5 to 1.0, 10.0 to 0.2)
        val j = assertNotNull(LineJoin.plan(s.all, "wall", ink, drawn, P2(5.0, 0.0), P2(10.0, 0.0), 0.3))
        s.commit(j.ops)
        assertEquals(1, s.all.size)
        assertTrue(j.current(s.all))

        // The join is written to the log: opening the sketch again shows one joined line.
        val again = SketchStore.open(dir, SketchView.PLAN)
        assertEquals(listOf(pts(j.joined)), again.all.map { pts(it as LineItem) })

        // Undo brings the two lines back.
        s.undo()
        assertEquals(setOf(a, b), s.all.toSet())
        assertTrue(!j.current(s.all))
        s.redo()
        assertTrue(j.current(s.all))

        // Unjoin: both lines as they were, and the new line exactly as drawn.
        val ops = j.undo.map { if (it is SketchOp.Add && it.item.id <= 0) SketchOp.Add(it.item.withId(s.newId())) else it }
        s.commit(ops)
        val lines = s.all.map { it as LineItem }
        assertEquals(3, lines.size)
        assertTrue(a in lines && b in lines)
        assertEquals(drawn.map { it.p.x to it.p.y }, pts(lines.single { it.id != a.id && it.id != b.id }))
        // Undo after Unjoin joins them again.
        s.undo()
        assertTrue(j.current(s.all))
        assertEquals(1, s.all.size)
        val reopened = SketchStore.open(dir, SketchView.PLAN)
        assertEquals(1, reopened.all.size)
    }
}
