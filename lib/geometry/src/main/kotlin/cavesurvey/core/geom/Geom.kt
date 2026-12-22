package cavesurvey.core.geom

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A point on the sketch page, in metres. Sketches use screen axes, like SVG and
 * Android's canvas: x to the right, y DOWN. On the plan x is east and y is south (minus
 * north); on the extended profile x is the distance along and y is minus the height.
 */
data class P2(val x: Double, val y: Double) {
    operator fun plus(o: P2) = P2(x + o.x, y + o.y)
    operator fun minus(o: P2) = P2(x - o.x, y - o.y)
    operator fun times(k: Double) = P2(x * k, y * k)
    fun dot(o: P2) = x * o.x + y * o.y
    val length: Double get() = hypot(x, y)
    fun distance(o: P2) = hypot(x - o.x, y - o.y)
    fun normalized(): P2 { val l = length; return if (l > 0) P2(x / l, y / l) else this }

    companion object { val ZERO = P2(0.0, 0.0) }
}

/** One drawing command of a path, like Android's Path or SVG's d attribute. */
sealed interface Seg {
    data class MoveTo(val p: P2) : Seg
    data class LineTo(val p: P2) : Seg
    data class CubicTo(val c1: P2, val c2: P2, val p: P2) : Seg
    data object Close : Seg
}

/** x' = a·x + c·y + e,  y' = b·x + d·y + f (the same layout as SVG's matrix()). */
data class Affine(val a: Double, val b: Double, val c: Double, val d: Double, val e: Double, val f: Double) {
    fun map(p: P2) = P2(a * p.x + c * p.y + e, b * p.x + d * p.y + f)

    /** This transform applied after [o]. */
    fun after(o: Affine) = Affine(
        a * o.a + c * o.b, b * o.a + d * o.b,
        a * o.c + c * o.d, b * o.c + d * o.d,
        a * o.e + c * o.f + e, b * o.e + d * o.f + f,
    )

    companion object {
        val IDENTITY = Affine(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        fun translate(x: Double, y: Double) = Affine(1.0, 0.0, 0.0, 1.0, x, y)
        fun scale(sx: Double, sy: Double = sx) = Affine(sx, 0.0, 0.0, sy, 0.0, 0.0)
        fun rotate(radians: Double): Affine { val c = cos(radians); val s = sin(radians); return Affine(c, s, -s, c, 0.0, 0.0) }
    }
}

/** A path made of [Seg]s. Circles are stored as four cubic curves. */
class Path2(val segs: List<Seg>) {
    val isEmpty: Boolean get() = segs.none { it !is Seg.MoveTo && it !is Seg.Close }

    fun transform(t: Affine) = Path2(segs.map {
        when (it) {
            is Seg.MoveTo -> Seg.MoveTo(t.map(it.p))
            is Seg.LineTo -> Seg.LineTo(t.map(it.p))
            is Seg.CubicTo -> Seg.CubicTo(t.map(it.c1), t.map(it.c2), t.map(it.p))
            Seg.Close -> Seg.Close
        }
    })

    /** Mirror in the x axis (y → −y). */
    fun mirrorY() = transform(Affine.scale(1.0, -1.0))

    /** Bounds of every point and control point, or null for an empty path. */
    fun bounds(): Box? {
        var b: Box? = null
        fun add(p: P2) { b = b?.include(p) ?: Box(p.x, p.y, p.x, p.y) }
        for (s in segs) when (s) {
            is Seg.MoveTo -> add(s.p)
            is Seg.LineTo -> add(s.p)
            is Seg.CubicTo -> { add(s.c1); add(s.c2); add(s.p) }
            Seg.Close -> {}
        }
        return b
    }

    /** The path as polylines, curves flattened to within about [tolerance] metres. */
    fun flatten(tolerance: Double = 0.002): List<Contour> {
        val out = ArrayList<Contour>()
        var cur = ArrayList<P2>()
        var last = P2.ZERO
        var start = P2.ZERO
        fun flush(closed: Boolean) {
            if (cur.size >= 2) out += Contour(cur, closed)
            cur = ArrayList()
        }
        for (s in segs) when (s) {
            is Seg.MoveTo -> { flush(false); cur.add(s.p); last = s.p; start = s.p }
            is Seg.LineTo -> { if (cur.isEmpty()) cur.add(last); cur.add(s.p); last = s.p }
            is Seg.CubicTo -> {
                if (cur.isEmpty()) cur.add(last)
                val n = cubicSteps(last, s.c1, s.c2, s.p, tolerance)
                for (i in 1..n) cur.add(cubicAt(last, s.c1, s.c2, s.p, i.toDouble() / n))
                last = s.p
            }
            Seg.Close -> { flush(true); last = start }
        }
        flush(false)
        return out
    }

