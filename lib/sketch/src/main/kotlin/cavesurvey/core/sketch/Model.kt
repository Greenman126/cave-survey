package cavesurvey.core.sketch

import cavesurvey.core.FormatException
import cavesurvey.core.fastDoubleOrNull
import cavesurvey.core.LineCodec
import kotlin.math.abs
import kotlin.math.round
import cavesurvey.core.geom.P2
import cavesurvey.core.geom.Path2
import cavesurvey.core.geom.Seg

/**
 * Plan, extended profile or projected profile. Each view of a survey is drawn in one or more
 * scraps, kept in sketches/plan-1, plan-2 and so on (profile-1 for the extended profile,
 * projected-1 for the projected profile). Scrap 1 is the sketch a survey had before scraps came.
 * The projected profile faces the bearing in sketches/projected-facing.txt ([ProjectedFacing]).
 */
enum class SketchView(val word: String, val label: String) {
    PLAN("plan", "Plan"), PROFILE("profile", "Profile"), PROJECTED("projected", "Projected");

    /** A side view (either profile), where height runs up the page. */
    val isProfile: Boolean get() = this != PLAN

    val fileBase: String get() = fileBase(1)

    /** The file name, without its ending, of scrap [scrap] of this view. */
    fun fileBase(scrap: Int): String = "$word-$scrap"

    companion object { fun of(w: String) = entries.firstOrNull { it.word == w } }
}

/**
 * Ties a sketch point to a leg, by the leg's permanent shot id (never a station name):
 * [t] is how far along the leg (0 at its from-station, 1 at its to-station, beyond for points
 * past an end), [offset] is the distance in metres to the right of the leg on the page, and
 * [weight] its share when a point near a junction is tied to two or three legs.
 */
data class LegAnchor(val shot: Long, val t: Double, val offset: Double, val weight: Double)

/**
 * One point of a line or area outline. [c1] and [c2] are the control points of a curved
 * piece arriving at [p] (from the Smooth line style); null for a straight piece.
 * [anchors] tie it to the survey; empty when the sketch has no legs to tie to.
 */
data class Node(val p: P2, val c1: P2? = null, val c2: P2? = null, val anchors: List<LegAnchor> = emptyList())

/** Weight (ink thickness in weight units, 2 for a standard pen line), opacity and an optional colour. */
data class Ink(val weight: Double = 2.0, val opacity: Double = 1.0, val color: Int? = null)

/** One drawn thing: a line, an area or a point symbol. */
sealed class SketchItem {
    abstract val id: Long
    abstract val symbol: String
    abstract val ink: Ink
    /** Set when its leg was deleted and it was tied to the nearest other leg; shown for a look. */
    abstract val review: Boolean
    abstract val kind: SymbolKind

    abstract fun withId(id: Long): SketchItem
    abstract fun withInk(ink: Ink): SketchItem
    abstract fun withReview(review: Boolean): SketchItem
}

data class LineItem(
    override val id: Long,
    override val symbol: String,
    override val ink: Ink,
    val nodes: List<Node>,
    val reversed: Boolean = false,
    val closed: Boolean = false,
    /** Slope-fan only: how long the middle hachures are. */
    val peak: Double? = null,
    override val review: Boolean = false,
) : SketchItem() {
    override val kind get() = SymbolKind.LINE
    override fun withId(id: Long) = copy(id = id)
    override fun withInk(ink: Ink) = copy(ink = ink)
    override fun withReview(review: Boolean) = copy(review = review)
}

data class AreaItem(
    override val id: Long,
    override val symbol: String,
    override val ink: Ink,
    val nodes: List<Node>,
    override val review: Boolean = false,
) : SketchItem() {
    override val kind get() = SymbolKind.AREA
    override fun withId(id: Long) = copy(id = id)
    override fun withInk(ink: Ink) = copy(ink = ink)
    override fun withReview(review: Boolean) = copy(review = review)
}

