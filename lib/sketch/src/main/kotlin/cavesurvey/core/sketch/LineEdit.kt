package cavesurvey.core.sketch

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import cavesurvey.core.geom.P2
import cavesurvey.core.geom.cubicAt
import cavesurvey.core.geom.segmentDistance

/**
 * Point-by-point changes to a drawn line, area outline or symbol, for the sketch's Edit tool:
 * move one point (and, with a reach, its neighbours along the line), add a point, take one
 * out, split a line in two, and make the line smooth or sharp at a point.
 *
 * Every function returns a new item and leaves the old one alone, so the screen can show a
 * drag as it happens and commit it as one change when the finger lifts. A point that moves,
 * or is new, loses its ties to the legs ([Node.anchors] empty); [anchorLoose] ties those
 * again, and every point that stayed put keeps the ties it had.
 *
 * In [Node], c1 and c2 are the handles of the curved piece arriving at the point: c1 belongs
 * to the previous point, c2 to this one. The closing piece of a closed line or area is always
 * straight.
 */
object LineEdit {

    fun nodes(item: SketchItem): List<Node> = when (item) {
        is LineItem -> item.nodes
        is AreaItem -> item.nodes
        is PointItem -> listOf(item.at)
    }

    fun isClosed(item: SketchItem): Boolean = when (item) {
        is LineItem -> item.closed
        is AreaItem -> true
        is PointItem -> false
    }

    private fun withNodes(item: SketchItem, nodes: List<Node>): SketchItem = when (item) {
        is LineItem -> item.copy(nodes = nodes)
        is AreaItem -> item.copy(nodes = nodes)
        is PointItem -> item.copy(at = nodes.single())
    }

    /** The fewest points the item can have: 2 for a line, 3 for an area, 1 for a symbol. */
    fun minPoints(item: SketchItem): Int = when (item) {
        is LineItem -> if (item.closed) 3 else 2
        is AreaItem -> 3
        is PointItem -> 1
    }

    /** The index of the point nearest [p], and its distance. */
    fun nearestNode(item: SketchItem, p: P2): Pair<Int, Double>? {
        val n = nodes(item)
        val i = n.indices.minByOrNull { n[it].p.distance(p) } ?: return null
        return i to n[i].p.distance(p)
    }

    /** A place on the line between two points: on the piece arriving at point [seg], at [t] along it. */
    data class OnLine(val seg: Int, val t: Double, val at: P2, val distance: Double)

    /**
     * The nearest place to [p] on the line, between points (the piece arriving at point
     * `seg`, from `seg - 1`; for a closed line seg 0 is the closing piece from the last point).
     */
    fun nearestOnLine(item: SketchItem, p: P2): OnLine? {
        val n = nodes(item)
        if (n.size < 2) return null
        var best: OnLine? = null
        val pieces = if (isClosed(item)) n.indices else 1 until n.size
        for (i in pieces) {
            val a = n[(i - 1 + n.size) % n.size]
            val b = n[i]
            val curved = i > 0 && b.c1 != null && b.c2 != null
            val steps = if (curved) 24 else 1
            var prev = a.p
            for (k in 1..steps) {
                val t1 = k.toDouble() / steps
                val q = if (curved) cubicAt(a.p, b.c1!!, b.c2!!, b.p, t1) else b.p
                val (d, u) = segmentDistance(p, prev, q)
                if (best == null || d < best.distance) {
                    val t = (k - 1 + u) / steps
                    best = OnLine(i, t, prev + (q - prev) * u, d)
                }
                prev = q
            }
        }
        return best
    }

    /**
     * Moves point [index] by [d]. With [reach] (page metres, measured along the line) the
     * points either side follow too, less the further away they are, so a stretch of line
     * bends smoothly instead of kinking at one point.
     */
    fun move(item: SketchItem, index: Int, d: P2, reach: Double = 0.0): SketchItem {
        val n = nodes(item)
        if (index !in n.indices) return item
        val w = weights(n, index, reach, isClosed(item))
        val out = n.mapIndexed { i, node ->
            val wi = w[i]
            val wPrev = if (i > 0) w[i - 1] else wi
            if (wi == 0.0 && wPrev == 0.0) return@mapIndexed node
            Node(
                node.p + d * wi,
                node.c1?.let { it + d * wPrev },
                node.c2?.let { it + d * wi },
                if (wi == 0.0) node.anchors else emptyList(),
            )
        }
        return withNodes(item, out)
    }

