package cavesurvey.core.sheet

import cavesurvey.core.Lengths
import cavesurvey.core.ShotFlag
import java.time.format.DateTimeFormatter
import java.util.Locale
import cavesurvey.core.formats.ExportData
import cavesurvey.core.formats.fmt
import cavesurvey.core.pdf.Pdf

/**
 * The survey "printed" on 8.5 x 11 inch pages laid out like a paper survey sheet: stations
 * down the left, each leg between two station rows with its distance, and its azimuth and
 * inclination as foresight (FS) and backsight (BS), then LRUD and notes per station. Splays
 * are not listed; they give the LRUD.
 *
 * Eleven station rows and ten legs fit a page. Where the survey branches, the next leg starts
 * a new station row and the leg space before it is left empty. Each new page starts with the
 * station the last page ended on, as a surveyor would.
 */
object SurveySheet {
    const val STATIONS_PER_PAGE = 11
    const val LEGS_PER_PAGE = STATIONS_PER_PAGE - 1

    /** One station row and the leg slot below it (null when nothing joins it to the next row). */
    data class Row(val station: String, val legBelow: ExportData.Leg?)

    /** Rows for every page, in order. */
    fun pages(data: ExportData): List<List<Row>> {
        val stations = ArrayList<String>()
        val slots = ArrayList<ExportData.Leg?>()
        for (leg in data.legs) {
            if (stations.isEmpty() || stations.last() != leg.from) {
                if (stations.isNotEmpty()) slots += null
                stations += leg.from
            }
            slots += leg
            stations += leg.to
        }
        if (stations.isEmpty()) return listOf(emptyList())
        val pages = ArrayList<List<Row>>()
        var i = 0
        while (true) {
            val end = minOf(i + STATIONS_PER_PAGE, stations.size)
            pages += (i until end).map { Row(stations[it], if (it < end - 1) slots[it] else null) }
            if (end >= stations.size) break
            // Carry the last station over, unless nothing leads on from it.
            i = if (slots[end - 1] != null) end - 1 else end
        }
        return pages
    }

    private val BLUE = Pdf.Colour(0.36, 0.66, 0.82)
    private val INK = Pdf.Colour(0.05, 0.05, 0.12)
    private val SOFT = Pdf.Colour(0.35, 0.35, 0.40)
    private const val THICK = 1.6
    private const val THIN = 0.5

    // Columns, in points from the left edge.
    private const val L = 36.0
    private const val STATION_W = 96.0
    private const val NUM_W = 64.0
    private const val SIDE_W = 32.0
    private const val R = 556.0
    private val xDist = L + STATION_W
    private val xAz = xDist + NUM_W
    private val xInc = xAz + NUM_W
    private val xLrud = xInc + NUM_W
    private val xNotes = xLrud + 4 * SIDE_W

    // Rows, in points from the top.
    private const val T = 48.0
    private const val ROW = 56.0
    private const val HALF = ROW / 2
    private val firstRow = T + ROW
    private val firstSlot = T + ROW + HALF
    private val tableBottom = T + ROW * (STATIONS_PER_PAGE + 1)

    fun write(data: ExportData, appVersion: String): ByteArray {
        val pdf = Pdf()
        val all = pages(data)
        for ((index, rows) in all.withIndex()) drawPage(pdf.page(), data, rows, index + 1, all.size, appVersion)
        return pdf.bytes("${data.info.name} survey sheet", "Cave Survey $appVersion")
    }

