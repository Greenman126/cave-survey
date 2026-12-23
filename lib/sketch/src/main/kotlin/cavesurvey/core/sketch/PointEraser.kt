package cavesurvey.core.sketch

import cavesurvey.core.geom.P2
import cavesurvey.core.geom.segmentDistance

/**
 * The sketch eraser works on points, not on whole lines: the eraser is a circle that follows
 * the pen, and every point of a line, area outline or symbol it passes over is taken out.
 * A line hit only between its points is left alone, so the points shown while erasing are
 * exactly what the eraser can take.
 *
 * What is left of each item:
 *  - an open line is cut where points went; each run of two or more points left is kept,
 *    the first as the line itself (same id), the rest as new lines; a run of one point goes;
 *  - a closed line opens where points went, and the runs are taken going round it;
 *  - an area keeps its outline through the points left, and goes with fewer than three;
 *  - a symbol has one point, so it goes when the eraser passes over that point.
 *
 * In [Node], c1 and c2 are the handles of the curved piece arriving at a point, so a point
 * whose previous point went loses its handles (it now starts a piece, or arrives straight).
 */
object PointEraser {

    /** Every point the eraser can take from [item]. */
    fun points(item: SketchItem): List<P2> = LineEdit.nodes(item).map { it.p }

    /**
     * Adds to [gone] the points of [items] within [r] of the eraser's path from [from] to [to].
     * [gone] maps an item's id to the indexes of its points taken so far. Returns true when
     * anything new was taken.
     */
    fun sweep(items: List<SketchItem>, from: P2, to: P2, r: Double, gone: MutableMap<Long, MutableSet<Int>>): Boolean {
        var any = false
        val minX = minOf(from.x, to.x) - r; val maxX = maxOf(from.x, to.x) + r
        val minY = minOf(from.y, to.y) - r; val maxY = maxOf(from.y, to.y) + r
        for (item in items) {
            val nodes = LineEdit.nodes(item)
            var set: MutableSet<Int>? = null
            for (i in nodes.indices) {
                val p = nodes[i].p
                if (p.x < minX || p.x > maxX || p.y < minY || p.y > maxY) continue
                if (segmentDistance(p, from, to).first > r) continue
                val s = set ?: gone.getOrPut(item.id) { HashSet() }.also { set = it }
                if (s.add(i)) any = true
            }
        }
        return any
    }

    /**
     * What is left of [item] once the points at [gone] are taken: the item itself (same id)
     * first, then any new pieces (id 0). Empty when nothing is left; the item unchanged when
     * [gone] takes none of its points.
     */
    fun left(item: SketchItem, gone: Set<Int>): List<SketchItem> {
        val nodes = LineEdit.nodes(item)
        val taken = gone.filter { it in nodes.indices }.toSet()
        if (taken.isEmpty()) return listOf(item)
        return when (item) {
            is PointItem -> emptyList()
            is AreaItem -> {
                val kept = keptWithHandles(nodes, taken)
                if (kept.size < 3) emptyList() else listOf(item.copy(nodes = kept))
            }
            is LineItem -> {
                val runs = if (item.closed) closedRuns(nodes, taken) else openRuns(nodes, taken)
                runs.filter { it.size >= 2 }.mapIndexed { k, run ->
                    if (k == 0) item.copy(nodes = run, closed = false) else item.copy(id = 0, nodes = run, closed = false)
                }
            }
        }
    }

    /** The changes [gone] makes to [items], as one list for a single undo step. */
    fun ops(items: List<SketchItem>, gone: Map<Long, Set<Int>>): List<SketchOp> {
        val ops = ArrayList<SketchOp>()
        for (item in items) {
            val g = gone[item.id] ?: continue
            if (g.isEmpty()) continue
            val left = left(item, g)
            if (left.size == 1 && left[0] == item) continue
            if (left.isEmpty()) { ops += SketchOp.Remove(item.id); continue }
            ops += SketchOp.Replace(left[0])
            for (p in left.drop(1)) ops += SketchOp.Add(p)
        }
        return ops
    }

    private fun bare(n: Node) = if (n.c1 == null && n.c2 == null) n else n.copy(c1 = null, c2 = null)

    /** The points left, in order; one whose previous point went (or that now comes first) arrives straight. */
    private fun keptWithHandles(nodes: List<Node>, taken: Set<Int>): List<Node> {
        val out = ArrayList<Node>(nodes.size)
        for (i in nodes.indices) {
            if (i in taken) continue
            out += if (out.isEmpty() || (i - 1) in taken) bare(nodes[i]) else nodes[i]
        }
        return out
    }

    private fun openRuns(nodes: List<Node>, taken: Set<Int>): List<List<Node>> {
        val runs = ArrayList<List<Node>>()
        var cur = ArrayList<Node>()
        for (i in nodes.indices) {
            if (i in taken) { if (cur.isNotEmpty()) runs += cur; cur = ArrayList() }
            else cur += if (cur.isEmpty()) bare(nodes[i]) else nodes[i]
        }
        if (cur.isNotEmpty()) runs += cur
        return runs
    }

    /**
     * Runs of a closed line, going round: each starts just after a taken point. The closing
     * piece (last point back to the first) is straight, so the first point arrives straight
     * when a run goes past it.
     */
    private fun closedRuns(nodes: List<Node>, taken: Set<Int>): List<List<Node>> {
        val n = nodes.size
        // Start just after the first taken point, so no run is split by the end of the list.
        val start = (taken.min() + 1) % n
        val runs = ArrayList<List<Node>>()
        var cur = ArrayList<Node>()
        for (j in 0 until n) {
            val i = (start + j) % n
            if (i in taken) { if (cur.isNotEmpty()) runs += cur; cur = ArrayList() }
            else cur += if (cur.isEmpty() || i == 0) bare(nodes[i]) else nodes[i]
        }
        if (cur.isNotEmpty()) runs += cur
        return runs
    }
}
