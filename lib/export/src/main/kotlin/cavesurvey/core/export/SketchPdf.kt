package cavesurvey.core.export

import cavesurvey.core.SurveyInfo
import cavesurvey.core.geom.Affine
import cavesurvey.core.geom.Box
import cavesurvey.core.sketch.Mark
import cavesurvey.core.geom.P2
import cavesurvey.core.geom.Path2
import cavesurvey.core.sketch.SketchScale
import cavesurvey.core.sketch.SketchSvg
import cavesurvey.core.sketch.SketchView
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import cavesurvey.core.pdf.Pdf

/**
 * Sketches printed on 8.5 x 11 inch pages at the survey's drawing scale (20 ft to the inch,
 * say), on graph paper of ten squares to the inch (or millimetre squares for a metres survey),
 * with the centreline, stations, a scale bar and, on the plan, a north arrow.
 *
 * A drawing too big for one page is cut into sheets along bold grid lines, so the sheets can be
 * trimmed and laid edge to edge. Sheets are named like a map grid (A1, B1, A2...), each edge says
 * which sheet carries on there, and an index page comes first showing how they fit together.
 * Each view takes upright or sideways pages, whichever needs fewer sheets.
 */
object SketchPdf {
    const val LETTER_W = 612.0
    const val LETTER_H = 792.0
    private const val SIDE = 36.0
    private const val TOP = 40.0
    /** Room under the drawing for the next-sheet label and the title strip. */
    private const val BOTTOM = 76.0

    private val INK = Pdf.Colour(0.0, 0.0, 0.0)
    private val SOFT = Pdf.Colour(0.35, 0.35, 0.40)
    private val GRID_FINE = Pdf.Colour(0.80, 0.89, 0.96)
    private val GRID_BOLD = Pdf.Colour(0.55, 0.74, 0.89)
    private val SHEET_EDGE = Pdf.Colour(0.20, 0.45, 0.75)

    /** Points of paper per page metre at the drawing scale. */
    fun pointsPerMetre(ratio: Int) = 1000.0 / ratio / 25.4 * 72.0

    /** How one view is laid out: page size, sheets. */
    class Layout(val drawing: SketchDrawing, val landscape: Boolean, val tiling: SketchDrawing.Tiling) {
        val pageW = if (landscape) LETTER_H else LETTER_W
        val pageH = if (landscape) LETTER_W else LETTER_H
        val pages = tiling.sheets.size + if (tiling.sheets.size > 1) 1 else 0
    }

    /** Upright or sideways, whichever needs fewer sheets (then fewer cells, then upright). */
    fun layout(d: SketchDrawing): Layout {
        fun lay(landscape: Boolean): Layout {
            val w = (if (landscape) LETTER_H else LETTER_W) - 2 * SIDE
            val h = (if (landscape) LETTER_W else LETTER_H) - TOP - BOTTOM
            return Layout(d, landscape, d.tile(w, h))
        }
        val up = lay(false)
        val side = lay(true)
        return if (side.tiling.sheets.size < up.tiling.sheets.size ||
            (side.tiling.sheets.size == up.tiling.sheets.size && side.tiling.cols * side.tiling.rows < up.tiling.cols * up.tiling.rows)) side else up
    }

    fun write(drawings: List<SketchDrawing>, info: SurveyInfo, appVersion: String): ByteArray {
        val pdf = Pdf()
        val layouts = drawings.map { layout(it) }
        val total = layouts.sumOf { it.pages }
        var page = 0
        for (l in layouts) {
            if (l.tiling.sheets.size > 1) {
                // The index takes whichever way round shows the drawing biggest.
                val side = indexScale(l, LETTER_H, LETTER_W) > indexScale(l, LETTER_W, LETTER_H)
                val (w, h) = if (side) LETTER_H to LETTER_W else LETTER_W to LETTER_H
                drawIndex(pdf.page(w, h), w, h, l, info, ++page, total, appVersion)
            }
            for (s in l.tiling.sheets) drawSheet(pdf.page(l.pageW, l.pageH), l, s, info, ++page, total, appVersion)
        }
        return pdf.bytes("${info.name} sketches", "Cave Survey $appVersion")
    }

