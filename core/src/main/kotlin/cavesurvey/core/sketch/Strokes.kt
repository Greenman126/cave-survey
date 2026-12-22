package cavesurvey.core.sketch

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos

import kotlin.math.round
import kotlin.math.sin

/**
 * How a finished stroke is turned into a line, as in topodroid-sketch's line styles
 * (TDSetting LINE_STYLE_*, DrawingPointLineFilter).
 */
enum class LineStyle(val word: String, val label: String) {
    /** Every sampled point kept ("one"). */
    FINE("fine", "Fine"),
    /** Fitted with smooth curves (Bezier). */
    SMOOTH("smooth", "Smooth"),
    /** Fewer points, same shape (weeding). */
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
 * A preset: a line style and how far apart, in screen dp, the pen's points are taken
 * ("line segment"). topodroid-sketch's four factory presets are [DEFAULTS].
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

/** A line weight slot: topodroid-sketch's "sketch styles" Thin, Standard and Thick. */
data class WeightSlot(val name: String, val weight: Double, val pointScale: Double = 1.0, val opacity: Double = 1.0, val color: Int? = null) {
    companion object {
        val DEFAULTS = listOf(WeightSlot("Thin", 1.0), WeightSlot("Standard", 2.0), WeightSlot("Thick", 5.0))
    }
}

object StrokeFilter {
    /** topodroid-sketch's mLineEnds: points dropped from each end of a stroke, which removes the hook a pen makes. */
    const val LINE_ENDS = 3
    /** Bezier fit accuracy and corner length, topodroid-sketch's mLineAccuracy and mLineCorner, in metres. */
    const val ACCURACY_M = 1.0 / 20
    const val CORNER_M = 20.0 / 20
    /** Weeding (Simplified) distance, mWeedDistance. */
    const val WEED_M = 0.5 / 20 * 4

    /**
     * Turns the pen's points (page metres) into line nodes for [style]. Returns null when the
     * stroke is too short to keep.
     */
    fun apply(raw: List<P2>, style: LineStyle, closed: Boolean = false): List<Node>? {
        val pts = dedupe(raw)
        if (pts.size < 2) return null
        val trimmed = if (closed) pts else dropEnds(pts, LINE_ENDS)
        return when (style) {
            LineStyle.FINE -> trimmed.map { Node(it) }
            LineStyle.STRAIGHT -> listOf(Node(trimmed.first()), Node(trimmed.last()))
            LineStyle.SNAP_22, LineStyle.SNAP_45, LineStyle.SNAP_90 -> {
                val a = trimmed.first()
                listOf(Node(a), Node(snapEnd(a, trimmed.last(), style.snapDegrees)))
            }
            LineStyle.SIMPLIFIED -> douglasPeucker(trimmed, WEED_M).map { Node(it) }
            LineStyle.SMOOTH -> bezier(trimmed)
        }.takeIf { it.size >= 2 && it.first().p.distance(it.last().p) + pathLength(it) > 1e-3 }
    }

    /** Area outlines: Smooth and Simplified as for lines; every other style keeps all points. */
    fun applyArea(raw: List<P2>, style: LineStyle): List<Node>? {
        val pts = dedupe(raw)
        if (pts.size < 3) return null
        val nodes = when (style) {
            LineStyle.SMOOTH -> bezier(pts)
            LineStyle.SIMPLIFIED -> douglasPeucker(pts, WEED_M).map { Node(it) }
            else -> pts.map { Node(it) }
        }
        return nodes.takeIf { it.size >= 3 }
    }

    /** topodroid-sketch's dropEndPoints: drops [n] points from each end while at least 4 stay. */
    fun dropEnds(pts: List<P2>, n: Int): List<P2> {
        if (pts.size < n + 4) return pts
        var first = 0
        var last = pts.size - 1
        var k = n
        while (k > 0 && last - first > 3) { first++; last--; k-- }
        return pts.subList(first, last + 1)
    }

    fun snapEnd(a: P2, b: P2, degrees: Double): P2 {
        val d = b - a
        val len = d.length
        if (len <= 0 || degrees <= 0) return b
        val ang = atan2(d.y, d.x) * 180 / PI
        val snapped = degrees * round(ang / degrees) * PI / 180
        return P2(a.x + len * cos(snapped), a.y + len * sin(snapped))
    }