    companion object {
        val EMPTY = Path2(emptyList())

        /** A circle as four cubic curves, counter-clockwise like Android's addCircle(CCW). */
        fun circle(cx: Double, cy: Double, r: Double): List<Seg> {
            val k = 0.5522847498 * r
            return listOf(
                Seg.MoveTo(P2(cx + r, cy)),
                Seg.CubicTo(P2(cx + r, cy - k), P2(cx + k, cy - r), P2(cx, cy - r)),
                Seg.CubicTo(P2(cx - k, cy - r), P2(cx - r, cy - k), P2(cx - r, cy)),
                Seg.CubicTo(P2(cx - r, cy + k), P2(cx - k, cy + r), P2(cx, cy + r)),
                Seg.CubicTo(P2(cx + k, cy + r), P2(cx + r, cy + k), P2(cx + r, cy)),
                Seg.Close,
            )
        }

        fun polyline(points: List<P2>, closed: Boolean = false): Path2 {
            if (points.isEmpty()) return EMPTY
            val s = ArrayList<Seg>(points.size + 1)
            s += Seg.MoveTo(points[0])
            for (i in 1 until points.size) s += Seg.LineTo(points[i])
            if (closed) s += Seg.Close
            return Path2(s)
        }
    }
}

data class Contour(val points: List<P2>, val closed: Boolean)

data class Box(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    fun include(p: P2) = Box(min(left, p.x), min(top, p.y), max(right, p.x), max(bottom, p.y))
    fun union(o: Box) = Box(min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom))
    fun inset(d: Double) = Box(left + d, top + d, right - d, bottom - d)
    val width: Double get() = right - left
    val height: Double get() = bottom - top
    val centerX: Double get() = (left + right) / 2
    fun intersects(o: Box) = left <= o.right && o.left <= right && top <= o.bottom && o.top <= bottom
    fun contains(p: P2) = p.x in left..right && p.y in top..bottom
}

fun cubicAt(p0: P2, c1: P2, c2: P2, p3: P2, t: Double): P2 {
    val u = 1 - t
    val a = u * u * u; val b = 3 * u * u * t; val c = 3 * u * t * t; val d = t * t * t
    return P2(a * p0.x + b * c1.x + c * c2.x + d * p3.x, a * p0.y + b * c1.y + c * c2.y + d * p3.y)
}

/**
 * The distance from [p] to the path, measured on the same polyline [Path2.flatten] gives for
 * [tolerance] (closed contours include their closing piece), without building that polyline.
 * Hit tests call this for every item under a finger, so it avoids making lists.
 */
fun Path2.distanceTo(p: P2, tolerance: Double = 0.002): Double {
    var best = Double.POSITIVE_INFINITY
    var count = 0
    var first = P2.ZERO
    var prev = P2.ZERO
    var last = P2.ZERO
    var start = P2.ZERO
    fun add(q: P2) {
        if (count == 0) first = q else best = min(best, segmentDistance(p, prev, q).first)
        prev = q
        count++
    }
    fun flush(closed: Boolean) {
        if (closed && count >= 2) best = min(best, segmentDistance(p, prev, first).first)
        count = 0
    }
    for (s in segs) when (s) {
        is Seg.MoveTo -> { flush(false); add(s.p); last = s.p; start = s.p }
        is Seg.LineTo -> { if (count == 0) add(last); add(s.p); last = s.p }
        is Seg.CubicTo -> {
            if (count == 0) add(last)
            val n = cubicSteps(last, s.c1, s.c2, s.p, tolerance)
            for (i in 1..n) add(cubicAt(last, s.c1, s.c2, s.p, i.toDouble() / n))
            last = s.p
        }
        Seg.Close -> { flush(true); last = start }
    }
    return best
}

private fun cubicSteps(p0: P2, c1: P2, c2: P2, p3: P2, tol: Double): Int {
    val len = p0.distance(c1) + c1.distance(c2) + c2.distance(p3)
    return (sqrt(len / max(tol, 1e-6)) * 1.2).toInt().coerceIn(2, 64)
}

/**
 * Walks along a polyline by distance, like Android's PathMeasure: position and unit tangent
 * at any distance from the start.
 */
class Measure(val points: List<P2>) {
    private val cum = DoubleArray(points.size)
    val length: Double

    init {
        var s = 0.0
        for (i in 1 until points.size) { s += points[i].distance(points[i - 1]); cum[i] = s }
        length = s
    }

    /** Position and unit tangent at [distance], or null when the line has no length there. */
    fun posTan(distance: Double): Pair<P2, P2>? {
        if (points.size < 2 || length <= 0) return null
        val d = distance.coerceIn(0.0, length)
        var lo = 0; var hi = points.size - 1
        while (hi - lo > 1) { val mid = (lo + hi) / 2; if (cum[mid] <= d) lo = mid else hi = mid }
        // Skip zero-length pieces so the tangent is always defined.
        var i = lo
        while (i < points.size - 2 && cum[i + 1] - cum[i] <= 1e-12) i++
        while (i > 0 && cum[i + 1] - cum[i] <= 1e-12) i--
        val a = points[i]; val b = points[i + 1]
        val segLen = cum[i + 1] - cum[i]
        if (segLen <= 1e-12) return null
        val t = ((d - cum[i]) / segLen).coerceIn(0.0, 1.0)
        val tan = P2((b.x - a.x) / segLen, (b.y - a.y) / segLen)
        return P2(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t) to tan
    }
}

fun angleOf(v: P2) = atan2(v.y, v.x)

/** Shortest distance from [p] to the segment [a]–[b], and the clamped position along it (0..1). */
fun segmentDistance(p: P2, a: P2, b: P2): Pair<Double, Double> {
    val ab = b - a
    val l2 = ab.dot(ab)
    val t = if (l2 <= 0) 0.0 else ((p - a).dot(ab) / l2).coerceIn(0.0, 1.0)
    return (a + ab * t).distance(p) to t
}
