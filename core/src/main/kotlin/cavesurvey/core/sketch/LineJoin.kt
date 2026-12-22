package cavesurvey.core.sketch

/**
 * Line continuation, as TopoDroid's "line continue/join": a new line started near the end of
 * another line of the same symbol becomes part of that line, and a new line ending near the
 * end of another one takes that one in too, so the two (or three) are one line.
 *
 * The line that was there keeps its id, its direction and so the side its ticks are drawn on;
 * a second line taken in at the far end is removed. The whole join is one change (one undo
 * step), and [Join.undo] gives the change that puts things back as they were drawn, for the
 * Unjoin button.
 */
object LineJoin {
    /** How near, in screen dp, a line must start or end to another line's end to join it. */
    const val SNAP_DP = 24

    /** One end of a line: its start ([atStart]) or its end. */
    data class End(val line: LineItem, val atStart: Boolean) {
        val node: Node get() = if (atStart) line.nodes.first() else line.nodes.last()
        val p: P2 get() = node.p
    }

    /**
     * A join worked out from a new stroke. [ops] makes it, [undo] puts back the lines as they
     * were and the new line as drawn (one change each). [at] is where the new line was joined,
     * for placing the Unjoin button.
     */
    data class Join(
        val joined: LineItem,
        val ops: List<SketchOp>,
        val undo: List<SketchOp>,
        val at: P2,
    ) {
        /** True while [joined] is still in the sketch unchanged (it has not been undone or edited). */
        fun current(items: Collection<SketchItem>): Boolean {
            val now = items.firstOrNull { it.id == joined.id } as? LineItem ?: return false
            if (now.symbol != joined.symbol || now.nodes.size != joined.nodes.size) return false
            return now.nodes.indices.all { now.nodes[it].p.distance(joined.nodes[it].p) < 0.002 }
        }
    }

    /** Lines a new [symbol] line may join: same symbol, open, more than one point. */
    fun joinable(item: SketchItem, symbol: String): Boolean =
        item is LineItem && item.symbol == symbol && !item.closed && item.nodes.size >= 2

    /** The end of a joinable line nearest [p], if it is within [tol] page metres. */
    fun nearestEnd(items: Collection<SketchItem>, p: P2, symbol: String, tol: Double, skip: Long? = null): End? {
        var best: End? = null
        var bestD = tol
        for (it in items) {
            if (it.id == skip || !joinable(it, symbol)) continue
            val line = it as LineItem
            for (atStart in listOf(false, true)) {
                val e = End(line, atStart)
                val d = e.p.distance(p)
                if (d <= bestD) { bestD = d; best = e }
            }
        }
        return best
    }

    /**
     * Works out the join for a new line of [symbol] drawn as [drawn] (its nodes after the
     * line style), with the pen put down at [penDown] and lifted at [penUp]. [tie] ties a new
     * point to the legs. Null when neither end is near another line's end.
     */
    fun plan(
        items: Collection<SketchItem>,
        symbol: String,
        ink: Ink,
        drawn: List<Node>,
        penDown: P2,
        penUp: P2,
        tol: Double,
        tie: (P2) -> List<LegAnchor> = { emptyList() },
    ): Join? {
        if (drawn.size < 2) return null
        val a = nearestEnd(items, penDown, symbol, tol)
        val b = nearestEnd(items, penUp, symbol, tol, skip = a?.line?.id)
        if (a == null && b == null) return null
        // The new points are tied to the legs; the ones already drawn keep their ties.
        val fresh = drawn.map { it.copy(anchors = tie(it.p)) }
        var nodes: List<Node>
        val base: LineItem
        // Whether the new line's last point is at the end (tail) of the nodes built so far.
        val newEndAtTail: Boolean
        if (a != null) {
            base = a.line
            if (!a.atStart) {
                nodes = concat(base.nodes, snapFirst(fresh, base.nodes.last()))
                newEndAtTail = true
            } else {
                nodes = concat(reverse(snapFirst(fresh, base.nodes.first())), base.nodes)
                newEndAtTail = false
            }
        } else {
            base = b!!.line
            if (b.atStart) {
                nodes = concat(snapLast(fresh, base.nodes.first()), base.nodes)
                newEndAtTail = false
            } else {
                nodes = concat(base.nodes, reverse(snapLast(fresh, base.nodes.last())))
                newEndAtTail = true
            }
        }
        val second = if (a != null) b else null
        if (second != null) {
            nodes = if (newEndAtTail) {
                val snapped = snapLast(nodes, second.node)
                concat(snapped, if (second.atStart) second.line.nodes else reverse(second.line.nodes))
            } else {
                val snapped = snapFirst(nodes, second.node)
                concat(if (second.atStart) reverse(second.line.nodes) else second.line.nodes, snapped)
            }
        }
        val joined = base.copy(nodes = nodes)
        val ops = buildList {
            add(SketchOp.Replace(joined))
            if (second != null) add(SketchOp.Remove(second.line.id))
        }
        val asDrawn = LineItem(0, symbol, ink, fresh)
        val undo = buildList {
            add(SketchOp.Replace(base))
            if (second != null) add(SketchOp.Add(second.line))
            add(SketchOp.Add(asDrawn))
        }
        val at = a?.p ?: b!!.p
        return Join(joined, ops, undo, at)
    }

    /** The points in the other direction; curves are kept, their handles swapped. */
    fun reverse(nodes: List<Node>): List<Node> {
        val n = nodes.size
        return List(n) { k ->
            val src = nodes[n - 1 - k]
            if (k == 0) Node(src.p, anchors = src.anchors)
            else { val arrive = nodes[n - k]; Node(src.p, arrive.c2, arrive.c1, src.anchors) }
        }
    }

    /** [a] then [b], where [b] starts where [a] ends: the shared point is kept once. */
    private fun concat(a: List<Node>, b: List<Node>): List<Node> = a + b.drop(1)

    /** Moves the first point onto [to] (taking its ties), with the curve handle next to it. */
    private fun snapFirst(nodes: List<Node>, to: Node): List<Node> {
        val d = to.p - nodes[0].p
        return nodes.mapIndexed { i, n ->
            when (i) {
                0 -> Node(to.p, anchors = to.anchors)
                1 -> n.copy(c1 = n.c1?.let { it + d })
                else -> n
            }
        }
    }

    /** Moves the last point onto [to] (taking its ties), with the curve handle next to it. */
    private fun snapLast(nodes: List<Node>, to: Node): List<Node> {
        val last = nodes.size - 1
        val d = to.p - nodes[last].p
        return nodes.mapIndexed { i, n -> if (i == last) Node(to.p, n.c1, n.c2?.let { it + d }, to.anchors) else n }
    }
}
