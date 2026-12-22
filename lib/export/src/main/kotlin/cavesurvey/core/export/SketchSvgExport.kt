package cavesurvey.core.export

import cavesurvey.core.SurveyInfo
import cavesurvey.core.geom.Affine
import cavesurvey.core.geom.Box
import cavesurvey.core.sketch.ItemCodec
import cavesurvey.core.sketch.Mark
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.SketchScale
import cavesurvey.core.sketch.SketchSvg
import cavesurvey.core.sketch.SketchView
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * One view of a sketch as an SVG file for finishing a map in Inkscape or Illustrator.
 *
 * The page is the whole drawing at the survey's drawing scale, in millimetres of paper: one
 * unit is one millimetre, so line weights, lettering and the scale bar are their printed size
 * and the file prints at scale. Everything sits in layers that Inkscape shows as such (grid,
 * splays, centreline, stations, sketch with a layer per scrap, title), and each drawn item is
 * its own group named after its symbol, so walls or boulders can be picked out together.
 */
object SketchSvgExport {
    private const val INKSCAPE = "http://www.inkscape.org/namespaces/inkscape"
    private const val MARGIN_MM = 12.0
    private const val TITLE_MM = 30.0
    /** Grid lines one way, about 20 m of paper with millimetre squares. */
    private const val MAX_GRID_LINES = 20_000.0