    /** Draws [d] onto [p] with page metres mapped to points by [t] (which scales by [ptPerM]). */
    /**
     * Draws [d] onto [p] with page metres mapped to points by [t] (which scales by [ptPerM]).
     * With [area] (a sheet, in page metres) only what reaches it is drawn: the rest would be
     * clipped away anyway, and drawing a big sketch onto every one of its sheets made the PDF
     * slow to write and many times bigger.
     */
    private fun drawContent(p: Pdf.Page, d: SketchDrawing, t: Affine, ptPerM: Double, names: Boolean, area: Box? = null) {
        val near = area?.inset(-d.mm(5.0))
        fun reaches(a: P2, b: P2) = near == null || crosses(a, b, near)
        fun reaches(b: Box?) = near == null || (b != null && b.intersects(near))
        fun pt(q: P2) = t.map(q)
        fun line(a: P2, b: P2) = Path2.polyline(listOf(pt(a), pt(b)))
        for ((a, b) in d.centreline.splays) if (reaches(a, b)) p.path(line(a, b), stroke = colour(SketchDrawing.SPLAY_COLOUR), width = max(0.1, d.mm(SketchDrawing.SPLAY_MM) * ptPerM))
        for ((a, b) in d.centreline.legs) if (reaches(a, b)) p.path(line(a, b), stroke = colour(SketchDrawing.LEG_COLOUR), width = max(0.15, d.mm(SketchDrawing.LEG_MM) * ptPerM))
        val boxes = if (near != null) d.markBoxes else null
        for ((i, m) in d.marks.withIndex()) if (boxes == null || reaches(boxes[i])) when (m) {
            is Mark.Fill -> p.path(m.path.transform(t), fill = colour(m.color), opacity = alpha(m.color))
            is Mark.Stroke -> p.path(m.path.transform(t), stroke = colour(m.color), width = max(0.1, m.width * ptPerM),
                dash = m.dash?.map { it * ptPerM }?.toDoubleArray(), opacity = alpha(m.color))
            is Mark.Text -> {
                val c = pt(m.at)
                p.textCentred(c.x, c.y, m.text, m.size * ptPerM, m.angle, colour(m.color), alpha(m.color))
            }
        }
        val station = colour(SketchDrawing.STATION_COLOUR)
        for (l in d.stationLabels) {
            if (near != null && !near.inset(-l.size * l.name.length).contains(l.at)) continue
            val c = pt(l.at)
            val r = max(0.8, d.mm(SketchDrawing.STATION_MM / 2) * ptPerM)
            p.circle(c.x, c.y, r, max(0.2, d.mm(SketchDrawing.STATION_LINE_MM) * ptPerM), station)
            if (names) {
                val size = l.size * ptPerM
                val left = pt(l.leftMid)
                p.textCentred(left.x + Pdf.Font.REGULAR.width(l.name, size) / 2, left.y, l.name, size, colour = station)
            }
        }
    }

