package cavesurvey.core.sketch

import cavesurvey.core.plot.Layout
import cavesurvey.core.plot.Profile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import cavesurvey.core.geom.P2
import cavesurvey.core.geom.angleOf
import cavesurvey.core.geom.segmentDistance

/**
 * A leg on the sketch page: its permanent shot id and its two ends, in page metres.
 *
 * A [mirrored] leg is a profile leg drawn right to left. Its normal and angle are those of the
 * same leg drawn left to right, mirrored, so when a leg's extend is turned round the drawing
 * on it flips over sideways and the roof stays above the floor.
 */
data class LegFrame(val shot: Long, val a: P2, val b: P2, val mirrored: Boolean = false) {
    val length: Double get() = a.distance(b)
    val dir: P2 get() = (b - a).normalized()
    /** Unit normal: the side a positive offset is on. */
    val normal: P2 get() = dir.let { if (mirrored) P2(it.y, -it.x) else P2(-it.y, it.x) }
    val angleDeg: Double get() = (if (mirrored) angleOf(a - b) else angleOf(b - a)) * 180 / PI
}

/**
 * The legs a sketch can tie its strokes to, worked out from the survey's station positions
 * (Survex's, or the quick traverse's until Survex has run). Each leg is known by the smallest
 * id of the shots it came from, which never changes, so renaming a station changes nothing.
 */
class LegFrames(val frames: List<LegFrame>) {
    val byShot: Map<Long, LegFrame> = frames.associateBy { it.shot }

    /**
     * Ties [p] to the nearest leg, and near a junction to up to two more, weighted by
     * closeness, so a line bends smoothly where legs meet instead of kinking.
     */
    fun anchor(p: P2): List<LegAnchor> {
        if (frames.isEmpty()) return emptyList()
        // The three nearest legs, the earlier leg first on a tie (as a stable sort would give),
        // found in one pass rather than by sorting every leg for every point.
        val near = ArrayList<Pair<LegFrame, Double>>(4)
        for (f in frames) {
            val d = segmentDistance(p, f.a, f.b).first
            if (near.size == 3 && d >= near[2].second) continue
            var i = near.size
            while (i > 0 && near[i - 1].second > d) i--
            near.add(i, f to d)
            if (near.size > 3) near.removeAt(3)
        }
        val d1 = near[0].second
        val chosen = near.filter { it.second <= 2 * d1 + 0.5 }
        val raw = chosen.map { 1.0 / (it.second * it.second + 0.04) }
        val sum = raw.sum()
        return chosen.mapIndexed { i, (f, _) ->
            val v = p - f.a
            val t = v.dot(f.b - f.a) / (f.length * f.length)
            LegAnchor(f.shot, t, v.dot(f.normal), raw[i] / sum)
        }.let { list ->
            // Round the weights the way the file does, keeping their sum at 1.
            val rounded = list.map { it.copy(weight = ItemCodec.num(it.weight, 3).toDouble()) }
            val fix = 1.0 - rounded.sumOf { it.weight }
            rounded.mapIndexed { i, a -> if (i == 0) a.copy(weight = ItemCodec.num(a.weight + fix, 3).toDouble()) else a }
        }
    }

    /** Where anchors put a point now, or null when none of their legs exist any more. */
    fun place(anchors: List<LegAnchor>): P2? {
        var x = 0.0; var y = 0.0; var w = 0.0
        for (a in anchors) {
            val f = byShot[a.shot] ?: continue
            val p = f.a + (f.b - f.a) * a.t + f.normal * a.offset
            x += p.x * a.weight; y += p.y * a.weight; w += a.weight
        }
        return if (w > 0) P2(x / w, y / w) else null
    }

    companion object {
        val EMPTY = LegFrames(emptyList())

        fun plan(layout: Layout) = LegFrames(layout.legs.mapNotNull { l ->
            val shot = l.shotIds.minOrNull() ?: return@mapNotNull null
            LegFrame(shot, P2(l.start.x, -l.start.y), P2(l.end.x, -l.end.y)).takeIf { it.length > 1e-6 }
        }.distinctBy { it.shot })

        /**
         * [mirror] marks right-to-left legs as mirrored: on the extended profile a leg only runs
         * left because its extend was turned round. The projected profile leaves it off.
         */
        fun profile(profile: Profile, mirror: Boolean = true) = LegFrames(profile.legs.filter { !it.closesLoop }.mapNotNull { l ->
            val shot = l.shotIds.minOrNull() ?: return@mapNotNull null
            LegFrame(shot, P2(l.start.s, -l.start.z), P2(l.end.s, -l.end.z), mirrored = mirror && l.end.s < l.start.s)
                .takeIf { it.length > 1e-6 }
        }.distinctBy { it.shot })
    }
}