    private fun dedupe(raw: List<P2>): List<P2> {
        val out = ArrayList<P2>(raw.size)
        for (p in raw) if (p.x.isFinite() && p.y.isFinite() && (out.isEmpty() || out.last().distance(p) > 1e-6)) out += p
        return out
    }

    private fun pathLength(n: List<Node>): Double { var s = 0.0; for (i in 1 until n.size) s += n[i].p.distance(n[i - 1].p); return s }

    fun douglasPeucker(pts: List<P2>, tol: Double): List<P2> {
        if (pts.size < 3) return pts
        val keep = BooleanArray(pts.size)
        keep[0] = true; keep[pts.size - 1] = true
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.addLast(0 to pts.size - 1)
        while (stack.isNotEmpty()) {
            val (a, b) = stack.removeLast()
            var best = -1.0; var at = -1
            for (i in a + 1 until b) {
                val d = segmentDistance(pts[i], pts[a], pts[b]).first
                if (d > best) { best = d; at = i }
            }
            if (at > 0 && best > tol) { keep[at] = true; stack.addLast(a to at); stack.addLast(at to b) }
        }
        return pts.filterIndexed { i, _ -> keep[i] }
    }

    // ------------------------------------------------------------------------------
    // Curve fitting: a port of TopoDroid's BezierInterpolator (Philip Schneider's method
    // from Graphics Gems), with its corner finder and anti-spike rule.

    fun bezier(d: List<P2>): List<Node> {
        if (d.size < 2) return d.map { Node(it) }
        val curves = ArrayList<Array<P2>>()
        val corners = findCorners(d, CORNER_M)
        var i1 = corners[0]
        for (k in 1 until corners.size) {
            val i2 = corners[k]
            if (i2 > i1) fitCubic(d, i1, i2, leftTangent(d, i1), rightTangent(d, i2), ACCURACY_M * ACCURACY_M, curves)
            i1 = i2
        }
        if (curves.isEmpty()) return listOf(Node(d.first()), Node(d.last()))
        val out = ArrayList<Node>(curves.size + 1)
        out += Node(curves[0][0])
        for (c in curves) out += Node(c[3], c[1], c[2])
        return out
    }

    private fun leftTangent(d: List<P2>, end: Int) = (d[minOf(end + 1, d.size - 1)] - d[end]).normalized()
    private fun rightTangent(d: List<P2>, end: Int) = (d[maxOf(end - 1, 0)] - d[end]).normalized()
    private fun centerTangent(d: List<P2>, c: Int): P2 {
        val v1 = d[c - 1] - d[c]; val v2 = d[c] - d[c + 1]
        return P2((v1.x + v2.x) / 2, (v1.y + v2.y) / 2).normalized()
    }

    private fun fitCubic(d: List<P2>, first: Int, last: Int, t1: P2, t2: P2, error: Double, out: MutableList<Array<P2>>) {
        val n = last - first + 1
        val bf = d[first]; val bl = d[last]
        if (n < 2) return
        if (n == 2) {
            val dist = bl.distance(bf) / 3
            out += arrayOf(bf, bf + t1 * dist, bl + t2 * dist, bl)
            return
        }
        val u = chordParams(d, first, last)
        var curve = generate(d, first, last, u, t1, t2)
        var (maxErr, split) = maxError(curve, d, first, last, u)
        if (maxErr < error) { out += curve; return }
        if (maxErr < error * 4) {
            repeat(4) {
                for (i in first..last) u[i - first] = newton(curve, d[i], u[i - first])
                curve = generate(d, first, last, u, t1, t2)
                val r = maxError(curve, d, first, last, u)
                maxErr = r.first; split = r.second
                if (maxErr < error) { out += curve; return }
            }
        }
        if (split <= first || split >= last) { out += curve; return }
        val tc = centerTangent(d, split)
        fitCubic(d, first, split, t1, tc, error, out)
        fitCubic(d, split, last, tc * -1.0, t2, error, out)
    }

    private fun chordParams(d: List<P2>, first: Int, last: Int): DoubleArray {
        val u = DoubleArray(last - first + 1)
        for (i in first + 1..last) u[i - first] = u[i - first - 1] + d[i].distance(d[i - 1])
        val den = u[last - first]
        if (den > 0) for (i in 1 until u.size) u[i] /= den
        return u
    }

