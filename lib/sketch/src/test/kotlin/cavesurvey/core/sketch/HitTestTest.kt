package cavesurvey.core.sketch

import cavesurvey.core.geom.P2
import cavesurvey.core.geom.segmentDistance
import cavesurvey.core.geom.distanceTo
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/** The quick hit tests give exactly the answers of measuring every item. */
class HitTestTest {
    private fun sketch(seed: Int): List<SketchItem> {
        val r = Random(seed)
        val out = ArrayList<SketchItem>()
        var id = 1L
        repeat(150) { k ->
            var p = P2(r.nextDouble(0.0, 30.0), r.nextDouble(0.0, 30.0)); var a = r.nextDouble(0.0, 6.28)
            val n = r.nextInt(2, 30)
            val nodes = (0 until n).map {
                a += r.nextDouble(-0.6, 0.6); p = P2(p.x + 0.4 * cos(a), p.y + 0.4 * sin(a))
                if (r.nextBoolean()) Node(p, P2(p.x - 0.2, p.y + 0.1), P2(p.x + 0.1, p.y - 0.2)) else Node(p)
            }
            out += when (k % 5) {
                0 -> AreaItem(id++, "water", Ink(), nodes.take(maxOf(3, nodes.size)))
                1 -> PointItem(id++, listOf("stalactite", "label", "boulder")[r.nextInt(3)], Ink(), Node(p), text = "x$k")
                else -> LineItem(id++, listOf("wall", "wall:pit", "contour")[r.nextInt(3)], Ink(), nodes, closed = k % 7 == 0)
            }
        }
        return out
    }

    @Test
    fun nearestMatchesMeasuringEveryItem() {
        val renderer = SketchRenderer()
        val r = Random(3)
        for (seed in 1..5) {
            val items = sketch(seed).asReversed()
            repeat(300) {
                val p = P2(r.nextDouble(-2.0, 32.0), r.nextDouble(-2.0, 32.0))
                val tol = r.nextDouble(0.05, 2.0)
                val slow = items.minByOrNull { renderer.distance(it, p) }?.takeIf { renderer.distance(it, p) <= tol }
                assertEquals(slow?.id, renderer.nearest(items, p, tol)?.id, "seed $seed at $p within $tol")
                for (item in items.take(40)) assertEquals(renderer.distance(item, p) <= tol, renderer.isWithin(item, p, tol))
            }
        }
    }

    @Test
    fun distanceToMatchesTheFlattenedPath() {
        val r = Random(9)
        for (item in sketch(4).filterIsInstance<LineItem>()) {
            val path = nodesPath(item.nodes, item.closed)
            repeat(20) {
                val p = P2(r.nextDouble(0.0, 30.0), r.nextDouble(0.0, 30.0))
                var best = Double.POSITIVE_INFINITY
                for (c in path.flatten(0.01)) {
                    val pts = if (c.closed) c.points + c.points[0] else c.points
                    for (i in 1 until pts.size) best = min(best, segmentDistance(p, pts[i - 1], pts[i]).first)
                }
                assertEquals(best, path.distanceTo(p, 0.01))
            }
        }
    }

    @Test
    fun anchoringToTheNearestLegsIsUnchanged() {
        val r = Random(5)
        val frames = LegFrames((0 until 300).map { LegFrame(it.toLong(), P2(r.nextDouble(0.0, 50.0), r.nextDouble(0.0, 50.0)), P2(r.nextDouble(0.0, 50.0), r.nextDouble(0.0, 50.0))) } +
            // Legs at equal distances, so ties are tested too.
            (0 until 6).map { LegFrame(1000L + it, P2(10.0, 10.0), P2(12.0, 10.0)) })
        repeat(500) {
            val p = P2(r.nextDouble(0.0, 50.0), r.nextDouble(0.0, 50.0))
            val near = frames.frames.map { it to segmentDistance(p, it.a, it.b).first }.sortedBy { it.second }.take(3)
            val got = frames.anchor(p).map { it.shot }
            val want = near.filter { it.second <= 2 * near[0].second + 0.5 }.map { it.first.shot }
            assertEquals(want, got, "at $p")
        }
    }
}
