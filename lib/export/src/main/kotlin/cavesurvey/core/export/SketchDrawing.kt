package cavesurvey.core.export

import cavesurvey.core.Shot
import cavesurvey.core.SurveyInfo
import cavesurvey.core.geom.Box
import cavesurvey.core.sketch.DrawingScale
import cavesurvey.core.sketch.Mark
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.Reshape
import cavesurvey.core.sketch.ScrapIndex
import cavesurvey.core.sketch.Scraps
import cavesurvey.core.sketch.SketchItem
import cavesurvey.core.sketch.SketchPlacement
import cavesurvey.core.sketch.SketchRenderer
import cavesurvey.core.sketch.SketchScale
import cavesurvey.core.sketch.SketchStore
import cavesurvey.core.sketch.SketchSvg
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.sketch.SymbolLibrary
import java.io.File
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** One scrap of a view, numbered as on the sketch screen, with its items. */
data class SketchScrap(val number: Int, val items: List<SketchItem>, val name: String = Scraps.name(number))

/**
 * One view of a survey's sketch (plan or profile), made ready to print or export: the drawn
 * items of all its scraps rendered at the survey's drawing scale, and the centreline they were
 * drawn on. Everything is in page metres, y down, as on the sketch screen.
 */
class SketchDrawing(
    val view: SketchView,
    /** Every drawn item, all scraps together, scrap 1 first. */
    val items: List<SketchItem>,
    val centreline: SketchSvg.Centreline,
    /** The drawing scale, 1:[ratio]. */
    val ratio: Int,
    val lengthUnit: String,
    /** Something the person should know about this view's export, or null. */
    val note: String? = null,
    library: SymbolLibrary = SymbolLibrary.default,
    /** The same items by scrap, for formats that keep scraps apart (each is its own SVG layer). */
    val scraps: List<SketchScrap> = listOf(SketchScrap(1, items)),
    /** The bearing a projected profile looks along, degrees; null for the other views. */
    val facing: Double? = null,
) {
    /** The view's name for titles: "Plan", "Extended profile", "Projected profile facing 045° (NE)". */
    val title: String get() = when (view) {
        SketchView.PLAN -> "Plan"
        SketchView.PROFILE -> "Extended profile"
        SketchView.PROJECTED -> "Projected profile" + (facing?.let {
            " facing ${cavesurvey.core.plot.bearingLabel(it)} (${cavesurvey.core.plot.compassPoint(it)})"
        } ?: "")
    }

    companion object {
        /** Centreline sizes on paper, in millimetres. */
        const val LEG_MM = 0.25
        const val SPLAY_MM = 0.12
        const val STATION_MM = 1.4
        const val STATION_LINE_MM = 0.2
        const val NAME_MM = 2.2
        const val LEG_COLOUR = 0xffd26b00.toInt()
        const val SPLAY_COLOUR = 0xffa8a8a8.toInt()
        const val STATION_COLOUR = 0xffb45000.toInt()

        /**
         * The view as saved, every scrap, on the survey's current station positions, or null
         * if nothing has been drawn in it. A small position change from new shots or a Survex
         * run is applied, as the sketch screen would apply it quietly; a bigger one waits for
         * the person to see it on the sketch screen, so the view is exported as drawn and
         * [note] says so. Empty scraps are left out.
         */
        fun load(folder: File, view: SketchView, info: SurveyInfo, shots: List<Shot>,
                 survex: cavesurvey.core.survex.SurvexResult?): SketchDrawing? {
            val index = ScrapIndex.load(folder)
            val saved = SketchStore.scraps(folder, view, index).mapNotNull { n ->
                SketchStore.read(folder, view, n)?.takeIf { it.isNotEmpty() }?.let { n to it }
            }.toMap()
            if (saved.isEmpty()) return null
            // A projected sketch faces the bearing it was drawn for; one with none saved faces the best broadside.
            val facing = if (view != SketchView.PROJECTED) null else cavesurvey.core.sketch.ProjectedFacing.load(folder)
                ?: cavesurvey.core.plot.ProjectedProfile.bestFacing(cavesurvey.core.survex.CavernLayout(survex).layout(info, shots))
            val placed = SketchPlacement.place(view, info, shots, survex, facing)
            val change = Reshape.compute(saved, placed.frames)
            var note: String? = null
            val scraps = saved.map { (n, items) ->
                val r = change.of(n)
                SketchScrap(n, name = index.name(view, n), items = when {
                    r == null || r.isEmpty -> items
                    !change.needsPreview -> {
                        val moved = r.changes.associate { it.first.id to it.second }
                        items.map { moved[it.id] ?: it }
                    }
                    else -> items
                })
            }
            if (change.needsPreview) {
                note = "The ${view.label.lowercase()}${if (view == SketchView.PROJECTED) " profile" else ""} was exported as drawn, though the stations have moved since. " +
                    "Open the sketch and choose Reshape drawing to fit it to them."
            }
            return SketchDrawing(view, scraps.flatMap { it.items }, placed.centreline, DrawingScale.load(folder, info.lengthUnit),
                info.lengthUnit, note, scraps = scraps,
                facing = facing)
        }
    }

    val renderer = SketchRenderer(library, ratio)
    val marks: List<Mark> = items.flatMap { renderer.render(it) }

    /**
     * A box around each of [marks], in the same order, generous enough for rotated text and
     * thick lines: a sheet of a tiled PDF draws only the marks whose box reaches it.
     */
    val markBoxes: List<Box?> by lazy {
        marks.map { m ->
            when (m) {
                is Mark.Text -> {
                    val r = kotlin.math.hypot(m.size * m.text.length * 0.35, m.size) * 1.5
                    Box(m.at.x - r, m.at.y - r, m.at.x + r, m.at.y + r)
                }
                else -> SketchSvg.markBounds(m)?.inset(-mm(1.0))
            }
        }
    }

    /** Page metres for a length on paper in millimetres. */
    fun mm(paperMm: Double) = paperMm * ratio / 1000.0

    /** A graph-paper square (a tenth of an inch, or a millimetre) and the bold square of ten. */
    val fineSquare = SketchScale.paperSquare(ratio, lengthUnit)
    val boldSquare = fineSquare * 10

    /** "20 ft to 1 in (1:240)", "1:200". */
    val scaleLabel: String = SketchScale.ratioLabel(ratio, lengthUnit).let { if (it.startsWith("1:")) it else "$it (1:$ratio)" }

    /** A station name's lettering: where its left end sits (on the baseline's middle) and its size. */
    data class StationLabel(val name: String, val at: P2, val leftMid: P2, val size: Double)

    val stationLabels: List<StationLabel> = centreline.stations.map { (name, p) ->
        val r = mm(STATION_MM / 2)
        StationLabel(name, p, P2(p.x + r + mm(0.6), p.y - r - mm(NAME_MM * 0.45)), mm(NAME_MM))
    }

    /** Rough width of a station name, for working out what a sheet shows. */
    private fun labelWidth(l: StationLabel) = l.size * 0.6 * l.name.length

    /** Short straight pieces and boxes covering everything drawn, splays left out. */
    internal val segments: List<Pair<P2, P2>>
    internal val boxes: List<Box>

    init {
        val segs = ArrayList<Pair<P2, P2>>()
        val bx = ArrayList<Box>()
        for (m in marks) when (m) {
            is Mark.Text -> SketchSvg.markBounds(m)?.let { bx += it }
            is Mark.Fill, is Mark.Stroke -> {
                val path = if (m is Mark.Fill) m.path else (m as Mark.Stroke).path
                for (c in path.flatten(mm(0.5))) {
                    val pts = if (c.closed) c.points + c.points.first() else c.points
                    if (pts.size == 1) segs += pts[0] to pts[0]
                    for (i in 1 until pts.size) segs += pts[i - 1] to pts[i]
                }
            }
        }
        segs += centreline.legs
        for (l in stationLabels) {
            val r = mm(STATION_MM / 2)
            bx += Box(l.at.x - r, l.at.y - r, l.at.x + r, l.at.y + r)
            bx += Box(l.leftMid.x, l.leftMid.y - l.size / 2, l.leftMid.x + labelWidth(l), l.leftMid.y + l.size / 2)
        }
        segments = segs
        boxes = bx
    }

    /** Everything drawn (splays left out), or null for an empty drawing. */
    val bounds: Box? = run {
        var b: Box? = null
        for ((p, q) in segments) b = (b ?: Box(p.x, p.y, p.x, p.y)).include(p).include(q)
        for (x in boxes) b = b?.union(x) ?: x
        b
    }

    /** One sheet of paper's worth of the drawing, named like a map grid: columns A, B, C; rows 1, 2, 3. */
    data class Sheet(val col: Int, val row: Int, val area: Box) {
        val name: String get() = colName(col) + (row + 1)
    }

    /**
     * The drawing cut into sheets of [cols] by [rows], each [area] page metres; [sheets] are the
     * ones with something on them, in reading order.
     */
    class Tiling(val cols: Int, val rows: Int, val tileW: Double, val tileH: Double, val sheets: List<Sheet>) {
        private val at = sheets.associateBy { it.col to it.row }
        fun sheet(col: Int, row: Int): Sheet? = at[col to row]
    }

    /**
     * Cuts the drawing into sheets whose drawing area fits [widthPt] by [heightPt] points of
     * paper. Each sheet is a whole number of bold grid squares (inches or centimetres) and
     * the cuts fall on bold grid lines, so sheets laid edge to edge line up square for square.
     * Sheets with nothing on them are left out.
     */
    fun tile(widthPt: Double, heightPt: Double): Tiling {
        val b = (bounds ?: Box(-1.0, -1.0, 1.0, 1.0)).inset(-mm(3.0))
        val boldPt = boldSquare * 1000.0 / ratio / 25.4 * 72.0
        val tileW = max(1, floor(widthPt / boldPt + 1e-6).toInt()) * boldSquare
        val tileH = max(1, floor(heightPt / boldPt + 1e-6).toInt()) * boldSquare
        fun cut(lo: Double, hi: Double, size: Double): Pair<Double, Int> {
            var n = max(1, ceil((hi - lo) / size - 1e-9).toInt())
            val slack = n * size - (hi - lo)
            val start = floor((lo - slack / 2) / boldSquare + 1e-9) * boldSquare
            if (start + n * size < hi - 1e-9) n++
            return start to n
        }
        // Refuse a drawing too big to print rather than run out of memory: a line drawn far from
        // the rest, or a mistyped leg, can spread it over kilometres of paper.
        val across = (b.right - b.left) / tileW
        val down = (b.bottom - b.top) / tileH
        if (!(across * down <= MAX_GRID)) throw java.io.IOException(tooBig(b))
        val (x0, cols) = cut(b.left, b.right, tileW)
        val (y0, rows) = cut(b.top, b.bottom, tileH)
        val used = Array(rows) { BooleanArray(cols) }
        fun colOf(x: Double) = floor((x - x0) / tileW).toInt()
        fun rowOf(y: Double) = floor((y - y0) / tileH).toInt()
        fun area(c: Int, r: Int) = Box(x0 + c * tileW, y0 + r * tileH, x0 + (c + 1) * tileW, y0 + (r + 1) * tileH)
        for ((p, q) in segments) {
            val c0 = colOf(min(p.x, q.x)).coerceIn(0, cols - 1); val c1 = colOf(max(p.x, q.x)).coerceIn(0, cols - 1)
            val r0 = rowOf(min(p.y, q.y)).coerceIn(0, rows - 1); val r1 = rowOf(max(p.y, q.y)).coerceIn(0, rows - 1)
            for (r in r0..r1) for (c in c0..c1) if (!used[r][c] && crosses(p, q, area(c, r))) used[r][c] = true
        }
        for (x in boxes) {
            val c0 = colOf(x.left).coerceIn(0, cols - 1); val c1 = colOf(x.right).coerceIn(0, cols - 1)
            val r0 = rowOf(x.top).coerceIn(0, rows - 1); val r1 = rowOf(x.bottom).coerceIn(0, rows - 1)
            for (r in r0..r1) for (c in c0..c1) used[r][c] = true
        }
        val sheets = ArrayList<Sheet>()
        for (r in 0 until rows) for (c in 0 until cols) if (used[r][c]) sheets += Sheet(c, r, area(c, r))
        if (sheets.isEmpty()) sheets += Sheet(0, 0, area(0, 0))
        if (sheets.size > MAX_SHEETS) throw java.io.IOException(tooBig(b, sheets.size))
        return Tiling(cols, rows, tileW, tileH, sheets)
    }
}