    private fun generate(d: List<P2>, first: Int, last: Int, u: DoubleArray, t1: P2, t2: P2): Array<P2> {
        var c00 = 0.0; var c01 = 0.0; var c11 = 0.0; var x0 = 0.0; var x1 = 0.0
        val bf = d[first]; val bl = d[last]
        for (i in u.indices) {
            val t = u[i]; val s = 1 - t
            val b0 = s * s * s; val b1 = 3 * t * s * s; val b2 = 3 * t * t * s; val b3 = t * t * t
            val a0 = t1 * b1; val a1 = t2 * b2
            c00 += a0.dot(a0); c01 += a0.dot(a1); c11 += a1.dot(a1)
            val tmp = d[first + i] - (bf * b0 + bf * b1 + bl * b2 + bl * b3)
            x0 += a0.dot(tmp); x1 += a1.dot(tmp)
        }
        var det = c00 * c11 - c01 * c01
        if (det == 0.0) det = c00 * c11 * 1e-8
        var al = if (det != 0.0) (x0 * c11 - x1 * c01) / det else 0.0
        var ar = if (det != 0.0) (c00 * x1 - c01 * x0) / det else 0.0
        if (!al.isFinite() || !ar.isFinite() || al < 0.01 * 0.05 || ar < 0.01 * 0.05) {
            val dist = bl.distance(bf) / 3
            return arrayOf(bf, bf + t1 * dist, bl + t2 * dist, bl)
        }
        // Heuristic against spikes, as in TopoDroid.
        var dfl = bf.distance(bl) * 0.66
        val alr = al + ar
        if (alr > dfl) { dfl /= alr; al *= dfl; ar *= dfl }
        return arrayOf(bf, bf + t1 * al, bl + t2 * ar, bl)
    }

    private fun maxError(c: Array<P2>, d: List<P2>, first: Int, last: Int, u: DoubleArray): Pair<Double, Int> {
        var split = (last - first + 1) / 2 + first
        var best = 0.0
        for (i in first + 1 until last) {
            val p = cubicAt(c[0], c[1], c[2], c[3], u[i - first])
            val v = p - d[i]
            val dist = v.dot(v)
            if (dist >= best) { best = dist; split = i }
        }
        return best to split
    }

    private fun newton(c: Array<P2>, p: P2, u: Double): Double {
        val q1 = Array(3) { (c[it + 1] - c[it]) * 3.0 }
        val q2 = Array(2) { (q1[it + 1] - q1[it]) * 2.0 }
        val qu = cubicAt(c[0], c[1], c[2], c[3], u)
        val s = 1 - u
        val q1u = q1[0] * (s * s) + q1[1] * (2 * s * u) + q1[2] * (u * u)
        val q2u = q2[0] * s + q2[1] * u
        val num = (qu.x - p.x) * q1u.x + (qu.y - p.y) * q1u.y
        val den = q1u.x * q1u.x + q1u.y * q1u.y + (qu.x - p.x) * q2u.x + (qu.y - p.y) * q2u.y
        if (den == 0.0) return u
        val r = u - num / den
        return if (r.isFinite()) r.coerceIn(0.0, 1.0) else u
    }

    /** TopoDroid's corner finder: indices where the stroke turns sharply within [lenThr]. */
    private fun findCorners(d: List<P2>, lenThr: Double): List<Int> {
        val n = d.size
        val low = lenThr * 1.6; val high = lenThr * 2.0
        val dist = DoubleArray(n)
        for (k in 1 until n) dist[k] = d[k].distance(d[k - 1])
        val ngh = IntArray(n) { n }
        var len = 0.0
        var k2 = 0
        var k1 = 0
        outer@ while (k1 < n) {
            len -= dist[k1]
            while (len < lenThr) {
                k2++
                if (k2 == n) { while (k1 < n) { ngh[k1] = n; k1++ }; break@outer }
                len += dist[k2]
            }
            ngh[k1] = k2
            k1++
        }
        val corners = arrayListOf(0)
        var kc = 0; var kGap = 0; var dc = 0.0; var inCorner = false
        for (i in 0 until n) {
            val k0 = ngh[i]
            if (k0 == n) break
            val j = ngh[k0]
            if (j == n) break
            val d0 = d[i].distance(d[j])
            if (d0 < low) {
                if (!inCorner) { inCorner = true; dc = d0; kc = k0 } else if (d0 < dc) { dc = d0; kc = k0 }
            } else if (d0 > high) {
                inCorner = false
                if (kc > kGap) { corners += kc; kGap = k0 }
            }
        }
        if (inCorner && kc > kGap) corners += kc
        if (corners.last() != n - 1) corners += n - 1
        return corners.distinct().sorted()
    }

}