data class PointItem(
    override val id: Long,
    override val symbol: String,
    override val ink: Ink,
    val at: Node,
    /** Degrees, clockwise on the page from the symbol's own up. Turns with its leg. */
    val angle: Double = 0.0,
    /** Size, 1 for the symbol's own size. */
    val scale: Double = 1.0,
    val text: String? = null,
    override val review: Boolean = false,
    /** The direction of its leg on the page when [angle] was set, so the symbol turns with the leg. */
    val legAngle: Double? = null,
) : SketchItem() {
    override val kind get() = SymbolKind.POINT
    override fun withId(id: Long) = copy(id = id)
    override fun withInk(ink: Ink) = copy(ink = ink)
    override fun withReview(review: Boolean) = copy(review = review)
}

/** The points of a line or area, curves included, as one path. */
fun nodesPath(nodes: List<Node>, closed: Boolean): Path2 {
    if (nodes.isEmpty()) return Path2.EMPTY
    val segs = ArrayList<Seg>(nodes.size + 1)
    segs += Seg.MoveTo(nodes[0].p)
    for (i in 1 until nodes.size) {
        val n = nodes[i]
        segs += if (n.c1 != null && n.c2 != null) Seg.CubicTo(n.c1, n.c2, n.p) else Seg.LineTo(n.p)
    }
    if (closed) segs += Seg.Close
    return Path2(segs)
}

/**
 * Writes an item as `key=value` words for the stroke log and the SVG file, and reads it back.
 * Coordinates are kept to the millimetre; [normalize] rounds a new item the same way, so what
 * is on screen is exactly what a replay of the files gives back.
 *
 *     kind=line id=7 sym=pit w=2 rev=1 pts=12.345,-3.2@41:0.25:-0.8:1;12.9,-3.1,12.5,-3.2,12.8,-3.1@41:0.31:-0.7:1
 *
 * A point is `x,y` or `x,y,c1x,c1y,c2x,c2y`, then `@` and its anchors `shot:t:offset:weight`
 * joined by `|`. Points are joined by `;`.
 */
object ItemCodec {
    fun encode(item: SketchItem): String {
        val sb = StringBuilder()
        fun put(k: String, v: String) { if (sb.isNotEmpty()) sb.append(' '); sb.append(k).append('=').append(LineCodec.encodeValue(v)) }
        put("kind", item.kind.word)
        put("id", item.id.toString())
        put("sym", item.symbol)
        put("w", num(item.ink.weight, 3))
        if (item.ink.opacity != 1.0) put("op", num(item.ink.opacity, 3))
        item.ink.color?.let { put("col", LineCodec.hex((it and 0xffffff).toLong(), 6)) }
        if (item.review) put("review", "1")
        when (item) {
            is LineItem -> {
                if (item.reversed) put("rev", "1")
                if (item.closed) put("closed", "1")
                item.peak?.let { put("peak", num(it, 3)) }
                put("pts", nodes(item.nodes))
            }
            is AreaItem -> put("pts", nodes(item.nodes))
            is PointItem -> {
                if (item.angle != 0.0) put("ang", num(item.angle, 2))
                if (item.scale != 1.0) put("sc", num(item.scale, 3))
                item.text?.let { put("txt", it) }
                item.legAngle?.let { put("la", num(it, 3)) }
                put("pts", nodes(listOf(item.at)))
            }
        }
        return sb.toString()
    }