/** Sheets a drawing may be cut into, and grid squares it may cover, before it is refused as too big to print. */
private const val MAX_SHEETS = 1000
private const val MAX_GRID = 1_000_000.0

internal fun SketchDrawing.tooBig(b: Box, sheets: Int? = null): String {
    val w = SketchScale.length(b.width, lengthUnit)
    val h = SketchScale.length(b.height, lengthUnit)
    return "The ${title.lowercase()} is too big to print at 1:$ratio: it spans $w by $h" +
        (sheets?.let { ", $it sheets" } ?: "") + ". Look for a line drawn far from the rest of the sketch."
}

/** "A" to "Z", then "AA", "AB" and so on. */
internal fun colName(i: Int): String {
    var n = i
    val sb = StringBuilder()
    do { sb.insert(0, 'A' + n % 26); n = n / 26 - 1 } while (n >= 0)
    return sb.toString()
}

/** Whether the straight piece from [p] to [q] touches [b] (Liang and Barsky's clip test). */
internal fun crosses(p: P2, q: P2, b: Box): Boolean {
    var t0 = 0.0
    var t1 = 1.0
    val dx = q.x - p.x
    val dy = q.y - p.y
    for ((pp, qq) in listOf(-dx to p.x - b.left, dx to b.right - p.x, -dy to p.y - b.top, dy to b.bottom - p.y)) {
        if (pp == 0.0) { if (qq < 0) return false; continue }
        val t = qq / pp
        if (pp < 0) { if (t > t1) return false; if (t > t0) t0 = t } else { if (t < t0) return false; if (t < t1) t1 = t }
    }
    return true
}