    private fun drawPage(p: Pdf.Page, data: ExportData, rows: List<Row>, page: Int, pages: Int, appVersion: String) {
        val info = data.info
        val unit = Lengths.short(info.lengthUnit)
        val angle = if (info.angleUnit == "grads") "grad" else "deg"

        // The survey comment, in the margin above the table where the page number leaves room.
        surveyComment(p, info.commentLines())

        // Page x of y.
        p.text(R - 76, T - 14, "Page", 12.0, colour = BLUE)
        blank(p, R - 48, R - 34, T - 14, page.toString())
        p.text(R - 30, T - 14, "of", 12.0, colour = BLUE)
        blank(p, R - 16, R, T - 14, pages.toString())

        // Station column.
        p.rect(L, T, STATION_W, ROW * (STATIONS_PER_PAGE + 1), THICK, BLUE)
        p.text(L + STATION_W / 2, T + 22, "Station", 11.0, colour = BLUE, align = Pdf.Align.CENTRE)
        triangle(p, L + STATION_W / 2, T + 38)
        for (i in 0..STATIONS_PER_PAGE - 1) p.line(L, firstRow + i * ROW, L + STATION_W, firstRow + i * ROW, THICK, BLUE)

        // Middle block: project title, then distance, azimuth, inclination.
        val slotsBottom = firstSlot + LEGS_PER_PAGE * ROW
        p.line(xDist, T, xLrud, T, THICK, BLUE)
        p.text((xDist + xLrud) / 2, T + 15, "Cave Survey Project:", 13.0, colour = BLUE, align = Pdf.Align.CENTRE)
        p.line(xDist + 10, T + 36, xLrud - 10, T + 36, THIN, BLUE)
        fitText(p, (xDist + xLrud) / 2, T + 33, info.name, 11.0, xLrud - xDist - 24, Pdf.Font.BOLD, Pdf.Align.CENTRE)
        val sub = T + 42
        p.line(xDist, sub, xLrud, sub, THICK, BLUE)
        p.line(xAz, sub, xAz, slotsBottom, THICK, BLUE)
        p.line(xInc, sub, xInc, slotsBottom, THICK, BLUE)
        p.line(xDist + NUM_W, slotsBottom, xDist + NUM_W, tableBottom, THICK, BLUE)
        p.line(xDist, tableBottom, xDist + NUM_W, tableBottom, THICK, BLUE)
        p.line(xDist + NUM_W, slotsBottom, xLrud, slotsBottom, THICK, BLUE)
        for ((x, label) in listOf(xDist to "Distance", xAz to "Azimuth", xInc to "Inclination")) {
            p.text(x + NUM_W / 2, sub + 12, label, 9.5, colour = BLUE, align = Pdf.Align.CENTRE)
        }
        // Little drawings under the labels, as on the paper sheet, with the unit beside each.
        arrowH(p, xDist + 8, xDist + NUM_W - 22, sub + 22)
        p.text(xDist + NUM_W - 6, sub + 25, unit, 7.5, colour = BLUE, align = Pdf.Align.RIGHT)
        north(p, xAz + NUM_W / 2 - 6, sub + 24)
        p.text(xAz + NUM_W - 6, sub + 25, angle, 7.5, colour = BLUE, align = Pdf.Align.RIGHT)
        p.line(xInc + 8, sub + 26, xInc + 34, sub + 26, THIN, BLUE)
        p.line(xInc + 8, sub + 26, xInc + 32, sub + 19, THIN, BLUE)
        p.text(xInc + NUM_W - 6, sub + 25, angle, 7.5, colour = BLUE, align = Pdf.Align.RIGHT)
        for (k in 0..LEGS_PER_PAGE) p.line(xDist, firstSlot + k * ROW, xLrud, firstSlot + k * ROW, THICK, BLUE)
        for (k in 0 until LEGS_PER_PAGE) {
            val top = firstSlot + k * ROW
            p.line(xAz, top + HALF, xLrud, top + HALF, THIN, BLUE)
            for (x in listOf(xAz, xInc)) {
                p.text(x + 3, top + 7, "FS", 5.5, colour = BLUE)
                p.text(x + 3, top + HALF + 7, "BS", 5.5, colour = BLUE)
            }
        }
        p.text(xAz + 6, slotsBottom + 18, "Total survey on this page", 9.5, colour = BLUE)

        // LRUD and notes block.
        p.rect(xLrud, T, R - xLrud, ROW * (STATIONS_PER_PAGE + 1), THICK, BLUE)
        for (i in 0 until 4) {
            val x = xLrud + i * SIDE_W
            if (i > 0) p.line(x, T, x, tableBottom, THIN, BLUE)
            val cx = x + SIDE_W / 2
            p.text(cx, T + 18, "LRUD"[i].toString(), 11.0, colour = BLUE, align = Pdf.Align.CENTRE)
            when (i) {
                0 -> arrowH(p, cx + 8, cx - 8, T + 30)
                1 -> arrowH(p, cx - 8, cx + 8, T + 30)
                2 -> arrowV(p, cx, T + 44, T + 26)
                3 -> arrowV(p, cx, T + 26, T + 44)
            }
            p.text(x + SIDE_W - 3, T + ROW - 4, unit, 6.0, colour = BLUE, align = Pdf.Align.RIGHT)
        }
        p.line(xNotes, T, xNotes, tableBottom, THICK, BLUE)
        p.text((xNotes + R) / 2, T + 30, "Notes", 11.0, colour = BLUE, align = Pdf.Align.CENTRE)
        for (i in 0 until STATIONS_PER_PAGE) p.line(xLrud, firstRow + i * ROW, R, firstRow + i * ROW, THICK, BLUE)

        // Holes for a ring binder, as on the paper sheet.
        for (y in listOf(1.0, 2.5, 4.0, 8.0, 9.5, 11.0)) p.circle(R + 22, T + y * ROW, 5.5, THIN, BLUE)

        // The readings.
        var total = 0.0
        for ((i, row) in rows.withIndex()) {
            val top = firstRow + i * ROW
            fitText(p, L + STATION_W / 2, top + HALF + 5, row.station, 14.0, STATION_W - 10, Pdf.Font.BOLD, Pdf.Align.CENTRE)
            data.lrud[row.station]?.let { l ->
                // Typed sides in ink; sides estimated from the splays in grey.
                val typed = data.typed[row.station]?.sides
                l.sides.forEachIndexed { k, v ->
                    if (v != null) fitText(p, xLrud + k * SIDE_W + SIDE_W / 2, top + HALF + 4, fmt(v, 1), 10.0, SIDE_W - 4,
                        Pdf.Font.REGULAR, Pdf.Align.CENTRE, if (typed?.get(k) != null) INK else SOFT)
                }
            }
            notes(p, notesFor(data, row), top)
            val leg = row.legBelow
            if (leg == null) {
                // A gap where the survey branches: the next row starts again from an earlier station.
                if (i < rows.size - 1) p.text(xDist + NUM_W / 2, firstSlot + i * ROW + HALF + 3, "branch", 7.0,
                    colour = SOFT, align = Pdf.Align.CENTRE)
                continue
            }
            total += leg.distance
            val slot = firstSlot + i * ROW
            fitText(p, xDist + NUM_W / 2, slot + HALF + 4, fmt(leg.distance, 2), 12.0, NUM_W - 8, Pdf.Font.REGULAR, Pdf.Align.CENTRE)
            if (leg.shotCount > 1) {
                p.text(xDist + NUM_W / 2, slot + ROW - 5, "mean of ${leg.shotCount}", 6.0, colour = SOFT, align = Pdf.Align.CENTRE)
            }
            reading(p, xAz, slot, fmt(leg.fore.azimuth, 1), leg.back?.let { fmt(it.azimuth, 1) })
            reading(p, xInc, slot, signed(leg.fore.clino), leg.back?.let { signed(it.clino) })
        }
        if (rows.any { it.legBelow != null }) {
            fitText(p, xDist + NUM_W / 2, slotsBottom + 19, fmt(total, 2) + " " + unit, 10.5, NUM_W - 6, Pdf.Font.BOLD, Pdf.Align.CENTRE)
        }

        // Footer: date, cave and sketcher, as on the paper sheet. Ones the survey leaves empty
        // (surveys made before the app asked) stay blank lines to write on.
        val fy = tableBottom + 26
        p.text(L, fy, "Date:", 12.0, colour = BLUE)
        blank(p, L + 34, L + 160, fy, info.date.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)))
        p.text(L + 178, fy, "Cave:", 12.0, colour = BLUE)
        blank(p, L + 212, L + 356, fy, info.cave.trim())
        p.text(L + 372, fy, "Sketcher:", 12.0, colour = BLUE)
        blank(p, L + 426, R, fy, info.sketcher.trim())
        val small = buildList {
            if (info.team.isNotBlank()) add("Team: " + info.team.trim())
            if (info.instrument.isNotBlank()) add("Instrument: " + info.instrument.trim())
            add("Lengths in ${if (Lengths.isFeet(info.lengthUnit)) "feet" else "metres"}, angles in ${if (angle == "deg") "degrees" else "grads"}, as read")
            info.declination?.let { add("declination ${fmt(it, 2)}° not applied") }
            add("LRUD as typed; grey where estimated from splays")
            add("Cave Survey $appVersion")
        }.joinToString(" · ")
        fitText(p, L, fy + 18, small, 7.0, R - L, Pdf.Font.REGULAR, Pdf.Align.LEFT, SOFT)
    }

    /**
     * Up to three lines of the survey comment at the top left of every page, shrinking a little
     * to fit, and cut with "…" when longer. Each line typed starts a new line here.
     */
    private fun surveyComment(p: Pdf.Page, lines: List<String>) {
        if (lines.isEmpty()) return
        val label = "Comment: "
        val labelSize = 8.0
        val labelW = Pdf.Font.REGULAR.width(label, labelSize)
        val width = R - 84 - L - labelW
        var size = 8.0
        fun lay(sz: Double) = lines.flatMap { wrap(it, sz, width) }
        var laid = lay(size)
        while (laid.size > 3 && size > 6.5) { size -= 0.5; laid = lay(size) }
        val shown = if (laid.size > 3) laid.take(2) + (laid[2].trimEnd() + " …") else laid
        val top = 14.0
        p.text(L, top + labelSize, label, labelSize, colour = BLUE)
        shown.forEachIndexed { i, l -> p.text(L + labelW, top + size + i * size * 1.15, l, size, colour = INK) }
    }

    private fun notesFor(data: ExportData, row: Row): String = buildList {
        row.legBelow?.let { leg ->
            if (ShotFlag.DUPLICATE in leg.flags) add("duplicate")
            if (ShotFlag.SURFACE in leg.flags) add("surface")
            leg.comment?.let { add(it) }
        }
        data.splays[row.station].orEmpty().mapNotNull { it.comment?.trim()?.takeIf { c -> c.isNotEmpty() } }
            .distinct().forEach { add(it) }
    }.distinct().joinToString("; ")

    private fun notes(p: Pdf.Page, text: String, top: Double) {
        if (text.isBlank()) return
        val width = R - xNotes - 8
        var size = 8.0
        var lines = wrap(text, size, width)
        while (lines.size * size * 1.15 > ROW - 6 && size > 5.5) {
            size -= 0.5
            lines = wrap(text, size, width)
        }
        val max = ((ROW - 6) / (size * 1.15)).toInt()
        val shown = if (lines.size > max) lines.take(max - 1) + (lines[max - 1].trimEnd() + " …").let { listOf(it) } else lines
        shown.forEachIndexed { i, l -> p.text(xNotes + 4, top + 4 + size + i * size * 1.15, l, size, colour = INK) }
    }

    private fun wrap(text: String, size: Double, width: Double): List<String> {
        val out = ArrayList<String>()
        var line = ""
        for (word in text.split(Regex("\\s+"))) {
            val tryLine = if (line.isEmpty()) word else "$line $word"
            if (Pdf.Font.REGULAR.width(tryLine, size) <= width) { line = tryLine; continue }
            if (line.isNotEmpty()) out += line
            // A word wider than the box is cut where it must be.
            var w = word
            while (Pdf.Font.REGULAR.width(w, size) > width && w.length > 1) {
                var n = w.length - 1
                while (n > 1 && Pdf.Font.REGULAR.width(w.take(n), size) > width) n--
                out += w.take(n)
                w = w.drop(n)
            }
            line = w
        }
        if (line.isNotEmpty()) out += line
        return out
    }

    private fun reading(p: Pdf.Page, x: Double, slot: Double, fore: String, back: String?) {
        fitText(p, x + NUM_W / 2 + 4, slot + HALF - 8, fore, 11.0, NUM_W - 16, Pdf.Font.REGULAR, Pdf.Align.CENTRE)
        if (back != null) fitText(p, x + NUM_W / 2 + 4, slot + ROW - 8, back, 11.0, NUM_W - 16, Pdf.Font.REGULAR, Pdf.Align.CENTRE)
    }

    private fun signed(v: Double) = fmt(v, 1).let { if (it.startsWith("-") || it == "0.0") it else "+$it" }

    /** Text shrunk until it fits [maxWidth]. */
    private fun fitText(p: Pdf.Page, x: Double, baseline: Double, text: String, size: Double, maxWidth: Double,
                        font: Pdf.Font, align: Pdf.Align, colour: Pdf.Colour = INK) {
        var s = size
        while (s > 5.0 && font.width(text, s) > maxWidth) s -= 0.5
        var t = text
        while (t.length > 1 && font.width(t, s) > maxWidth) t = t.dropLast(2) + "…"
        p.text(x, baseline, t, s, font, colour, align)
    }

    /** A line to write on, with [value] written on it. */
    private fun blank(p: Pdf.Page, x1: Double, x2: Double, baseline: Double, value: String) {
        p.line(x1, baseline + 2, x2, baseline + 2, THIN, BLUE)
        if (value.isNotEmpty()) fitText(p, (x1 + x2) / 2, baseline, value, 11.0, x2 - x1 - 2, Pdf.Font.REGULAR, Pdf.Align.CENTRE)
    }

    private fun triangle(p: Pdf.Page, cx: Double, cy: Double) {
        p.polygon(listOf(cx to cy - 7, cx + 8 to cy + 6, cx - 8 to cy + 6), THIN * 1.4, BLUE, fill = false)
        p.circle(cx, cy + 2, 0.6, 1.0, BLUE)
    }

    private fun arrowH(p: Pdf.Page, from: Double, to: Double, y: Double) {
        p.line(from, y, to, y, THIN, BLUE)
        val d = if (to > from) -3.5 else 3.5
        p.polygon(listOf(to to y, to + d to y - 1.8, to + d to y + 1.8), THIN, BLUE, fill = true)
        if (from < to && to - from > 30) {
            p.polygon(listOf(from to y, from + 3.5 to y - 1.8, from + 3.5 to y + 1.8), THIN, BLUE, fill = true)
        }
    }

    private fun arrowV(p: Pdf.Page, x: Double, from: Double, to: Double) {
        p.line(x, from, x, to, THIN, BLUE)
        val d = if (to > from) -3.5 else 3.5
        p.polygon(listOf(x to to, x - 1.8 to to + d, x + 1.8 to to + d), THIN, BLUE, fill = true)
    }

    /** A small compass mark: N over a needle. */
    private fun north(p: Pdf.Page, x: Double, y: Double) {
        p.text(x, y - 6, "N", 5.0, colour = BLUE, align = Pdf.Align.CENTRE)
        p.line(x, y - 5, x, y + 3, THIN, BLUE)
        p.polygon(listOf(x to y - 1, x + 9 to y + 2, x to y + 3), THIN, BLUE, fill = false)
    }
}