    private fun drawSheet(p: Pdf.Page, l: Layout, s: SketchDrawing.Sheet, info: SurveyInfo, page: Int, pages: Int, appVersion: String) {
        val d = l.drawing
        val ptPerM = pointsPerMetre(d.ratio)
        val w = l.tiling.tileW * ptPerM
        val h = l.tiling.tileH * ptPerM
        val left = (l.pageW - w) / 2
        val top = TOP
        // Page metres to points: the sheet's top-left corner lands on the drawing area's.
        val t = Affine.translate(left - s.area.left * ptPerM, top - s.area.top * ptPerM).after(Affine.scale(ptPerM))

        p.save()
        p.clip(left, top, w, h)
        grid(p, d, s.area, t, ptPerM)
        drawContent(p, d, t, ptPerM, names = true, area = s.area)
        p.restore()
        p.rect(left, top, w, h, 0.8, INK)

        // Which sheet carries on past each edge.
        val tiling = l.tiling
        tiling.sheet(s.col, s.row - 1)?.let { p.textCentred(left + w / 2, top - 9, "continues on sheet ${it.name}", 8.0, colour = SHEET_EDGE) }
        tiling.sheet(s.col, s.row + 1)?.let { p.textCentred(left + w / 2, top + h + 9, "continues on sheet ${it.name}", 8.0, colour = SHEET_EDGE) }
        tiling.sheet(s.col - 1, s.row)?.let { p.textCentred(left - 9, top + h / 2, "continues on sheet ${it.name}", 8.0, -90.0, SHEET_EDGE) }
        tiling.sheet(s.col + 1, s.row)?.let { p.textCentred(left + w + 9, top + h / 2, "continues on sheet ${it.name}", 8.0, 90.0, SHEET_EDGE) }

        val gridNote = "grid ${SketchScale.length(d.fineSquare, d.lengthUnit)}, bold ${SketchScale.length(d.boldSquare, d.lengthUnit)}"
        val where = if (tiling.sheets.size > 1) "Sheet ${s.name} of ${tiling.sheets.size}" else ""
        titleStrip(p, l, l.pageW, top + h, info, where, "${d.scaleLabel} · $gridNote", ptPerM, page, pages, appVersion)
    }

    private fun sheetsBox(l: Layout) = l.tiling.sheets.fold(null as Box?) { b, s -> b?.union(s.area) ?: s.area }!!

    private fun indexScale(l: Layout, pageW: Double, pageH: Double): Double {
        val all = sheetsBox(l)
        return min((pageW - 2 * SIDE) / all.width, (pageH - TOP - BOTTOM) / all.height)
    }

    private fun drawIndex(p: Pdf.Page, pageW: Double, pageH: Double, l: Layout, info: SurveyInfo, page: Int, pages: Int, appVersion: String) {
        val d = l.drawing
        val tiling = l.tiling
        val all = sheetsBox(l)
        val ptPerM = indexScale(l, pageW, pageH)
        val w = all.width * ptPerM
        val h = all.height * ptPerM
        val left = (pageW - w) / 2
        val top = TOP
        val t = Affine.translate(left - all.left * ptPerM, top - all.top * ptPerM).after(Affine.scale(ptPerM))
        drawContent(p, d, t, ptPerM, names = true)
        for (s in tiling.sheets) {
            val a = t.map(P2(s.area.left, s.area.top))
            val sw = s.area.width * ptPerM
            val sh = s.area.height * ptPerM
            p.rect(a.x, a.y, sw, sh, 0.8, SHEET_EDGE)
            p.textCentred(a.x + sw / 2, a.y + sh / 2, s.name, min(36.0, sh / 3), colour = SHEET_EDGE, opacity = 0.45, font = Pdf.Font.BOLD)
        }
        val ratio = (pointsPerMetre(1) / ptPerM)
        titleStrip(p, l, pageW, top + h, info, "Index to ${tiling.sheets.size} sheets",
            "Sheets at ${d.scaleLabel}; this index about 1:${roundRatio(ratio)}", ptPerM, page, pages, appVersion)
    }

    /** 1:1234 rounded to two figures, for the index page. */
    private fun roundRatio(r: Double): Int {
        val p = 10.0.pow(max(0.0, floor(log10(r)) - 1))
        return ((r / p).roundToInt() * p).toInt()
    }

