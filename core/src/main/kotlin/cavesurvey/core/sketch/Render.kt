package cavesurvey.core.sketch

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** One thing to draw, in page metres. The screen, the SVG file and later exports all draw these. */
sealed interface Mark {
    val color: Int

    data class Fill(val path: Path2, override val color: Int) : Mark
    data class Stroke(val path: Path2, override val color: Int, val width: Double, val dash: DoubleArray? = null) : Mark
    /** Text centred on [at], [size] metres tall, turned [angle] degrees clockwise. */
    data class Text(val at: P2, val text: String, val size: Double, override val color: Int, val angle: Double) : Mark
}

/**
 * Draws sketch items the way topodroid-sketch draws them: lines with their carriers, stamps,
 * dashes and end arrows (LineSymbolEffect), areas with their fills and line patterns
 * (AreaPatternRenderer), and point symbols. Pit ticks and the like are worked out here from
 * the line itself, so they are always drawn crisply on whatever shape the line has now.
 */
class SketchRenderer(
    val library: SymbolLibrary = SymbolLibrary.default,
    /** The drawing scale, 1:[paperRatio] (240 is 20 ft to the inch). Sizes are set on that paper. */
    val paperRatio: Int = LEGACY_RATIO,
) {
    companion object {
        /**
         * Millimetres on paper per weight unit, point-symbol unit and pattern unit: standard
         * lines (weight 2) are 0.4 mm, a pen line, and a breakdown block is about 5 mm across,
         * as on hand-drawn pages at 20 ft to the inch. Topodroid-sketch's own units (0.015 m)
         * are these at 1:75.
         */
        const val INK_UNIT_PAPER_MM = 0.2
        /** Label lettering height on paper at scale 1. */
        const val LABEL_PAPER_MM = 3.5
        /** The scale at which these sizes match topodroid-sketch's: what a renderer gets by default. */
        const val LEGACY_RATIO = 75
        private const val MIN_ADVANCE = 0.05
        private const val FIT_EPS = 1e-3
        private const val FALLBACK_COLOR = 0xffff66cc.toInt()
    }

    /** Page metres of ink per weight unit at this drawing scale. */
    val inkUnit: Double = INK_UNIT_PAPER_MM * paperRatio / 1000.0
    private val INK_UNIT_M = inkUnit
    private val POINT_UNIT_M = inkUnit
    private val PATTERN_UNIT_M = inkUnit
    private val LABEL_SIZE_M = LABEL_PAPER_MM * paperRatio / 1000.0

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

    // ---------------------------------------------------------------- lines

    fun renderLine(item: LineItem): List<Mark> {
        val sym = library.line(item.symbol)
        val path = nodesPath(item.nodes, item.closed)
        val unit = max(1e-4, item.ink.weight * INK_UNIT_M)
        val color = inkColor(item, sym?.color)
        if (sym == null || !sym.hasPattern) {
            val dash = sym?.dash?.map { it * unit }?.toDoubleArray()
            return listOf(Mark.Stroke(path, color, unit, dash))
        }
        val out = ArrayList<Mark>()
        for (c in path.flatten(unit * 0.25)) {
            val pts = if (c.closed) c.points + c.points[0] else c.points
            drawEffect(Measure(pts), sym, unit, item.reversed, item.peak, color, out)
        }
        return out
    }

    private class Pattern(
        val stamp: Path2, val stampBox: Box?, val anchor: Double,
        val gap: Path2, val gapBox: Box?, val terminal: Path2,
        val carriers: List<Carrier>, val advance: Double, val dash: DoubleArray?, val inset: Double,
    )

    private fun pattern(sym: LineSymbol, unit: Double, reversed: Boolean): Pattern {
        val se = sym.sketchEffect
        fun scaled(p: Path2) = (if (reversed) p.mirrorY() else p).transform(Affine.scale(unit))
        val raw = if (se != null) se.stamp else sym.legacyPattern
        val stamp = scaled(raw)
        val stampBox = stamp.bounds()
        val gap = scaled(se?.gapStamp ?: Path2.EMPTY)
        // LineSymbolEffect.sanitizeAdvance: the legacy pattern's span, else its width.
        var adv = sym.legacyAdvance
        if (adv <= MIN_ADVANCE) adv = sym.legacyPattern.bounds()?.width ?: 0.0
        if (adv <= MIN_ADVANCE) adv = raw.bounds()?.width ?: 0.0
        if (adv <= MIN_ADVANCE) adv = MIN_ADVANCE
        val carriers = se?.carriers.orEmpty().map { c -> if (reversed) Carrier(-c.y1 * unit, -c.y0 * unit) else Carrier(c.y0 * unit, c.y1 * unit) }
        return Pattern(
            stamp, stampBox, if (se != null && stampBox != null) stampBox.centerX else 0.0,
            gap, gap.bounds(), scaled(se?.terminalStamp ?: Path2.EMPTY),
            carriers, adv * unit, sym.dash?.map { max(0.0, it * unit) }?.toDoubleArray(), (se?.terminalInset ?: 0.0) * unit,
        )
    }

    private fun drawEffect(m: Measure, sym: LineSymbol, unit: Double, reversed: Boolean, peakOverride: Double?,
                           color: Int, out: MutableList<Mark>) {
        val length = m.length
        if (length <= 0) return
        val sp = pattern(sym, unit, reversed)
        val se = sym.sketchEffect
        val envelope = se?.envelope
        val peak = envelope?.clamp(peakOverride) ?: 1.0
        val cycle = sp.dash?.sumOf { max(0.0, it) } ?: 0.0
        var cStart = 0.0
        var cEnd = length
        if (se != null && se.terminalEnd && sp.inset > 0) {
            val inset = min(length, sp.inset)
            if (reversed) cStart = inset else cEnd = length - inset
        }
        val stampFill = se == null || !se.strokeStamp

        fun stampAt(dist: Double, anchor: Double, shape: Path2, normalScale: Double, reverseTangent: Boolean = false) {
            val (pos, tan0) = m.posTan(dist) ?: return
            val tan = if (reverseTangent) tan0 * -1.0 else tan0
            val t = Affine.translate(pos.x, pos.y)
                .after(Affine.rotate(angleOf(tan)))
                .after(Affine.scale(1.0, normalScale))
                .after(Affine.translate(-anchor, 0.0))
            val p = shape.transform(t)
            out += if (stampFill) Mark.Fill(p, color) else Mark.Stroke(p, color, unit)
        }

        fun envelopeScale(d: Double): Double {
            if (envelope == null || peak <= 1.0 || length <= 0) return 1.0
            val t = (d / length).coerceIn(0.0, 1.0)
            return 1.0 + (peak - 1.0) * 0.5 * (1.0 - cos(2.0 * PI * t))
        }

        fun stampSegment(start: Double, end: Double, fit: Boolean) {
            if (sp.stampBox == null) return
            var first = true
            val single = end > start && end - start < sp.advance
            var d = start
            while (d < end) {
                if (fit && !first && d + sp.advance > end + FIT_EPS) break
                var target = if (single) 0.5 * (start + end) else d + sp.anchor
                if (target < start) target = start
                if (target > end) break
                stampAt(target, sp.anchor, sp.stamp, envelopeScale(target))
                first = false
                if (single) break
                d += sp.advance
            }
        }

        fun carrier(start: Double, end: Double, c: Carrier) {
            if (end <= start || c.y1 <= c.y0) return
            val step = max(0.25 * unit, (end - start) / 4096)
            val n = max(2, ceil((end - start) / step).toInt() + 1)
            val a = ArrayList<P2>(n); val b = ArrayList<P2>(n)
            for (k in 0 until n) {
                val d = if (k == n - 1) end else start + k * (end - start) / (n - 1)
                val (pos, tan) = m.posTan(d) ?: continue
                val nrm = P2(-tan.y, tan.x)
                a += pos + nrm * c.y0
                b += pos + nrm * c.y1
            }
            if (a.size < 2) return
            out += Mark.Fill(Path2.polyline(a + b.asReversed(), closed = true), color)
        }

        // Carriers: the line itself, as one or more thin bands.
        if (sp.carriers.isNotEmpty()) {
            val dash = sp.dash
            if (dash != null && cycle > 0) {
                forEachDash(length, dash, cycle, on = true) { s, e ->
                    val s1 = max(s, cStart); val e1 = min(e, cEnd)
                    for (c in sp.carriers) carrier(s1, e1, c)
                }
            } else for (c in sp.carriers) carrier(cStart, cEnd, c)
        }
        // Repeated stamps: pit ticks, slope hachures and so on.
        val repeat = if (se != null) !se.stamp.isEmpty else !sym.legacyPattern.isEmpty
        if (repeat) {
            val dash = sp.dash
            if (dash != null && cycle > 0) forEachDash(length, dash, cycle, on = true) { s, e -> stampSegment(s, e, fit = true) }
            else stampSegment(0.0, length, fit = false)
        }
        // One stamp in the middle of every gap of a dashed line.
        val gapBox = sp.gapBox
        val gapDash = sp.dash
        if (se != null && gapBox != null && gapDash != null && cycle > 0) {
            forEachDash(length, gapDash, cycle, on = false) { s, e ->
                if (s >= cStart - FIT_EPS && e <= cEnd + FIT_EPS) stampAt(0.5 * (s + e), gapBox.centerX, sp.gap, 1.0)
            }
        }
        // End stamp: an arrowhead.
        if (se != null && !sp.terminal.isEmpty) {
            stampAt(if (reversed) 0.0 else length, 0.0, sp.terminal, 1.0, reverseTangent = reversed)
        }
    }

    /** Calls [block] for every complete "on" (or "off") interval of a dash pattern along [length]. */
    private inline fun forEachDash(length: Double, dash: DoubleArray, cycle: Double, on: Boolean, block: (Double, Double) -> Unit) {
        var cs = 0.0
        while (cs < length) {
            var off = cs
            for (k in dash.indices) {
                if (off >= length) break
                val iv = max(0.0, dash[k])
                val next = off + iv
                if (iv > 0 && (k % 2 == 0) == on) {
                    if (on) block(off, min(next, length))
                    else if (next <= length + FIT_EPS) block(off, min(next, length))
                }
                off = next
            }
            cs += cycle
        }
    }

    // ---------------------------------------------------------------- areas

    fun renderArea(item: AreaItem): List<Mark> {
        val sym = library.area(item.symbol)
        val path = nodesPath(item.nodes, closed = true)
        val color = inkColor(item, sym?.color)
        val out = ArrayList<Mark>()
        out += Mark.Fill(path, color)
        val pat = sym?.pattern
        if (pat != null) {
            val polys = path.flatten(0.01).map { it.points }
            val pc = inkColor(item, pat.color)
            out += hatch(polys, pat, pc)
        }
        // The border, as topodroid-sketch draws it by default.
        val border = (color and 0xffffff) or (min(255, ((color ushr 24) and 0xff) * 2) shl 24)
        out += Mark.Stroke(path, border, max(1e-4, item.ink.weight * INK_UNIT_M * 0.5))
        return out
    }

    /** The pattern lines of an area, cut to its outline. */
    fun hatch(polys: List<List<P2>>, pat: AreaPattern, color: Int): List<Mark> {
        val width = pat.width * PATTERN_UNIT_M
        val spacing = max(0.01, pat.spacing * PATTERN_UNIT_M)
        val out = ArrayList<Mark>()
        fun lines(angleDeg: Double, kind: AreaPatternType) {
            val a = angleDeg * PI / 180
            val dir = P2(cos(a), sin(a))
            val nrm = P2(-dir.y, dir.x)
            // Range of the outline across the pattern direction.
            var lo = Double.POSITIVE_INFINITY; var hi = Double.NEGATIVE_INFINITY
            for (p in polys.flatten()) { val v = p.dot(nrm); lo = min(lo, v); hi = max(hi, v) }
            if (!lo.isFinite() || hi - lo > 2000) return
            val segs = ArrayList<Seg>()
            var row = 0
            var off = floor(lo / spacing) * spacing + spacing / 2
            val period = max(0.01, pat.period * PATTERN_UNIT_M)
            val dashLen = max(0.005, pat.dash * PATTERN_UNIT_M)
            while (off <= hi && row < 4000) {
                for ((s, e) in clipLine(polys, nrm * off, dir)) {
                    val p0 = nrm * off + dir * s
                    when (kind) {
                        AreaPatternType.DASHES -> {
                            // Rows of short dashes, every other row shifted half a period.
                            var d = floor(s / period) * period + (if (row % 2 == 0) 0.0 else period / 2)
                            while (d < e) {
                                val d0 = max(d, s); val d1 = min(d + dashLen, e)
                                if (d1 > d0) { segs += Seg.MoveTo(nrm * off + dir * d0); segs += Seg.LineTo(nrm * off + dir * d1) }
                                d += period
                            }
                        }
                        else -> { segs += Seg.MoveTo(p0); segs += Seg.LineTo(nrm * off + dir * e) }
                    }
                }
                if (kind == AreaPatternType.BEDROCK) {
                    // Joints between this row and the next, staggered like brickwork.
                    val base = nrm * off
                    for ((s, e) in clipLine(polys, base + nrm * (spacing / 2), dir)) {
                        var d = floor(s / period) * period + (if (row % 2 == 0) 0.0 else period / 2)
                        while (d < e) {
                            if (d >= s) {
                                val a0 = base + dir * d
                                val a1 = a0 + nrm * spacing
                                if (inside(polys, a0) && inside(polys, a1)) { segs += Seg.MoveTo(a0); segs += Seg.LineTo(a1) }
                            }
                            d += period
                        }
                    }
                }
                off += spacing
                row++
            }
            if (segs.isNotEmpty()) out += Mark.Stroke(Path2(segs), color, width)
        }
        when (pat.type) {
            AreaPatternType.PARALLEL -> lines(pat.angle, AreaPatternType.PARALLEL)
            AreaPatternType.CROSSHATCH -> { lines(pat.angle, AreaPatternType.PARALLEL); lines(pat.angle + 90, AreaPatternType.PARALLEL) }
            AreaPatternType.DASHES -> lines(pat.angle, AreaPatternType.DASHES)
            AreaPatternType.BEDROCK -> lines(pat.angle, AreaPatternType.BEDROCK)
        }
        return out
    }

    /** Where the line through [origin] along unit [dir] is inside the outline, as distances along it. */
    private fun clipLine(polys: List<List<P2>>, origin: P2, dir: P2): List<Pair<Double, Double>> {
        val hits = ArrayList<Double>()
        val nrm = P2(-dir.y, dir.x)
        for (poly in polys) {
            for (i in poly.indices) {
                val a = poly[i]; val b = poly[(i + 1) % poly.size]
                val da = (a - origin).dot(nrm); val db = (b - origin).dot(nrm)
                if ((da > 0) == (db > 0)) continue
                val t = da / (da - db)
                hits += (a + (b - a) * t - origin).dot(dir)
            }
        }
        hits.sort()
        val out = ArrayList<Pair<Double, Double>>()
        var i = 0
        while (i + 1 < hits.size) { if (hits[i + 1] > hits[i]) out += hits[i] to hits[i + 1]; i += 2 }
        return out
    }

    private fun inside(polys: List<List<P2>>, p: P2): Boolean {
        var c = false
        for (poly in polys) for (i in poly.indices) {
            val a = poly[i]; val b = poly[(i + 1) % poly.size]
            if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) c = !c
        }
        return c
    }

    // ---------------------------------------------------------------- points

    fun renderPoint(item: PointItem): List<Mark> {
        val sym = library.point(item.symbol)
        val color = inkColor(item, sym?.color)
        val out = ArrayList<Mark>()
        val at = item.at.p
        val scale = POINT_UNIT_M * item.scale.coerceIn(0.05, 20.0)
        val angle = if (sym == null || sym.orientable) item.angle else 0.0
        val t = Affine.translate(at.x, at.y).after(Affine.rotate(angle * PI / 180)).after(Affine.scale(scale))
        val stroke = max(1e-4, item.ink.weight * INK_UNIT_M * (sym?.strokeScale ?: 0.5))
        if (sym == null) {
            // A symbol this copy of the app doesn't know: a small ring, so it is still seen and kept.
            out += Mark.Stroke(Path2(Path2.circle(0.0, 0.0, 6.0)).transform(t), color, stroke)
        } else if (!sym.path.isEmpty) {
            val p = sym.path.transform(t)
            if (sym.fill) out += Mark.Fill(p, color)
            out += Mark.Stroke(p, color, stroke)
            sym.detail?.let { out += Mark.Stroke(it.transform(t), color, stroke * sym.detailStrokeScale) }
        }
        val text = item.text
        if (!text.isNullOrBlank()) {
            val size = LABEL_SIZE_M * item.scale.coerceIn(0.05, 20.0)
            val offset = if (sym == null || sym.path.isEmpty) P2.ZERO else P2(0.0, -size * 1.1)
            out += Mark.Text(at + offset, text, size, color, angle)
        }
        return out
    }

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
        is PointItem -> {
            val b = bounds(item)
            val d = item.at.p.distance(p)
            if (b != null && b.contains(p)) 0.0 else d
        }
        is LineItem -> polyDistance(nodesPath(item.nodes, item.closed), p)
        is AreaItem -> {
            val path = nodesPath(item.nodes, true)
            val polys = path.flatten(0.01).map { it.points }
            if (inside(polys, p)) 0.0 else polyDistance(path, p)
        }
    }

    private fun polyDistance(path: Path2, p: P2): Double {
        var best = Double.POSITIVE_INFINITY
        for (c in path.flatten(0.01)) {
            val pts = if (c.closed) c.points + c.points[0] else c.points
            for (i in 1 until pts.size) best = min(best, segmentDistance(p, pts[i - 1], pts[i]).first)
        }
        return best
    }
}
