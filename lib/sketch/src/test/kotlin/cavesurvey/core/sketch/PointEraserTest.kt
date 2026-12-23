package cavesurvey.core.sketch

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import cavesurvey.core.geom.P2

class PointEraserTest {
    private fun nodes(n: Int, y: Double = 0.0) = (0 until n).map { Node(P2(it.toDouble(), y)) }
    private fun line(n: Int, closed: Boolean = false) = LineItem(7, "wall", Ink(2.0), nodes(n), closed = closed)

    private fun sweep(items: List<SketchItem>, from: P2, to: P2, r: Double = 0.3): Map<Long, Set<Int>> {
        val gone = HashMap<Long, MutableSet<Int>>()
        PointEraser.sweep(items, from, to, r, gone)
        return gone
    }

    @Test
    fun theEraserTakesOnlyThePointsItPassesOver() {
        val wall = line(9)
        // Straight across the line at x = 4: only point 4.
        assertEquals(mapOf(7L to setOf(4)), sweep(listOf(wall), P2(4.0, -2.0), P2(4.0, 2.0)))
        // Between two points the line is crossed but no point is touched: nothing goes.
        assertEquals(emptyMap(), sweep(listOf(wall), P2(4.5, -2.0), P2(4.5, 2.0)))
        // Along the line from 2 to 5: four points, even though the pen jumped from end to end.
        assertEquals(mapOf(7L to setOf(2, 3, 4, 5)), sweep(listOf(wall), P2(2.0, 0.1), P2(5.0, 0.1)))
    }

    @Test
    fun aLineIsCutWherePointsGo() {
        val wall = line(9)
        val left = PointEraser.left(wall, setOf(4))
        assertEquals(2, left.size)
        assertEquals(7L, left[0].id, "the first piece keeps the line's id")
        assertEquals(0L, left[1].id, "the second is new")
        assertEquals((0..3).map { it.toDouble() }, (left[0] as LineItem).nodes.map { it.p.x })
        assertEquals((5..8).map { it.toDouble() }, (left[1] as LineItem).nodes.map { it.p.x })
        // From an end, the line is only shortened.
        val shorter = PointEraser.left(wall, setOf(0, 1))
        assertEquals(listOf(2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0), (shorter.single() as LineItem).nodes.map { it.p.x })
        // A single point left over is no line.
        assertEquals(1, PointEraser.left(wall, setOf(2, 3, 4, 5, 6, 7, 8)).size)
        assertTrue(PointEraser.left(wall, setOf(1, 3, 4, 5, 6, 7, 8)).isEmpty(), "two single points are no lines")
        assertTrue(PointEraser.left(wall, setOf(0, 2, 3, 4, 5, 6, 7, 8)).isEmpty())
        // Untouched: the same item back.
        assertEquals(listOf<SketchItem>(wall), PointEraser.left(wall, emptySet()))
    }

    @Test
    fun aPointAfterAGapLosesItsCurveHandles() {
        val curved = LineItem(3, "wall", Ink(), (0 until 5).map {
            Node(P2(it.toDouble(), 0.0), c1 = P2(it - 0.7, 0.5), c2 = P2(it - 0.3, 0.5))
        })
        val left = PointEraser.left(curved, setOf(2))
        val a = (left[0] as LineItem).nodes; val b = (left[1] as LineItem).nodes
        assertEquals(null, a[0].c1); assertEquals(curved.nodes[1], a[1], "inside a piece the curve stays")
        assertEquals(null, b[0].c1); assertEquals(null, b[0].c2); assertEquals(curved.nodes[4], b[1])
    }

    @Test
    fun aClosedLineOpensWherePointsGo() {
        val ring = line(6, closed = true)
        val left = PointEraser.left(ring, setOf(2))
        val one = left.single() as LineItem
        assertFalse(one.closed)
        // Goes round from just after the gap: 3 4 5 0 1.
        assertEquals(listOf(3.0, 4.0, 5.0, 0.0, 1.0), one.nodes.map { it.p.x })
        val two = PointEraser.left(ring, setOf(1, 4))
        assertEquals(listOf(listOf(2.0, 3.0), listOf(5.0, 0.0)), two.map { (it as LineItem).nodes.map { n -> n.p.x } })
    }

    @Test
    fun anAreaKeepsItsOutlineUntilFewerThanThreePoints() {
        val area = AreaItem(5, "water", Ink(), listOf(Node(P2(0.0, 0.0)), Node(P2(2.0, 0.0)), Node(P2(2.0, 2.0)), Node(P2(0.0, 2.0))))
        assertEquals(3, (PointEraser.left(area, setOf(1)).single() as AreaItem).nodes.size)
        assertTrue(PointEraser.left(area, setOf(1, 2)).isEmpty())
    }

    @Test
    fun aSymbolGoesWhenItsPointIsErased() {
        val pt = PointItem(9, "stalagmite", Ink(), Node(P2(1.0, 1.0)))
        assertEquals(emptyMap(), sweep(listOf(pt), P2(1.5, 0.0), P2(1.5, 3.0)))
        assertEquals(mapOf(9L to setOf(0)), sweep(listOf(pt), P2(1.1, 0.0), P2(1.1, 3.0)))
        assertEquals(listOf<SketchOp>(SketchOp.Remove(9)), PointEraser.ops(listOf(pt), mapOf(9L to setOf(0))))
    }

    @Test
    fun opsReplaceRemoveAndAddInOneList() {
        val wall = line(9)
        val other = LineItem(8, "wall", Ink(), nodes(3, y = 5.0))
        val ops = PointEraser.ops(listOf(wall, other), mapOf(7L to setOf(4), 8L to setOf(0, 1, 2)))
        assertEquals(3, ops.size)
        assertTrue(ops[0] is SketchOp.Replace && (ops[0] as SketchOp.Replace).item.id == 7L)
        assertTrue(ops[1] is SketchOp.Add)
        assertEquals(SketchOp.Remove(8), ops[2])
    }
}