    /** How much each point follows a move of point [index]: 1 there, easing to 0 at [reach] along the line. */
    fun weights(n: List<Node>, index: Int, reach: Double, closed: Boolean): DoubleArray {
        val w = DoubleArray(n.size)
        w[index] = 1.0
        if (reach <= 0 || n.size < 2) return w
        val along = DoubleArray(n.size) { Double.POSITIVE_INFINITY }
        along[index] = 0.0
        fun walk(step: Int) {
            var s = 0.0
            var i = index
            for (k in 1 until n.size) {
                val j = i + step
                val jj = if (closed) (j + n.size) % n.size else j
                if (jj !in n.indices) break
                s += n[i].p.distance(n[jj].p)
                along[jj] = min(along[jj], s)
                i = jj
            }
        }
        walk(1); walk(-1)
        for (i in n.indices) if (i != index && along[i] < reach) w[i] = 0.5 * (1 + cos(PI * along[i] / reach))
        return w
    }

    /**
     * Adds a point on the line at [t] along the piece arriving at point [seg]; a curved piece
     * is split so the line keeps exactly its shape. Returns the new item and the new point's index.
     */
    fun insert(item: SketchItem, seg: Int, t: Double): Pair<SketchItem, Int> {
        val n = nodes(item)
        if (item is PointItem || n.size < 2) return item to 0
        val closingPiece = seg == 0 || seg >= n.size
        if (closingPiece) {
            if (!isClosed(item)) return item to 0
            // The straight closing piece from the last point back to the first: the new point goes at the end.
            val a = n.last().p; val b = n.first().p
            return withNodes(item, n + Node(a + (b - a) * t)) to n.size
        }
        val a = n[seg - 1]; val b = n[seg]
        val tt = t.coerceIn(0.05, 0.95)
        val out = ArrayList(n)
        if (b.c1 != null && b.c2 != null) {
            // de Casteljau: split the curve at tt into two curves that draw the same line.
            val p01 = lerp(a.p, b.c1, tt); val p12 = lerp(b.c1, b.c2, tt); val p23 = lerp(b.c2, b.p, tt)
            val p012 = lerp(p01, p12, tt); val p123 = lerp(p12, p23, tt)
            val m = lerp(p012, p123, tt)
            out[seg] = Node(b.p, p123, p23, b.anchors)
            out.add(seg, Node(m, p01, p012))
        } else {
            out.add(seg, Node(lerp(a.p, b.p, tt)))
        }
        return withNodes(item, out) to seg
    }

    /** Adds a point halfway between point [index] and the next one (or the one before, at the end). */
    fun insertAfter(item: SketchItem, index: Int): Pair<SketchItem, Int> {
        val n = nodes(item)
        return when {
            index + 1 < n.size -> insert(item, index + 1, 0.5)
            isClosed(item) -> insert(item, 0, 0.5)
            index > 0 -> insert(item, index, 0.5)
            else -> item to index
        }
    }

    fun canDelete(item: SketchItem): Boolean = item !is PointItem && nodes(item).size > minPoints(item)

    /** Takes point [index] out; the line joins its neighbours, curved if either piece was. */
    fun delete(item: SketchItem, index: Int): SketchItem {
        val n = nodes(item)
        if (!canDelete(item) || index !in n.indices) return item
        val out = ArrayList(n)
        when (index) {
            0 -> { out.removeAt(0); out[0] = out[0].copy(c1 = null, c2 = null) }
            n.lastIndex -> out.removeAt(n.lastIndex)
            else -> {
                val gone = n[index]; val next = n[index + 1]
                val curved = (gone.c1 != null && gone.c2 != null) || (next.c1 != null && next.c2 != null)
                out[index + 1] = if (!curved) next else {
                    val a = n[index - 1].p
                    Node(next.p, gone.c1 ?: lerp(a, gone.p, 1.0 / 3), next.c2 ?: lerp(next.p, gone.p, 1.0 / 3), next.anchors)
                }
                out.removeAt(index)
            }
        }
        return withNodes(item, out)
    }