/** Ties a newly drawn item to the legs. */
fun anchorItem(item: SketchItem, legs: LegFrames): SketchItem {
    if (legs.frames.isEmpty()) return item
    fun tie(n: Node) = n.copy(anchors = legs.anchor(n.p))
    return when (item) {
        is LineItem -> item.copy(nodes = item.nodes.map(::tie))
        is AreaItem -> item.copy(nodes = item.nodes.map(::tie))
        is PointItem -> {
            val at = tie(item.at)
            val primary = at.anchors.maxByOrNull { it.weight }?.let { legs.byShot[it.shot] }
            item.copy(at = at, legAngle = primary?.angleDeg)
        }
    }
}

/**
 * What happens to a sketch when station positions change, usually because Survex closed a
 * loop. Every point follows the legs it was tied to; curve handles move with their point;
 * symbols keep their size and turn with their leg; pit ticks and the like are redrawn from
 * the moved line by the renderer, never stretched.
 */
object Relayout {
    /** Moves smaller than this are rounding, not a change. */
    const val SAME_M = 0.002
    /** Above this the person is shown the change before it is applied (rebuild plan: 5 cm). */
    const val PREVIEW_M = 0.05

    data class Result(
        /** Items that move, old and new. */
        val changes: List<Pair<SketchItem, SketchItem>>,
        /** The largest move of any point, in metres. */
        val maxShift: Double,
        /** Items whose legs are gone and were tied to the nearest remaining leg, marked for review. */
        val retied: Int,
    ) {
        val isEmpty: Boolean get() = changes.isEmpty()
        val needsPreview: Boolean get() = maxShift > PREVIEW_M || retied > 0
    }

    fun compute(items: Collection<SketchItem>, legs: LegFrames): Result {
        val changes = ArrayList<Pair<SketchItem, SketchItem>>()
        var maxShift = 0.0
        var retied = 0
        for (item in items) {
            var shift = 0.0
            var lost = false
            fun move(n: Node): Pair<Node, P2> {
                if (n.anchors.isEmpty()) return n to P2.ZERO
                val q = legs.place(n.anchors)
                if (q == null) {
                    // Its legs were deleted: tie it to the nearest leg left, where it is now.
                    lost = true
                    return n.copy(anchors = legs.anchor(n.p)) to P2.ZERO
                }
                val d = q - n.p
                if (d.length < SAME_M) return n to P2.ZERO
                shift = max(shift, d.length)
                return n.copy(p = q) to d
            }
            fun moveAll(nodes: List<Node>): List<Node> {
                val moved = nodes.map(::move)
                return moved.mapIndexed { i, (n, d) ->
                    // The first handle belongs to the previous point, the second to this one.
                    val dPrev = if (i > 0) moved[i - 1].second else d
                    if (n.c1 != null && n.c2 != null) n.copy(c1 = n.c1 + dPrev, c2 = n.c2 + d) else n
                }
            }
            val updated: SketchItem = when (item) {
                is LineItem -> item.copy(nodes = moveAll(item.nodes))
                is AreaItem -> item.copy(nodes = moveAll(item.nodes))
                is PointItem -> {
                    val (at, _) = move(item.at)
                    val primary = at.anchors.maxByOrNull { it.weight }?.let { legs.byShot[it.shot] }
                    val la = primary?.angleDeg
                    val old = item.legAngle
                    var turn = if (la != null && old != null) la - old else 0.0
                    while (turn > 180) turn -= 360
                    while (turn < -180) turn += 360
                    if (abs(turn) < 0.05) item.copy(at = at)
                    else item.copy(at = at, angle = normAngle(item.angle + turn), legAngle = la)
                }
            }.let { if (lost) it.withReview(true) else it }
            if (lost) retied++
            if (updated != item) {
                val n = ItemCodec.normalize(updated)
                if (n != item) { changes += item to n; maxShift = max(maxShift, shift) }
            }
        }
        return Result(changes, maxShift, retied)
    }

    private fun normAngle(a: Double): Double { var x = a % 360; if (x < 0) x += 360; return x }
}
