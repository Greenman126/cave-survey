package cavesurvey.core.sketch

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import cavesurvey.core.geom.Affine
import cavesurvey.core.geom.Box
import cavesurvey.core.geom.Measure
import cavesurvey.core.geom.P2
import cavesurvey.core.geom.Path2
import cavesurvey.core.geom.Seg
import cavesurvey.core.geom.angleOf
import cavesurvey.core.geom.segmentDistance
import cavesurvey.core.geom.distanceTo

/** One thing to draw, in page metres. The screen, the SVG file and later exports all draw these. */
sealed interface Mark {
    val color: Int

    data class Fill(val path: Path2, override val color: Int) : Mark
    data class Stroke(val path: Path2, override val color: Int, val width: Double, val dash: DoubleArray? = null) : Mark
    /** Text centred on [at], [size] metres tall, turned [angle] degrees clockwise. */
    data class Text(val at: P2, val text: String, val size: Double, override val color: Int, val angle: Double) : Mark
}

/**
 * Turns sketch items into [Mark]s, using the symbols in [library] (see SymbolCatalog.kt).
 *
 * Lines: the line itself ([Base]), then shapes repeated along it ([Repeat]) and an arrowhead.
 * The repeated shapes are worked out from the line as it is now, so pit ticks and the like stay
 * crisp whatever shape the line is edited into. Areas: a tint, a pattern cut to the outline and
 * a border. Points: the symbol's shape, and its text.
 */