    /** True where a line can be cut at point [index]: not at its ends, and only lines. */
    fun canSplit(item: SketchItem, index: Int): Boolean =
        item is LineItem && index in item.nodes.indices && (item.closed || (index > 0 && index < item.nodes.lastIndex))

    /**
     * Cuts a line at point [index]. An open line becomes two lines, the second with id 0 for
     * a new id; a closed line is opened there, so it starts and ends at that point.
     */
    fun split(item: LineItem, index: Int): List<LineItem> {
        if (!canSplit(item, index)) return listOf(item)
        val n = item.nodes
        if (item.closed) {
            // Start at the cut point, go once round, and end at it again. The closing piece
            // (last point back to the first) was straight, so the old first point arrives straight.
            val list = ArrayList<Node>(n.size + 1)
            list += n[index].copy(c1 = null, c2 = null)
            for (j in 1..n.size) {
                val k = (index + j) % n.size
                list += if (k == 0) n[0].copy(c1 = null, c2 = null) else n[k]
            }
            return listOf(item.copy(nodes = list, closed = false))
        }
        val a = n.subList(0, index + 1)
        val b = listOf(n[index].copy(c1 = null, c2 = null)) + n.subList(index + 1, n.size)
        return listOf(item.copy(nodes = a), item.copy(id = 0, nodes = b))
    }

    /** True when either piece meeting at point [index] is curved. */
    fun isSmooth(item: SketchItem, index: Int): Boolean {
        val n = nodes(item)
        if (index !in n.indices) return false
        val arriving = index > 0 && n[index].c1 != null
        val leaving = index + 1 < n.size && n[index + 1].c1 != null
        return arriving || leaving
    }

    /** Makes both pieces meeting at point [index] straight. */
    fun sharpen(item: SketchItem, index: Int): SketchItem {
        val n = nodes(item)
        if (item is PointItem || index !in n.indices) return item
        val out = n.mapIndexed { i, node -> if (i == index || i == index + 1) node.copy(c1 = null, c2 = null) else node }
        return withNodes(item, out)
    }

    /**
     * Makes the line pass smoothly through point [index]: both pieces meeting there become
     * curves whose handles line up across the point. Handles at the far ends are kept if the
     * pieces were already curved.
     */
    fun smooth(item: SketchItem, index: Int): SketchItem {
        val n = nodes(item)
        if (item is PointItem || index !in n.indices || n.size < 2) return item
        val p = n[index].p
        val prev = if (index > 0) n[index - 1].p else null
        val next = if (index + 1 < n.size) n[index + 1].p else null
        val dir = when {
            prev != null && next != null -> (next - prev).normalized()
            next != null -> (next - p).normalized()
            else -> (p - prev!!).normalized()
        }
        val out = ArrayList(n)
        if (prev != null) {
            val node = n[index]
            val len = p.distance(prev) / 3
            out[index] = node.copy(c1 = node.c1 ?: lerp(prev, p, 1.0 / 3), c2 = p - dir * len)
        }
        if (next != null) {
            val node = n[index + 1]
            val len = p.distance(next) / 3
            out[index + 1] = node.copy(c1 = p + dir * len, c2 = node.c2 ?: lerp(next, p, 1.0 / 3))
        }
        return withNodes(item, out)
    }

    private fun lerp(a: P2, b: P2, t: Double) = P2(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
}

/**
 * Ties to the legs only the points that have none (points the Edit tool moved or added);
 * every other point keeps its ties. With no legs the item is returned as it is.
 */
fun anchorLoose(item: SketchItem, legs: LegFrames): SketchItem {
    if (legs.frames.isEmpty()) return item
    fun tie(n: Node) = if (n.anchors.isEmpty()) n.copy(anchors = legs.anchor(n.p)) else n
    return when (item) {
        is LineItem -> item.copy(nodes = item.nodes.map(::tie))
        is AreaItem -> item.copy(nodes = item.nodes.map(::tie))
        is PointItem -> if (item.at.anchors.isNotEmpty()) item else {
            val at = tie(item.at)
            val primary = at.anchors.maxByOrNull { it.weight }?.let { legs.byShot[it.shot] }
            // Keep the symbol's turn as it is on the page; it now turns with its new leg.
            item.copy(at = at, legAngle = primary?.angleDeg ?: item.legAngle)
        }
    }
}
