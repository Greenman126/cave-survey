package cavesurvey.core.sketch

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin
import cavesurvey.core.geom.P2
import cavesurvey.core.geom.cubicAt
import cavesurvey.core.geom.segmentDistance

/**
 * How a finished pen stroke becomes a line. The [word] is what the toolbar file stores.
 */
enum class LineStyle(val word: String, val label: String) {
    /** Every point the pen gave is kept. */
    FINE("fine", "Fine"),
    /** Fitted with smooth curves. */
    SMOOTH("smooth", "Smooth"),
    /** Fewer points, same shape. */
    SIMPLIFIED("simplified", "Simplified"),
    /** One straight piece from start to end. */
    STRAIGHT("straight", "Straight"),
    SNAP_22("snap22", "Snap 22.5°"),
    SNAP_45("snap45", "Snap 45°"),
    SNAP_90("snap90", "Snap 90°");

    val snapDegrees: Double get() = when (this) { SNAP_22 -> 22.5; SNAP_45 -> 45.0; SNAP_90 -> 90.0; else -> 0.0 }

    companion object { fun of(w: String) = entries.firstOrNull { it.word == w } }
}

/**
 * A preset: a line style and how far apart, in screen dp, the pen's points are taken. Four are
 * offered to start with, one for each way of drawing a line: freehand, smooth, straight and snapped.
 */
data class Preset(val name: String, val style: LineStyle, val segmentDp: Int) {
    companion object {
        val DEFAULTS = listOf(
            Preset("Fine", LineStyle.FINE, 1),
            Preset("Smooth", LineStyle.SMOOTH, 10),
            Preset("Straight", LineStyle.STRAIGHT, 5),
            Preset("Snap", LineStyle.SNAP_22, 10),
        )
    }
}

/** A line weight slot: a thin, a standard (a pen line on paper) and a thick ink to start with. */
data class WeightSlot(val name: String, val weight: Double, val pointScale: Double = 1.0, val opacity: Double = 1.0, val color: Int? = null) {
    companion object {
        val DEFAULTS = listOf(WeightSlot("Thin", 1.0), WeightSlot("Standard", 2.0), WeightSlot("Thick", 5.0))
    }
}

/**
 * Turns the pen's points (page metres) into line nodes.
 *
 * Every style first drops repeated points and a hook at either end: a pen often flicks
 * sideways as it lands or lifts, which shows as the last few points turning sharply away from
 * where the stroke was going.
 */
object StrokeFilter {
    /** At most this many points at an end can be a hook. */
    const val HOOK_POINTS = 4
    /** A turn sharper than this (degrees) at an end is a hook, not drawing. */
    const val HOOK_TURN_DEG = 60.0

    /** Smooth: how far, in page metres, the curves may stray from the pen's points. */
    const val SMOOTH_TOLERANCE_M = 0.05
    /** Smooth: a turn sharper than [CORNER_TURN_DEG] measured over this distance is kept as a corner. */
    const val CORNER_SPAN_M = 0.3
    const val CORNER_TURN_DEG = 55.0
    /** Simplified: points closer than this to the simpler line are left out. */
    const val SIMPLIFY_M = 0.1

    /**
     * Returns null when the stroke is too short to keep. [hookReach] is how far, in page metres,
     * from either end a hook may reach: the screen passes a few dp, so a line always starts
     * where the pen went down, however far apart a preset keeps its points.
     */
    fun apply(raw: List<P2>, style: LineStyle, closed: Boolean = false, hookReach: Double = Double.POSITIVE_INFINITY): List<Node>? {
        val clean = withoutRepeats(raw)
        if (clean.size < 2) return null
        val pts = if (closed) clean else withoutHooks(clean, hookReach)
        val nodes = when (style) {
            LineStyle.FINE -> pts.map { Node(it) }
            LineStyle.STRAIGHT -> listOf(Node(pts.first()), Node(pts.last()))
            LineStyle.SNAP_22, LineStyle.SNAP_45, LineStyle.SNAP_90 ->
                listOf(Node(pts.first()), Node(snapEnd(pts.first(), pts.last(), style.snapDegrees)))
            LineStyle.SIMPLIFIED -> simplify(pts, SIMPLIFY_M).map { Node(it) }
            LineStyle.SMOOTH -> smooth(pts)
        }
        if (nodes.size < 2) return null
        val reach = nodes.zipWithNext { a, b -> a.p.distance(b.p) }.sum()
        return nodes.takeIf { reach > 1e-3 }
    }

