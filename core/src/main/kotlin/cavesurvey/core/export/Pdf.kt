package cavesurvey.core.export

import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * A small PDF writer: lines, rectangles, circles and text in Helvetica, on letter-size pages.
 * It needs no Android graphics, so the same code makes the sheet on the phone and in the
 * tests. Coordinates are points (1/72 inch) measured from the top-left corner.
 */
class Pdf(val width: Double = 612.0, val height: Double = 792.0) {
    enum class Font(val resource: String, val base: String, val widths: IntArray) {
        REGULAR("F1", "Helvetica", HELVETICA), BOLD("F2", "Helvetica-Bold", HELVETICA_BOLD);

        /** Width of [text] at [size] points. */
        fun width(text: String, size: Double): Double =
            text.sumOf { c ->
                when {
                    c.code in 32..126 -> widths[c.code - 32]
                    c == '°' -> 400
                    c == '…' -> 1000
                    c == '·' || c == '•' -> 350
                    else -> 556
                }.toDouble()
            } * size / 1000.0
    }

    data class Colour(val r: Double, val g: Double, val b: Double) {
        fun op(stroke: Boolean) = "${n(r)} ${n(g)} ${n(b)} ${if (stroke) "RG" else "rg"}"
    }

    enum class Align { LEFT, CENTRE, RIGHT }

    inner class Page {
        internal val ops = StringBuilder()
        private fun y(v: Double) = height - v

        fun line(x1: Double, y1: Double, x2: Double, y2: Double, width: Double, colour: Colour) {
            ops.append("${n(width)} w ${colour.op(true)} ${n(x1)} ${n(y(y1))} m ${n(x2)} ${n(y(y2))} l S\n")
        }

        fun rect(x: Double, top: Double, w: Double, h: Double, width: Double, colour: Colour) {
            ops.append("${n(width)} w ${colour.op(true)} ${n(x)} ${n(y(top + h))} ${n(w)} ${n(h)} re S\n")
        }

        fun circle(cx: Double, cy: Double, r: Double, width: Double, colour: Colour) {
            val k = 0.5523 * r
            val yc = y(cy)
            ops.append("${n(width)} w ${colour.op(true)} ")
            ops.append("${n(cx + r)} ${n(yc)} m ")
            ops.append("${n(cx + r)} ${n(yc + k)} ${n(cx + k)} ${n(yc + r)} ${n(cx)} ${n(yc + r)} c ")
            ops.append("${n(cx - k)} ${n(yc + r)} ${n(cx - r)} ${n(yc + k)} ${n(cx - r)} ${n(yc)} c ")
            ops.append("${n(cx - r)} ${n(yc - k)} ${n(cx - k)} ${n(yc - r)} ${n(cx)} ${n(yc - r)} c ")
            ops.append("${n(cx + k)} ${n(yc - r)} ${n(cx + r)} ${n(yc - k)} ${n(cx + r)} ${n(yc)} c S\n")
        }

        /** A filled triangle or other closed shape. */
        fun polygon(points: List<Pair<Double, Double>>, width: Double, colour: Colour, fill: Boolean) {
            ops.append("${n(width)} w ${colour.op(true)} ${colour.op(false)} ")
            points.forEachIndexed { i, (px, py) -> ops.append("${n(px)} ${n(y(py))} ${if (i == 0) "m" else "l"} ") }
            ops.append(if (fill) "b\n" else "s\n")
        }

        /** Text with its baseline at [baseline]. */
        fun text(x: Double, baseline: Double, text: String, size: Double, font: Font = Font.REGULAR,
                 colour: Colour = BLACK, align: Align = Align.LEFT) {
            if (text.isEmpty()) return
            val w = font.width(text, size)
            val left = when (align) { Align.LEFT -> x; Align.CENTRE -> x - w / 2; Align.RIGHT -> x - w }
            ops.append("BT /${font.resource} ${n(size)} Tf ${colour.op(false)} ${n(left)} ${n(y(baseline))} Td (")
            ops.append(escape(text)).append(") Tj ET\n")
        }
    }

    private val pages = ArrayList<Page>()

    fun page(): Page = Page().also { pages += it }

    fun bytes(title: String, producer: String): ByteArray {
        val out = ByteArrayOutputStream()
        val offsets = ArrayList<Int>()
        fun write(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        fun obj(body: String) { offsets += out.size(); write("${offsets.size} 0 obj\n$body\nendobj\n") }
        write("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n")
        val firstPage = 6
        obj("<< /Type /Catalog /Pages 2 0 R >>")
        val kids = pages.indices.joinToString(" ") { "${firstPage + it * 2} 0 R" }
        obj("<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>")
        obj("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>")
        obj("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>")
        obj("<< /Title (${escape(title)}) /Producer (${escape(producer)}) >>")
        for ((i, p) in pages.withIndex()) {
            obj("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${n(width)} ${n(height)}] " +
                "/Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents ${firstPage + i * 2 + 1} 0 R >>")
            val content = latin1(p.ops.toString())
            obj("<< /Length ${content.size} >>\nstream\n${String(content, Charsets.ISO_8859_1)}\nendstream")
        }
        val xref = out.size()
        write("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        for (o in offsets) write(String.format(Locale.ROOT, "%010d 00000 n \n", o))
        write("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R /Info 5 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }

    companion object {
        val BLACK = Colour(0.0, 0.0, 0.0)

        fun n(v: Double): String = LineCodecFree.num(v)

        /** WinAnsi's few characters outside Latin-1, by the byte that stands for them. */
        private val WIN_ANSI = mapOf('€' to 0x80, '…' to 0x85, '‘' to 0x91, '’' to 0x92, '“' to 0x93, '”' to 0x94,
            '•' to 0x95, '–' to 0x96, '—' to 0x97)

        /** Letters WinAnsi lacks become '?'; ( ) and \ are escaped. */
        fun escape(s: String): String = buildString {
            for (c in s) {
                val ch = when {
                    c.code in 32..126 || c.code in 160..255 -> c
                    c in WIN_ANSI -> WIN_ANSI.getValue(c).toChar()
                    else -> '?'
                }
                if (ch == '(' || ch == ')' || ch == '\\') append('\\')
                append(ch)
            }
        }

        private fun latin1(s: String): ByteArray = ByteArray(s.length) { i -> s[i].code.coerceAtMost(255).toByte() }

        // Adobe's metrics for the two standard fonts, characters 32 to 126, in 1/1000 em.
        private val HELVETICA = intArrayOf(278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278,
            556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556, 1015, 667, 667, 722, 722, 667,
            611, 778, 722, 278, 500, 667, 556, 833, 722, 778, 667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278,
            278, 278, 469, 556, 333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556, 556, 556,
            333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584)
        private val HELVETICA_BOLD = intArrayOf(278, 333, 474, 556, 556, 889, 722, 238, 333, 333, 389, 584, 278, 333, 278,
            278, 556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 333, 333, 584, 584, 584, 611, 975, 722, 722, 722, 722,
            667, 611, 778, 722, 278, 556, 722, 611, 833, 722, 778, 667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611,
            333, 278, 333, 584, 556, 333, 556, 611, 556, 611, 556, 333, 611, 611, 278, 278, 556, 278, 889, 611, 611, 611,
            611, 389, 556, 333, 611, 556, 778, 556, 556, 500, 389, 280, 389, 584)
    }
}

private object LineCodecFree {
    fun num(v: Double): String {
        var s = String.format(Locale.ROOT, "%.2f", v)
        if ('.' in s) s = s.trimEnd('0').trimEnd('.')
        return if (s == "-0") "0" else s
    }
}