    fun write(d: SketchDrawing, info: SurveyInfo, appVersion: String): String {
        val k = 1000.0 / d.ratio
        // The drawing plus a margin, squared off to bold grid lines.
        val raw = (d.bounds ?: Box(-1.0, -1.0, 1.0, 1.0)).inset(-d.mm(MARGIN_MM))
        val sq = d.boldSquare
        val b = Box(floor(raw.left / sq) * sq, floor(raw.top / sq) * sq, ceil(raw.right / sq) * sq, ceil(raw.bottom / sq) * sq)
        // Graph paper over kilometres of drawing would never finish: refuse it as the PDF does.
        if (!(b.width / d.fineSquare <= MAX_GRID_LINES && b.height / d.fineSquare <= MAX_GRID_LINES)) throw java.io.IOException(d.tooBig(raw))
        val w = b.width * k
        val drawH = b.height * k
        val h = drawH + TITLE_MM
        val t = Affine.translate(-b.left * k, -b.top * k).after(Affine.scale(k))
        fun pt(p: P2) = t.map(p)

        val view = d.title
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        // "--" can't appear inside an XML comment (a survey called "Pit -- lower" made the file unreadable).
        val note = "${info.name}, ${view.lowercase()}, ${d.scaleLabel}. One unit is one millimetre on paper. Made by Cave Survey $appVersion."
        sb.append("<!-- ${SketchSvg.esc(note).replace("--", "- -").trimEnd('-')} -->\n")
        sb.append("""<svg xmlns="http://www.w3.org/2000/svg" xmlns:inkscape="$INKSCAPE" version="1.1" """)
        sb.append("""width="${n(w)}mm" height="${n(h)}mm" viewBox="0 0 ${n(w)} ${n(h)}">""").append('\n')
        sb.append("<title>").append(SketchSvg.esc("${info.name} — $view")).append("</title>\n")
        sb.append("""<rect id="paper" x="0" y="0" width="${n(w)}" height="${n(h)}" fill="#ffffff"/>""").append('\n')

        // Graph paper: a tenth of an inch (or a millimetre), bold every inch (or centimetre).
        layer(sb, "grid", "Grid") {
            for (bold in listOf(false, true)) {
                val d1 = StringBuilder()
                val f = d.fineSquare
                val i0 = floor(b.left / f + 1e-6).toLong(); val i1 = floor(b.right / f + 1e-6).toLong()
                val j0 = floor(b.top / f + 1e-6).toLong(); val j1 = floor(b.bottom / f + 1e-6).toLong()
                for (i in i0..i1) if ((Math.floorMod(i, 10L) == 0L) == bold) {
                    val x = (i * f - b.left) * k; d1.append("M${n(x)} 0V${n(drawH)}")
                }
                for (j in j0..j1) if ((Math.floorMod(j, 10L) == 0L) == bold) {
                    val y = (j * f - b.top) * k; d1.append("M0 ${n(y)}H${n(w)}")
                }
                sb.append("""<path d="$d1" fill="none" stroke="${if (bold) "#8cbde3" else "#cce3f5"}" stroke-width="${if (bold) "0.18" else "0.09"}"/>""").append('\n')
            }
        }
        layer(sb, "splays", "Splays") {
            for ((a, c) in d.centreline.splays) line(sb, pt(a), pt(c), "#a8a8a8", SketchDrawing.SPLAY_MM)
        }
        layer(sb, "centreline", "Centreline") {
            for ((a, c) in d.centreline.legs) line(sb, pt(a), pt(c), "#d26b00", SketchDrawing.LEG_MM)
        }
        layer(sb, "stations", "Stations") {
            for (l in d.stationLabels) {
                val c = pt(l.at)
                val lm = pt(l.leftMid)
                sb.append("""<g inkscape:label="${SketchSvg.esc(l.name)}">""")
                sb.append("""<circle cx="${n(c.x)}" cy="${n(c.y)}" r="${n(SketchDrawing.STATION_MM / 2)}" fill="none" stroke="#b45000" stroke-width="${n(SketchDrawing.STATION_LINE_MM)}"/>""")
                sb.append("""<text x="${n(lm.x)}" y="${n(lm.y)}" font-size="${n(SketchDrawing.NAME_MM)}" font-family="sans-serif" dominant-baseline="central" fill="#b45000">""")
                sb.append(SketchSvg.esc(l.name)).append("</text></g>\n")
            }
        }
        // Each scrap is a layer of its own inside Sketch, so scraps can be shown, hidden or
        // moved apart in Inkscape. Item numbers are per scrap, so ids carry the scrap's number.
        layer(sb, "sketch", "Sketch") {
            for (scrap in d.scraps) {
                layer(sb, "scrap-${scrap.number}", SketchSvg.esc(scrap.name)) {
                    for (item in scrap.items) {
                        sb.append("""<g id="s${scrap.number}-item-${item.id}" inkscape:label="${SketchSvg.esc(item.symbol)}">""").append('\n')
                        for (m in d.renderer.render(item)) sb.append(markSvg(m, t, k)).append('\n')
                        sb.append("</g>\n")
                    }
                }
            }
        }
        layer(sb, "title", "Title and scale") {
            val y = drawH + 9
            sb.append("""<line x1="0" y1="${n(drawH)}" x2="${n(w)}" y2="${n(drawH)}" stroke="#000000" stroke-width="0.3"/>""").append('\n')
            text(sb, MARGIN_MM / 2, y, "${info.name} — $view", 5.0, bold = true)
            text(sb, MARGIN_MM / 2, y + 7, "${d.scaleLabel} · grid ${SketchScale.length(d.fineSquare, d.lengthUnit)}, bold ${SketchScale.length(d.boldSquare, d.lengthUnit)}", 3.2)
            text(sb, MARGIN_MM / 2, y + 12.5, (info.caveAndSketcher() + listOf("${info.date}", "Cave Survey $appVersion")).joinToString(" · "), 2.6)
            // Scale bar at the right, its length true on paper.
            val bar = SketchScale.bar(k, d.lengthUnit, 55.0)
            val len = bar.metres * k
            val x1 = w - MARGIN_MM / 2 - 6
            val x0 = x1 - len
            val units = bar.metres / SketchScale.unitMetres(d.lengthUnit)
            val lead = (units / 10.0.pow(floor(log10(units) + 1e-9))).roundToInt()
            val parts = if (lead == 2) 4 else 5
            sb.append("""<g id="scale-bar" inkscape:label="Scale bar ${SketchSvg.esc(bar.label)}">""").append('\n')
            for (i in 0 until parts) if (i % 2 == 0) {
                sb.append("""<rect x="${n(x0 + len * i / parts)}" y="${n(y + 2)}" width="${n(len / parts)}" height="1.6" fill="#000000"/>""").append('\n')
            }
            sb.append("""<rect x="${n(x0)}" y="${n(y + 2)}" width="${n(len)}" height="1.6" fill="none" stroke="#000000" stroke-width="0.2"/>""").append('\n')
            text(sb, x0, y + 7, "0", 2.6, anchor = "middle")
            text(sb, x1, y + 7, bar.label, 2.6, anchor = "middle")
            sb.append("</g>\n")
            if (d.view == SketchView.PLAN) {
                val nx = x0 - 9
                val ny = y + 1
                sb.append("""<g id="north" inkscape:label="North arrow"><path d="M${n(nx)} ${n(ny - 4)}L${n(nx + 1.8)} ${n(ny + 2.4)}L${n(nx)} ${n(ny + 1)}L${n(nx - 1.8)} ${n(ny + 2.4)}Z" fill="#000000"/>""")
                text(sb, nx, ny - 5, "N", 2.8, anchor = "middle", bold = true, inline = true)
                sb.append("</g>\n")
            }
        }
        sb.append("</svg>\n")
        return sb.toString()
    }