    /** Area outlines: Smooth and Simplified as for lines; every other style keeps all points. */
    fun applyArea(raw: List<P2>, style: LineStyle): List<Node>? {
        val pts = withoutRepeats(raw)
        if (pts.size < 3) return null
        val nodes = when (style) {
            LineStyle.SMOOTH -> smooth(pts)
            LineStyle.SIMPLIFIED -> simplify(pts, SIMPLIFY_M).map { Node(it) }
            else -> pts.map { Node(it) }
        }
        return nodes.takeIf { it.size >= 3 }
    }

    /** Moves the end of the line from [a] to [b] onto the nearest multiple of [degrees], keeping its length. */
    fun snapEnd(a: P2, b: P2, degrees: Double): P2 {
        val v = b - a
        val len = v.length
        if (len == 0.0 || degrees <= 0) return b
        val step = degrees * PI / 180
        val angle = round(atan2(v.y, v.x) / step) * step
        return P2(a.x + len * cos(angle), a.y + len * sin(angle))
    }

    private fun withoutRepeats(raw: List<P2>): List<P2> {
        val out = ArrayList<P2>(raw.size)
        for (p in raw) {
            if (!p.x.isFinite() || !p.y.isFinite()) continue
            if (out.isEmpty() || out.last().distance(p) > 1e-6) out += p
        }
        return out
    }

    // ------------------------------------------------------------------ hooks

    /**
     * Drops a hook from each end, no further than [reach] page metres from that end; strokes
     * too short to tell are left as they are.
     */
    fun withoutHooks(pts: List<P2>, reach: Double = Double.POSITIVE_INFINITY): List<P2> {
        if (pts.size < HOOK_POINTS * 2 + 2) return pts
        val start = hookLength(pts, reach)
        val end = hookLength(pts.asReversed(), reach)
        return pts.subList(start, pts.size - end)
    }

    /**
     * How many points at the start of [pts] form a hook. The stroke's own direction is taken
     * from the points just past the end zone; the hook is everything up to the last point in
     * the end zone where the stroke turns sharply against that direction.
     */
    private fun hookLength(pts: List<P2>, reach: Double): Int {
        val ahead = (pts[HOOK_POINTS * 2] - pts[HOOK_POINTS]).normalized()
        if (ahead.length == 0.0) return 0
        var cut = 0
        var along = 0.0
        for (i in 1..HOOK_POINTS) {
            along += pts[i].distance(pts[i - 1])
            if (along > reach) break
            val step = (pts[i] - pts[i - 1]).normalized()
            if (step.length > 0 && turnDegrees(step, ahead) > HOOK_TURN_DEG) cut = i
        }
        return cut
    }

    private fun turnDegrees(a: P2, b: P2): Double {
        val la = a.length; val lb = b.length
        if (la == 0.0 || lb == 0.0) return 0.0
        return acos((a.dot(b) / (la * lb)).coerceIn(-1.0, 1.0)) * 180 / PI
    }

    // ------------------------------------------------------------------ simplifying

    /**
     * Keeps the points needed for the line to stay within [tolerance] of every pen point: start
     * with the two ends, then keep adding the point that strays furthest until none strays
     * further than [tolerance].
     */
    fun simplify(pts: List<P2>, tolerance: Double): List<P2> {
        if (pts.size <= 2) return pts
        val keep = sortedSetOf(0, pts.size - 1)
        val pending = ArrayDeque(listOf(0 to pts.size - 1))
        while (pending.isNotEmpty()) {
            val (from, to) = pending.removeFirst()
            if (to - from < 2) continue
            var worst = -1
            var worstDist = tolerance
            for (i in from + 1 until to) {
                val d = segmentDistance(pts[i], pts[from], pts[to]).first
                if (d > worstDist) { worstDist = d; worst = i }
            }
            if (worst >= 0) {
                keep += worst
                pending += from to worst
                pending += worst to to
            }
        }
        return keep.map { pts[it] }
    }

    // ------------------------------------------------------------------ smooth curves