    fun decode(text: String): SketchItem {
        val m = HashMap<String, String>()
        for (w in text.trim().split(' ')) {
            if (w.isEmpty()) continue
            val eq = w.indexOf('=')
            if (eq <= 0) throw FormatException("bad word $w")
            m[w.substring(0, eq)] = LineCodec.decodeValue(w.substring(eq + 1))
        }
        fun need(k: String) = m[k] ?: throw FormatException("missing $k")
        fun dbl(k: String) = need(k).fastDoubleOrNull() ?: throw FormatException("bad $k")
        val id = need("id").toLongOrNull() ?: throw FormatException("bad id")
        val sym = need("sym")
        val ink = Ink(
            weight = dbl("w"),
            opacity = m["op"]?.fastDoubleOrNull() ?: 1.0,
            color = m["col"]?.let { (it.toLongOrNull(16) ?: throw FormatException("bad col")).toInt() or (0xff shl 24) },
        )
        val review = m["review"] == "1"
        val pts = parseNodes(need("pts"))
        return when (SymbolKind.of(need("kind"))) {
            SymbolKind.LINE -> LineItem(id, sym, ink, pts, m["rev"] == "1", m["closed"] == "1",
                m["peak"]?.fastDoubleOrNull(), review).also { if (pts.size < 2) throw FormatException("line with ${pts.size} points") }
            SymbolKind.AREA -> AreaItem(id, sym, ink, pts, review).also { if (pts.size < 3) throw FormatException("area with ${pts.size} points") }
            SymbolKind.POINT -> PointItem(id, sym, ink, pts.firstOrNull() ?: throw FormatException("point with no place"),
                m["ang"]?.fastDoubleOrNull() ?: 0.0, m["sc"]?.fastDoubleOrNull() ?: 1.0, m["txt"], review, m["la"]?.fastDoubleOrNull())
            null -> throw FormatException("unknown kind ${m["kind"]}")
        }
    }

    fun normalize(item: SketchItem): SketchItem = decode(encode(item))

    private fun nodes(list: List<Node>): String = list.joinToString(";") { n ->
        buildString {
            append(num(n.p.x, 3)).append(',').append(num(n.p.y, 3))
            if (n.c1 != null && n.c2 != null) {
                append(',').append(num(n.c1.x, 3)).append(',').append(num(n.c1.y, 3))
                append(',').append(num(n.c2.x, 3)).append(',').append(num(n.c2.y, 3))
            }
            if (n.anchors.isNotEmpty()) {
                append('@')
                append(n.anchors.joinToString("|") { a -> "${a.shot}:${num(a.t, 5)}:${num(a.offset, 3)}:${num(a.weight, 3)}" })
            }
        }
    }

    private fun parseNodes(s: String): List<Node> = s.split(';').filter { it.isNotEmpty() }.map { part ->
        val at = part.indexOf('@')
        val xy = (if (at >= 0) part.substring(0, at) else part).split(',').map {
            it.fastDoubleOrNull()?.takeIf { v -> v.isFinite() } ?: throw FormatException("bad number $it")
        }
        val anchors = if (at < 0) emptyList() else part.substring(at + 1).split('|').filter { it.isNotEmpty() }.map { a ->
            val f = a.split(':')
            if (f.size != 4) throw FormatException("bad anchor $a")
            LegAnchor(f[0].toLongOrNull() ?: throw FormatException("bad anchor $a"),
                f[1].fastDoubleOrNull() ?: throw FormatException("bad anchor $a"),
                f[2].fastDoubleOrNull() ?: throw FormatException("bad anchor $a"),
                f[3].fastDoubleOrNull() ?: throw FormatException("bad anchor $a"))
        }
        when (xy.size) {
            2 -> Node(P2(xy[0], xy[1]), anchors = anchors)
            6 -> Node(P2(xy[0], xy[1]), P2(xy[2], xy[3]), P2(xy[4], xy[5]), anchors)
            else -> throw FormatException("bad point $part")
        }
    }

    fun num(v: Double, decimals: Int): String {
        if (!v.isFinite()) throw FormatException("not a number")
        // Round half away from zero once, here, so decode(encode(x)) is stable.
        var f = 1.0
        repeat(decimals) { f *= 10 }
        val r = round(v * f) / f
        return LineCodec.num(if (abs(r) < 0.5 / f) 0.0 else r, decimals)
    }
}