    private inline fun layer(sb: StringBuilder, id: String, label: String, body: () -> Unit) {
        sb.append("""<g id="$id" inkscape:groupmode="layer" inkscape:label="$label">""").append('\n')
        body()
        sb.append("</g>\n")
    }

    private fun line(sb: StringBuilder, a: P2, b: P2, colour: String, widthMm: Double) {
        sb.append("""<line x1="${n(a.x)}" y1="${n(a.y)}" x2="${n(b.x)}" y2="${n(b.y)}" stroke="$colour" stroke-width="${n(widthMm)}" stroke-linecap="round"/>""").append('\n')
    }

    private fun text(sb: StringBuilder, x: Double, y: Double, s: String, size: Double, anchor: String = "start", bold: Boolean = false, inline: Boolean = false) {
        sb.append("""<text x="${n(x)}" y="${n(y)}" font-size="${n(size)}" font-family="sans-serif" text-anchor="$anchor"${if (bold) " font-weight=\"bold\"" else ""} fill="#000000">""")
        sb.append(SketchSvg.esc(s)).append("</text>")
        if (!inline) sb.append('\n')
    }

    /** A rendered mark in paper millimetres. */
    private fun markSvg(m: Mark, t: Affine, k: Double): String = when (m) {
        is Mark.Fill -> """<path d="${SketchSvg.d(m.path.transform(t))}" fill="${SketchSvg.hex(m.color)}"${SketchSvg.opacity("fill", m.color)} stroke="none"/>"""
        is Mark.Stroke -> buildString {
            append("""<path d="${SketchSvg.d(m.path.transform(t))}" fill="none" stroke="${SketchSvg.hex(m.color)}"${SketchSvg.opacity("stroke", m.color)} stroke-width="${n(m.width * k)}" stroke-linecap="round" stroke-linejoin="round"""")
            m.dash?.let { append(""" stroke-dasharray="${it.joinToString(" ") { v -> n(v * k) }}"""") }
            append("/>")
        }
        is Mark.Text -> buildString {
            val c = t.map(m.at)
            append("""<text x="${n(c.x)}" y="${n(c.y)}" font-size="${n(m.size * k)}" font-family="sans-serif" text-anchor="middle" dominant-baseline="central" fill="${SketchSvg.hex(m.color)}"${SketchSvg.opacity("fill", m.color)}""")
            if (m.angle != 0.0) append(""" transform="rotate(${n(m.angle)} ${n(c.x)} ${n(c.y)})"""")
            append(">").append(SketchSvg.esc(m.text)).append("</text>")
        }
    }

    private fun n(v: Double) = ItemCodec.num(if (v.isFinite()) v else 0.0, 3)
}