class SketchRenderer(
    val library: SymbolLibrary = SymbolLibrary.default,
    /** The drawing scale, 1:[paperRatio] (240 is 20 ft to the inch). Sizes are set on that paper. */
    val paperRatio: Int = LEGACY_RATIO,
) {
    companion object {
        /**
         * Millimetres on paper per weight unit, point-symbol unit and pattern unit: standard
         * lines (weight 2) are 0.4 mm, a pen line, and a point symbol about 3 mm across.
         */
        const val INK_UNIT_PAPER_MM = 0.2
        /** Label lettering height on paper at scale 1. */
        const val LABEL_PAPER_MM = 3.5
        /** The scale a renderer uses when none is given: sketches made before drawing scales were drawn at 1:75. */
        const val LEGACY_RATIO = 75
        /** Arrowhead length and half-width, in line widths. */
        private const val ARROW_LONG = 6.0
        private const val ARROW_HALF = 2.6
        private const val FALLBACK_COLOR = 0xffff66cc.toInt()
        /** Text height in a framed point (ceiling height, ledge drop), in point units: about 1.8 mm on paper. */
        private const val FRAMED_TEXT = 9.0
    }

    /** Page metres of ink per weight unit at this drawing scale. */
    val inkUnit: Double = INK_UNIT_PAPER_MM * paperRatio / 1000.0
    private val labelSize = LABEL_PAPER_MM * paperRatio / 1000.0

    fun render(item: SketchItem): List<Mark> = when (item) {
        is LineItem -> renderLine(item)
        is AreaItem -> renderArea(item)
        is PointItem -> renderPoint(item)
    }

    /** The item's colour: its own if set, else the symbol's, with the opacity applied. */
    fun inkColor(item: SketchItem, symbolColor: Int?): Int {
        val base = item.ink.color ?: symbolColor ?: FALLBACK_COLOR
        val alpha = ((base ushr 24) and 0xff) * item.ink.opacity.coerceIn(0.0, 1.0)
        return (alpha.toInt().coerceIn(0, 255) shl 24) or (base and 0xffffff)
    }

    // ================================================================== lines

    fun renderLine(item: LineItem): List<Mark> {
        val sym = library.line(item.symbol)
        val path = nodesPath(item.nodes, item.closed)
        val color = inkColor(item, sym?.color)
        if (sym == null) return listOf(Mark.Stroke(path, color, max(1e-4, item.ink.weight * inkUnit)))
        val w = max(1e-4, item.ink.weight * inkUnit * sym.widthScale)

        val out = ArrayList<Mark>()
        val contours = path.flatten(w * 0.25).map { if (it.closed) it.points + it.points[0] else it.points }
        when (val b = sym.base) {
            Base.None -> {}
            Base.Solid -> out += Mark.Stroke(path, color, w)
            is Base.Dashed -> out += Mark.Stroke(path, color, w, dashOf(b, w))
            is Base.Dotted -> out += Mark.Stroke(path, color, w * 1.3, doubleArrayOf(w * 0.01, b.gap * w))
            is Base.Rails -> for (c in contours) for (side in listOf(-1.0, 1.0)) {
                val rail = offset(c, side * b.half * w)
                if (rail.size >= 2) out += Mark.Stroke(Path2.polyline(rail), color, w, b.dash?.let { dashOf(it, w) })
            }
        }
        // Shapes on the left of the drawing direction go to the right on a reversed line.
        val side = if (item.reversed) -1.0 else 1.0
        val peak = sym.fan?.clamp(item.peak) ?: 1.0
        for (c in contours) {
            val along = Measure(c)
            if (along.length <= 0) continue
            for (r in sym.repeats) placeRepeats(along, r, w, side, peak, color, out)
            if (sym.arrow) out += arrowhead(along, w, atStart = item.reversed, color)
        }
        return out
    }

    private fun dashOf(d: Base.Dashed, w: Double) = doubleArrayOf(d.on * w, d.off * w)

    /** Puts [r]'s shape along the line; a line too short for one gets one in its middle. */
    private fun placeRepeats(along: Measure, r: Repeat, w: Double, side: Double, peak: Double, color: Int, out: MutableList<Mark>) {
        val len = along.length
        val step = max(r.every * w, w * 0.5)
        val spots = ArrayList<Double>()
        var d = r.first * w
        while (d <= len + 1e-9) { spots += d; d += step }
        if (spots.isEmpty()) spots += len / 2
        for (at in spots) {
            val (pos, dir) = along.posTan(at.coerceIn(0.0, len)) ?: continue
            // A fan's shapes swell smoothly from the ends to [peak] times in the middle.
            val swell = if (peak > 1.0) { val s = sin(PI * at / len); 1.0 + (peak - 1.0) * s * s } else 1.0
            val place = Affine.translate(pos.x, pos.y).after(Affine.rotate(angleOf(dir))).after(Affine.scale(w, w * side * swell))
            val p = r.shape.transform(place)
            out += if (r.filled) Mark.Fill(p, color) else Mark.Stroke(p, color, w)
        }
    }

    private fun arrowhead(along: Measure, w: Double, atStart: Boolean, color: Int): Mark {
        val (tip, dir0) = along.posTan(if (atStart) 0.0 else along.length)!!
        val dir = if (atStart) dir0 * -1.0 else dir0
        val across = P2(-dir.y, dir.x)
        val back = tip - dir * (ARROW_LONG * w)
        val notch = tip - dir * (ARROW_LONG * 0.7 * w)
        return Mark.Fill(Path2.polyline(listOf(tip, back + across * (ARROW_HALF * w), notch, back - across * (ARROW_HALF * w)), closed = true), color)
    }

    /** The polyline [pts] moved [d] to its right on the page (negative: left), corners mitred. */
    private fun offset(pts: List<P2>, d: Double): List<P2> {
        if (pts.size < 2) return pts
        val out = ArrayList<P2>(pts.size)
        for (i in pts.indices) {
            val inDir = if (i > 0) (pts[i] - pts[i - 1]).normalized() else null
            val outDir = if (i < pts.size - 1) (pts[i + 1] - pts[i]).normalized() else null
            val dir = when {
                inDir == null -> outDir!!
                outDir == null -> inDir
                else -> (inDir + outDir).normalized().takeIf { it.length > 0 } ?: outDir
            }
            val right = P2(-dir.y, dir.x)
            // Keep the rails the same distance apart through a bend, up to a limit at sharp turns.
            val k = if (inDir != null && outDir != null) 1.0 / max(0.35, right.dot(P2(-outDir.y, outDir.x))) else 1.0
            out += pts[i] + right * (d * k)
        }
        return out
    }

    // ================================================================== areas

    fun renderArea(item: AreaItem): List<Mark> {
        val sym = library.area(item.symbol)
        val path = nodesPath(item.nodes, closed = true)
        val color = inkColor(item, sym?.color)
        val out = ArrayList<Mark>()
        out += Mark.Fill(path, color)
        sym?.pattern?.let { pat ->
            val rings = path.flatten(0.01).map { it.points }
            out += hatch(rings, pat, inkColor(item, pat.color))
        }
        // A border in the area's colour, twice as strong as its tint.
        val alpha = min(255, ((color ushr 24) and 0xff) * 2)
        out += Mark.Stroke(path, (alpha shl 24) or (color and 0xffffff), max(1e-4, item.ink.weight * inkUnit * 0.5))
        return out
    }

    /** The pattern lines of an area, cut to its outline [rings]. */
    fun hatch(rings: List<List<P2>>, pat: AreaPattern, color: Int): List<Mark> {
        val segs = ArrayList<Seg>()
        when (pat.type) {
            AreaPatternType.PARALLEL -> rows(rings, pat, pat.angle, segs, dashes = false)
            AreaPatternType.CROSSHATCH -> { rows(rings, pat, pat.angle, segs, false); rows(rings, pat, pat.angle + 90, segs, false) }
            AreaPatternType.DASHES -> rows(rings, pat, pat.angle, segs, dashes = true)
            AreaPatternType.BRICKS -> { rows(rings, pat, pat.angle, segs, false); joints(rings, pat, segs) }
        }
        return if (segs.isEmpty()) emptyList() else listOf(Mark.Stroke(Path2(segs), color, pat.width * inkUnit))
    }

    /**
     * Pattern rows: the outline is turned so the rows run along x, each row is cut where it
     * crosses the outline, and the inside pieces are turned back.
     */
    private fun rows(rings: List<List<P2>>, pat: AreaPattern, angleDeg: Double, segs: MutableList<Seg>, dashes: Boolean) {
        val spacing = max(0.005, pat.spacing * inkUnit)
        val a = angleDeg * PI / 180
        val toRow = Affine.rotate(-a)
        val back = Affine.rotate(a)
        val turned = rings.map { r -> r.map(toRow::map) }
        val ys = turned.flatten().map { it.y }
        val lo = ys.minOrNull() ?: return
        val hi = ys.max()
        if ((hi - lo) / spacing > 5000) return
        val dash = pat.length * inkUnit
        var row = 0
        var y = floor(lo / spacing) * spacing + spacing / 2
        while (y < hi) {
            for ((x0, x1) in insideAt(turned, y)) {
                if (!dashes) { segs += Seg.MoveTo(back.map(P2(x0, y))); segs += Seg.LineTo(back.map(P2(x1, y))); continue }
                // Dashes with a gap of half a dash, every other row shifted by half a step.
                val stepX = dash * 1.5
                var x = floor(x0 / stepX) * stepX + if (row % 2 == 1) stepX / 2 else 0.0
                while (x < x1) {
                    val s = max(x, x0); val e = min(x + dash, x1)
                    if (e > s) { segs += Seg.MoveTo(back.map(P2(s, y))); segs += Seg.LineTo(back.map(P2(e, y))) }
                    x += stepX
                }
            }
            y += spacing; row++
        }
    }

    /** Short upright joints between brick rows, every brick length, staggered row to row. */
    private fun joints(rings: List<List<P2>>, pat: AreaPattern, segs: MutableList<Seg>) {
        val spacing = max(0.005, pat.spacing * inkUnit)
        val brick = max(spacing, pat.length * inkUnit)
        val a = pat.angle * PI / 180
        val toRow = Affine.rotate(-a)
        val back = Affine.rotate(a)
        val turned = rings.map { r -> r.map(toRow::map) }
        val ys = turned.flatten().map { it.y }
        val lo = ys.minOrNull() ?: return
        val hi = ys.max()
        if ((hi - lo) / spacing > 5000) return
        var y = floor(lo / spacing) * spacing + spacing / 2
        var row = 0
        while (y + spacing < hi) {
            val mid = y + spacing / 2
            for ((x0, x1) in insideAt(turned, mid)) {
                var x = ceil((x0 - (if (row % 2 == 1) brick / 2 else 0.0)) / brick) * brick + (if (row % 2 == 1) brick / 2 else 0.0)
                while (x < x1) {
                    val top = P2(x, y); val bottom = P2(x, y + spacing)
                    if (inside(turned, top) && inside(turned, bottom)) { segs += Seg.MoveTo(back.map(top)); segs += Seg.LineTo(back.map(bottom)) }
                    x += brick
                }
            }
            y += spacing; row++
        }
    }

    /** Where the level line at [y] is inside [rings] (even-odd), as x intervals. */
    private fun insideAt(rings: List<List<P2>>, y: Double): List<Pair<Double, Double>> {
        val xs = ArrayList<Double>()
        for (r in rings) for (i in r.indices) {
            val p = r[i]; val q = r[(i + 1) % r.size]
            if ((p.y <= y) == (q.y <= y)) continue
            xs += p.x + (y - p.y) * (q.x - p.x) / (q.y - p.y)
        }
        xs.sort()
        return (0 until xs.size / 2).map { xs[2 * it] to xs[2 * it + 1] }.filter { it.second > it.first }
    }

    private fun inside(rings: List<List<P2>>, p: P2): Boolean = insideAt(rings, p.y).any { p.x >= it.first && p.x <= it.second }

    // ================================================================== points

    fun renderPoint(item: PointItem): List<Mark> {
        val sym = library.point(item.symbol)
        val color = inkColor(item, sym?.color)
        val out = ArrayList<Mark>()
        val at = item.at.p
        val size = item.scale.coerceIn(0.05, 20.0)
        val angle = if (sym == null || sym.orientable) item.angle else 0.0
        val place = Affine.translate(at.x, at.y).after(Affine.rotate(angle * PI / 180)).after(Affine.scale(inkUnit * size))
        val line = max(1e-4, item.ink.weight * inkUnit * 0.5)
        if (sym == null) {
            // A symbol this copy of the app doesn't know: a small ring, so it is still seen and kept.
            out += Mark.Stroke(Path2(Path2.circle(0.0, 0.0, 6.0)).transform(place), color, line)
        } else {
            if (!sym.solid.isEmpty) {
                val s = sym.solid.transform(place)
                out += Mark.Fill(s, color)
                out += Mark.Stroke(s, color, line)
            }
            if (!sym.outline.isEmpty) out += Mark.Stroke(sym.outline.transform(place), color, line)
        }
        val text = item.text
        if (sym?.frame != null) {
            framed(sym.frame, text?.trim().orEmpty(), place, line, at, color, out)
            return out
        }
        if (!text.isNullOrBlank()) {
            val h = labelSize * size
            val lift = if (sym == null || sym.isEmpty) P2.ZERO else P2(0.0, -h * 1.1)
            out += Mark.Text(at + lift, text, h, color, angle)
        }
        return out
    }

    /**
     * A framed point: its text (a number) in the middle and a circle or square round it, made
     * big enough for the text. Sizes in point units, turned into the page by [place].
     */
    private fun framed(frame: Frame, text: String, place: Affine, line: Double, at: P2, color: Int, out: MutableList<Mark>) {
        val h = FRAMED_TEXT
        // About how wide the text is, digits being a little over half as wide as they are tall.
        val wide = text.sumOf { c -> when (c) { '.', ',', ':' -> 0.3; '-', ' ' -> 0.4; else -> 0.6 } } * h
        val shape = SymbolCatalog.Shape()
        when (frame) {
            Frame.CIRCLE -> shape.circle(0.0, 0.0, max(7.0, kotlin.math.hypot(wide / 2, h * 0.36) + 1.8))
            Frame.SQUARE -> { val half = max(6.5, max(wide / 2, h * 0.36) + 1.6); shape.rect(-half, -half, half, half) }
        }
        out += Mark.Stroke(shape.build().transform(place), color, line)
        if (text.isNotEmpty()) {
            val o = place.map(P2.ZERO)
            val h1 = place.map(P2(0.0, h)).distance(o)
            out += Mark.Text(at, text, h1, color, 0.0)
        }
    }

    // ================================================================== hit tests

    /** Rough bounds of what [render] draws, for hit tests and fitting the view. */
    fun bounds(item: SketchItem): Box? {
        var b: Box? = null
        for (m in render(item)) {
            val mb = when (m) {
                is Mark.Fill -> m.path.bounds()
                is Mark.Stroke -> m.path.bounds()?.inset(-m.width / 2)
                is Mark.Text -> Box(m.at.x - m.size * m.text.length * 0.3, m.at.y - m.size / 2,
                    m.at.x + m.size * m.text.length * 0.3, m.at.y + m.size / 2)
            } ?: continue
            b = b?.union(mb) ?: mb
        }
        return b
    }

    /** Distance in metres from [p] to the item as drawn: its line, outline or point. */
    fun distance(item: SketchItem, p: P2): Double = when (item) {
        is PointItem -> if (bounds(item)?.contains(p) == true) 0.0 else item.at.p.distance(p)
        is LineItem -> nearest(nodesPath(item.nodes, item.closed), p)
        is AreaItem -> {
            val path = nodesPath(item.nodes, true)
            if (inside(path.flatten(0.01).map { it.points }, p)) 0.0 else nearest(path, p)
        }
    }

    /**
     * The item of [items] nearest [p] as drawn, if it is within [within]: the same answer as
     * `items.minByOrNull { distance(it, p) }?.takeIf { distance(it, p) <= within }` (the first
     * of equally near items wins), but quick on big sketches, because a line or area whose
     * node box is already farther away than the best so far is skipped without measuring it.
     */
    fun nearest(items: List<SketchItem>, p: P2, within: Double = Double.POSITIVE_INFINITY): SketchItem? {
        var best: SketchItem? = null
        var bestD = Double.POSITIVE_INFINITY
        for (item in items) {
            if (lowerBound(item, p) >= bestD) continue
            val d = distance(item, p)
            if (d < bestD) { bestD = d; best = item }
        }
        return best?.takeIf { bestD <= within }
    }

    /** Whether [item] as drawn comes within [r] of [p]: `distance(item, p) <= r`, skipping far items quickly. */
    fun isWithin(item: SketchItem, p: P2, r: Double): Boolean = lowerBound(item, p) <= r && distance(item, p) <= r

    /**
     * A distance no greater than [distance]: how far [p] is from the box around a line's or
     * area's nodes and curve handles (a curve never leaves that box). Zero for points, whose
     * symbol can reach anywhere.
     */
    private fun lowerBound(item: SketchItem, p: P2): Double {
        val nodes = when (item) {
            is LineItem -> item.nodes
            is AreaItem -> item.nodes
            is PointItem -> return 0.0
        }
        if (nodes.isEmpty()) return 0.0
        var l = Double.POSITIVE_INFINITY; var t = Double.POSITIVE_INFINITY
        var r = Double.NEGATIVE_INFINITY; var b = Double.NEGATIVE_INFINITY
        fun add(q: P2) { if (q.x < l) l = q.x; if (q.x > r) r = q.x; if (q.y < t) t = q.y; if (q.y > b) b = q.y }
        for (n in nodes) { add(n.p); n.c1?.let(::add); n.c2?.let(::add) }
        val dx = maxOf(l - p.x, 0.0, p.x - r)
        val dy = maxOf(t - p.y, 0.0, p.y - b)
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    private fun nearest(path: Path2, p: P2): Double = path.distanceTo(p, 0.01)
}