    private fun titleStrip(p: Pdf.Page, l: Layout, pageW: Double, drawingBottom: Double, info: SurveyInfo, where: String, scaleText: String,
                           ptPerM: Double, page: Int, pages: Int, appVersion: String) {
        val d = l.drawing
        val left = SIDE
        val right = pageW - SIDE
        val y = drawingBottom + 28
        val view = d.title
        p.text(left, y, "${info.name} — $view", 12.0, Pdf.Font.BOLD)
        p.text(right, y, listOf(where, "page $page of $pages").filter { it.isNotEmpty() }.joinToString(" · "), 9.0, colour = SOFT, align = Pdf.Align.RIGHT)
        p.text(left, y + 14, scaleText, 9.0, colour = SOFT)
        p.text(left, y + 26, (info.caveAndSketcher() + listOf("${info.date}", "Cave Survey $appVersion",
            "print at actual size (100%), not fit to page")).joinToString(" · "), 7.0, colour = SOFT)

        // Scale bar, right-aligned under the page number.
        val bar = SketchScale.bar(ptPerM, d.lengthUnit, 150.0)
        val len = bar.metres * ptPerM
        val x1 = right
        val x0 = right - len
        val by = y + 12
        val units = bar.metres / SketchScale.unitMetres(d.lengthUnit)
        val lead = (units / 10.0.pow(floor(log10(units) + 1e-9))).roundToInt()
        val parts = if (lead == 2) 4 else 5
        for (i in 0 until parts) {
            val a = x0 + len * i / parts
            if (i % 2 == 0) p.fillRect(a, by, len / parts, 4.0, INK)
        }
        p.rect(x0, by, len, 4.0, 0.5, INK)
        p.text(x0, by + 13, "0", 7.0, align = Pdf.Align.CENTRE)
        p.text(x1, by + 13, bar.label, 7.0, align = Pdf.Align.CENTRE)

        if (d.view == SketchView.PLAN) {
            // North arrow: page up is north, as on the sketch screen.
            val nx = x0 - 22
            val ny = y + 2
            p.polygon(listOf(nx to ny - 12, nx + 5 to ny + 6, nx to ny + 2, nx - 5 to ny + 6), 0.6, INK, fill = true)
            p.text(nx, ny - 15, "N", 8.0, Pdf.Font.BOLD, align = Pdf.Align.CENTRE)
        }
    }

    /** Graph paper over [area]: fine squares, every tenth line bold, both on whole squares from page zero. */
    private fun grid(p: Pdf.Page, d: SketchDrawing, area: Box, t: Affine, ptPerM: Double) {
        val sq = d.fineSquare
        val i0 = floor(area.left / sq + 1e-6).toLong()
        val i1 = floor(area.right / sq + 1e-6).toLong()
        val j0 = floor(area.top / sq + 1e-6).toLong()
        val j1 = floor(area.bottom / sq + 1e-6).toLong()
        for (bold in listOf(false, true)) {
            val segs = ArrayList<P2>()
            for (i in i0..i1) if ((Math.floorMod(i, 10L) == 0L) == bold) { segs += P2(i * sq, area.top); segs += P2(i * sq, area.bottom) }
            for (j in j0..j1) if ((Math.floorMod(j, 10L) == 0L) == bold) { segs += P2(area.left, j * sq); segs += P2(area.right, j * sq) }
            val path = Path2(segs.chunked(2).flatMap { (a, b) -> listOf(cavesurvey.core.geom.Seg.MoveTo(t.map(a)), cavesurvey.core.geom.Seg.LineTo(t.map(b))) })
            p.path(path, stroke = if (bold) GRID_BOLD else GRID_FINE, width = if (bold) 0.5 else 0.25)
        }
    }

    private fun colour(argb: Int): Pdf.Colour {
        val hex = SketchSvg.hex(argb).removePrefix("#").toInt(16)
        return Pdf.Colour(((hex shr 16) and 0xff) / 255.0, ((hex shr 8) and 0xff) / 255.0, (hex and 0xff) / 255.0)
    }

    private fun alpha(argb: Int) = ((argb ushr 24) and 0xff) / 255.0
}