    /**
     * Fits smooth curves to the stroke. It is cut at its corners first, so a sharp turn stays
     * sharp; each piece between corners is then covered by as few cubic curves as keep within
     * [SMOOTH_TOLERANCE_M] of the pen's points, the curves meeting with matching directions.
     */
    fun smooth(pts: List<P2>): List<Node> {
        if (pts.size < 3) return pts.map { Node(it) }
        val out = arrayListOf(Node(pts[0]))
        val cuts = corners(pts)
        for (k in 1 until cuts.size) {
            val a = cuts[k - 1]; val b = cuts[k]
            if (b <= a) continue
            val piece = pts.subList(a, b + 1)
            CurveFit(piece, SMOOTH_TOLERANCE_M).fit(out)
        }
        return if (out.size >= 2) out else listOf(Node(pts.first()), Node(pts.last()))
    }

    /** The stroke's start, end and the points between where it turns sharply. */
    internal fun corners(pts: List<P2>): List<Int> {
        val along = DoubleArray(pts.size)
        for (i in 1 until pts.size) along[i] = along[i - 1] + pts[i].distance(pts[i - 1])
        // How sharply the stroke turns at each point, looking CORNER_SPAN_M back and ahead.
        val turn = DoubleArray(pts.size)
        var back = 0
        var ahead = 0
        for (i in pts.indices) {
            while (back < i && along[i] - along[back + 1] >= CORNER_SPAN_M) back++
            if (ahead < i) ahead = i
            while (ahead < pts.size - 1 && along[ahead] - along[i] < CORNER_SPAN_M) ahead++
            if (along[i] - along[back] < CORNER_SPAN_M * 0.5 || along[ahead] - along[i] < CORNER_SPAN_M * 0.5) continue
            turn[i] = turnDegrees(pts[i] - pts[back], pts[ahead] - pts[i])
        }
        // A corner is the sharpest point of each run of sharp turns.
        val out = arrayListOf(0)
        var i = 1
        while (i < pts.size - 1) {
            if (turn[i] < CORNER_TURN_DEG) { i++; continue }
            var best = i
            while (i < pts.size - 1 && turn[i] >= CORNER_TURN_DEG) { if (turn[i] > turn[best]) best = i; i++ }
            if (best - out.last() >= 2 && pts.size - 1 - best >= 2) out += best
        }
        out += pts.size - 1
        return out
    }

    /**
     * Cubic curves through one corner-free piece of a stroke. Each curve starts and ends on a
     * pen point and leaves and arrives along the stroke's own direction there; only how far
     * its two control points reach is worked out, by least squares. A curve that strays too far
     * is cut at its worst point into two.
     */
    private class CurveFit(val pts: List<P2>, val tolerance: Double) {
        private val along = DoubleArray(pts.size).also { for (i in 1 until pts.size) it[i] = it[i - 1] + pts[i].distance(pts[i - 1]) }

        fun fit(out: MutableList<Node>) {
            val last = pts.size - 1
            if (along[last] <= 0) return
            piece(0, last, direction(0, forward = true), direction(last, forward = false), out, depth = 0)
        }

        /** The stroke's direction at [i], from a short least-squares line through its neighbours. */
        private fun direction(i: Int, forward: Boolean): P2 {
            val span = tolerance * 4
            var j = i
            if (forward) { while (j < pts.size - 1 && along[j] - along[i] < span) j++ }
            else { while (j > 0 && along[i] - along[j] < span) j-- }
            val d = (pts[j] - pts[i]).normalized()
            return if (d.length > 0) d else (if (forward) pts.last() - pts[i] else pts.first() - pts[i]).normalized()
        }

        /** Direction through an inner point: along the stroke, from its neighbours on both sides. */
        private fun through(i: Int): P2 {
            val ahead = direction(i, forward = true)
            val behind = direction(i, forward = false)
            val d = (ahead - behind).normalized()
            return if (d.length > 0) d else ahead
        }

        private fun piece(a: Int, b: Int, leave: P2, arrive: P2, out: MutableList<Node>, depth: Int) {
            val p0 = pts[a]; val p3 = pts[b]
            if (b - a < 2) { out += straightCurve(p0, p3, leave, arrive); return }
            val t = DoubleArray(b - a + 1) { (along[a + it] - along[a]) / (along[b] - along[a]) }
            var curve = solve(a, b, t, leave, arrive)
            var (err, worst) = worstPoint(curve, a, b, t)
            // Moving each point's place on the curve to its nearest spot often saves a cut.
            var round = 0
            while (err > tolerance && err < tolerance * 3 && round < 3) {
                for (k in 1 until t.size - 1) t[k] = nearestT(p0, curve, pts[a + k], t[k])
                curve = solve(a, b, t, leave, arrive)
                val e = worstPoint(curve, a, b, t); err = e.first; worst = e.second
                round++
            }
            if (err <= tolerance || depth > 20 || worst <= a || worst >= b) { out += curve; return }
            val mid = through(worst)
            piece(a, worst, leave, mid * -1.0, out, depth + 1)
            piece(worst, b, mid, arrive, out, depth + 1)
        }

        /**
         * The curve from pts[a] to pts[b] leaving along [leave] and arriving back along [arrive]
         * (both pointing into the curve), with control point reaches chosen to fit the points
         * between in the least-squares sense.
         */
        private fun solve(a: Int, b: Int, t: DoubleArray, leave: P2, arrive: P2): Node {
            val p0 = pts[a]; val p3 = pts[b]
            // curve(t) = p0·B0 + (p0 + r1·leave)·B1 + (p3 + r2·arrive)·B2 + p3·B3; solve for r1, r2.
            var s11 = 0.0; var s12 = 0.0; var s22 = 0.0; var y1 = 0.0; var y2 = 0.0
            for (k in t.indices) {
                val u = t[k]; val w = 1 - u
                val b1 = 3 * u * w * w; val b2 = 3 * u * u * w
                val base = p0 * (w * w * w + b1) + p3 * (b2 + u * u * u)
                val r = pts[a + k] - base
                val g1 = leave * b1; val g2 = arrive * b2
                s11 += g1.dot(g1); s12 += g1.dot(g2); s22 += g2.dot(g2)
                y1 += g1.dot(r); y2 += g2.dot(r)
            }
            val det = s11 * s22 - s12 * s12
            val chord = p0.distance(p3)
            var r1 = if (abs(det) > 1e-12) (y1 * s22 - y2 * s12) / det else Double.NaN
            var r2 = if (abs(det) > 1e-12) (s11 * y2 - s12 * y1) / det else Double.NaN
            // Reaches that point backwards or are tiny give loops or kinks: fall back to a third of the chord.
            if (!r1.isFinite() || !r2.isFinite() || r1 < chord * 1e-3 || r2 < chord * 1e-3) return straightCurve(p0, p3, leave, arrive)
            // Reaches much longer than the chord make a curl; cap their sum.
            val cap = chord * 1.2
            if (r1 + r2 > cap) { val k = cap / (r1 + r2); r1 *= k; r2 *= k }
            return Node(p3, p0 + leave * r1, p3 + arrive * r2)
        }

        private fun straightCurve(p0: P2, p3: P2, leave: P2, arrive: P2): Node {
            val r = p0.distance(p3) / 3
            return Node(p3, p0 + leave * r, p3 + arrive * r)
        }

        private fun worstPoint(c: Node, a: Int, b: Int, t: DoubleArray): Pair<Double, Int> {
            var worst = (a + b) / 2
            var err = 0.0
            val p0 = pts[a]
            for (k in 1 until t.size - 1) {
                val d = cubicAt(p0, c.c1!!, c.c2!!, c.p, t[k]).distance(pts[a + k])
                if (d > err) { err = d; worst = a + k }
            }
            return err to worst
        }

        /** The parameter near [guess] where the curve comes closest to [p], by a narrowing search. */
        private fun nearestT(p0: P2, c: Node, p: P2, guess: Double): Double {
            var lo = (guess - 0.1).coerceAtLeast(0.0)
            var hi = (guess + 0.1).coerceAtMost(1.0)
            repeat(12) {
                val m1 = lo + (hi - lo) / 3; val m2 = hi - (hi - lo) / 3
                val d1 = cubicAt(p0, c.c1!!, c.c2!!, c.p, m1).distance(p)
                val d2 = cubicAt(p0, c.c1, c.c2, c.p, m2).distance(p)
                if (d1 < d2) hi = m2 else lo = m1
            }
            return (lo + hi) / 2
        }
    }
}
