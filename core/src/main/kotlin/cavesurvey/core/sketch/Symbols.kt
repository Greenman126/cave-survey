package cavesurvey.core.sketch

import java.io.InputStream

/*
 * Sketch symbols in TopoDroid's symbol file format, read the way topodroid-sketch reads them
 * (SymbolPoint, SymbolLine, SymbolArea, AreaLinePattern). The files themselves are copied
 * unchanged into core/src/main/resources/cavesurvey/symbols.
 *
 * Pattern sizes in line files are in line widths: 1 is one ink thickness, so a pattern grows
 * with the line weight. Point paths are in point units ([POINT_UNIT_M] metres each).
 */

enum class SymbolKind(val word: String) {
    POINT("point"), LINE("line"), AREA("area");

    companion object { fun of(word: String) = entries.firstOrNull { it.word == word } }
}

/** What every symbol has. [thName] is its Therion name, the key it is saved under. */
sealed class SketchSymbol {
    abstract val kind: SymbolKind
    abstract val thName: String
    abstract val name: String
    abstract val group: String?
    abstract val category: String
    abstract val section: String?
    abstract val searchTerms: String
    /** ARGB. TopoDroid's own symbols are white, for a dark screen. */
    abstract val color: Int

    /** The name shown on buttons: "line_with_arrow" becomes "Line with arrow". */
    val label: String get() = name.replace('_', ' ').replace('-', ' ').trim().replaceFirstChar { it.uppercase() }
}

class PointSymbol(
    override val thName: String, override val name: String, override val group: String?,
    override val category: String, override val section: String?, override val searchTerms: String,
    override val color: Int,
    /** In point units, y down, centred on the point. */
    val path: Path2,
    val detail: Path2?,
    val detailStrokeScale: Double,
    /** `style fill`: filled and outlined. Otherwise outlined only. */
    val fill: Boolean,
    val orientable: Boolean,
    /** A label (text) or a value such as a height. */
    val hasText: Boolean,
    val hasValue: Boolean,
    /** Outline thickness as a share of the line weight's ink. */
    val strokeScale: Double,
) : SketchSymbol() {
    override val kind get() = SymbolKind.POINT
}

/** A thin band along the line from [y0] to [y1] line widths to its side (the line itself is "carrier 0 1"). */
data class Carrier(val y0: Double, val y1: Double)

/** The stamp size grows from 1 at the ends to a peak in the middle (slope-fan). */
data class Envelope(val default: Double, val min: Double, val max: Double) {
    fun clamp(peak: Double?) = (peak?.takeIf { it.isFinite() } ?: default).coerceIn(min, max)
}

/** topodroid-sketch's sketch_effect block. */
class SketchEffect(
    val stamp: Path2,
    val gapStamp: Path2,
    val terminalStamp: Path2,
    val carriers: List<Carrier>,
    /** Stamps are stroked with the line's ink instead of filled. */
    val strokeStamp: Boolean,
    val terminalEnd: Boolean,
    val terminalInset: Double,
    val envelope: Envelope?,
)

class LineSymbol(
    override val thName: String, override val name: String, override val group: String?,
    override val category: String, override val section: String?, override val searchTerms: String,
    override val color: Int,
    /** The symbol's own ink thickness in line widths; a placement's weight takes its place. */
    val width: Double,
    val dash: DoubleArray?,
    /** `style straight`: drawn as straight pieces. */
    val straight: Boolean,
    val closed: Boolean,
    /** The repeating pattern of TopoDroid's older `effect` block, and how far it repeats. */
    val legacyPattern: Path2,
    val legacyAdvance: Double,
    val sketchEffect: SketchEffect?,
) : SketchSymbol() {
    override val kind get() = SymbolKind.LINE
    val hasPattern: Boolean get() = sketchEffect != null || !legacyPattern.isEmpty
    /** The section line, which cross-sections hang from. */
    val isSection: Boolean get() = thName == "section"
}

enum class AreaPatternType { PARALLEL, DASHES, BEDROCK, CROSSHATCH }

/** topodroid-sketch's area line_pattern, sizes in ink units. */
data class AreaPattern(
    val type: AreaPatternType,
    val angle: Double,
    val color: Int,
    val width: Double,
    val spacing: Double,
    val dash: Double,
    val period: Double,
    val fade: Double,
)

class AreaSymbol(
    override val thName: String, override val name: String, override val group: String?,
    override val category: String, override val section: String?, override val searchTerms: String,
    override val color: Int,
    val pattern: AreaPattern?,
    /** In the profile, an area closed near its start's height is closed level (water). */
    val closeHorizontal: Boolean,
) : SketchSymbol() {
    override val kind get() = SymbolKind.AREA
}

/** Reads one symbol file. Returns null for a file it can't make sense of. */
object SymbolParser {
    class Problem(message: String) : Exception(message)

    fun parse(text: String): SketchSymbol? {
        val lines = text.lines().map { it.trim() }
        var i = 0
        var kind: SymbolKind? = null
        var name: String? = null
        var thName: String? = null
        var group: String? = null
        var category = "other"
        var section: String? = null
        var search = ""
        var color = 0xffffffff.toInt()
        var width = 1.0
        var dash: DoubleArray? = null
        var straight = false
        var closed = false
        var fill = false
        var orientable = false
        var hasText = false
        var hasValue = false
        var strokeScale = 0.5
        var path = Path2.EMPTY
        var detail: Path2? = null
        var detailScale = 1.0
        var legacy = Path2.EMPTY
        var legacyAdvance = 0.0
        var sketch: SketchEffect? = null
        var pattern: AreaPattern? = null
        var closeHorizontal = false

        fun block(end: String): List<String> {
            val out = ArrayList<String>()
            while (i < lines.size && lines[i] != end) { out += lines[i]; i++ }
            return out
        }

        while (i < lines.size) {
            val line = lines[i]
            i++
            if (line.isEmpty() || line.startsWith("#")) continue
            val t = line.split(Regex("\\s+"))
            when (t[0]) {
                "symbol" -> kind = SymbolKind.of(t.getOrNull(1) ?: "")
                "name" -> name = t.getOrNull(1)
                "th_name" -> thName = t.getOrNull(1)
                "group" -> group = t.getOrNull(1)
                "sketch_picker_category" -> category = t.getOrNull(1) ?: category
                "sketch_picker_section" -> section = t.getOrNull(1)
                "sketch_search_terms" -> search = t.drop(1).joinToString(" ")
                "color" -> {
                    val rgb = t.getOrNull(1)?.let(::decodeInt) ?: 0xffffff
                    val alpha = t.getOrNull(2)?.let(::decodeInt) ?: 0xff
                    color = ((alpha and 0xff) shl 24) or (rgb and 0xffffff)
                }
                "width" -> width = t.getOrNull(1)?.toDoubleOrNull()?.takeIf { it > 0 } ?: width
                "dash" -> {
                    val v = t.drop(1).mapNotNull { it.toDoubleOrNull() }
                    val n = v.size - v.size % 2
                    if (n > 0) dash = v.take(n).toDoubleArray()
                }
                "style" -> for (w in t.drop(1)) {
                    if (w == "straight") straight = true
                    if (w == "fill") fill = true
                }
                "closed" -> closed = t.getOrNull(1).let { it == null || it == "yes" || it == "1" }
                "orientation" -> orientable = yes(t.getOrNull(1))
                "has_text" -> hasText = yes(t.getOrNull(1))
                "has_value" -> hasValue = yes(t.getOrNull(1))
                "sketch_stroke_scale" -> strokeScale = t.getOrNull(1)?.toDoubleOrNull()?.takeIf { it > 0 } ?: strokeScale
                "path" -> path = Path2(pathCommands(block("endpath"), mirror = false))
                "detail_path" -> {
                    detailScale = t.getOrNull(1)?.toDoubleOrNull()?.takeIf { it > 0 } ?: 1.0
                    detail = Path2(pathCommands(block("enddetail_path"), mirror = false))
                }
                "effect" -> {
                    val body = block("endeffect")
                    legacy = Path2(pathCommands(body, mirror = false))
                    legacyAdvance = patternSpan(body)
                }
                "sketch_effect" -> sketch = sketchEffect(block("endsketch_effect"))
                "close-horizontal" -> closeHorizontal = true
                "line_pattern" -> pattern = areaPattern(t.drop(1))
            }
        }
        val th = thName ?: return null
        val nm = name ?: th
        return when (kind) {
            SymbolKind.POINT -> PointSymbol(th, nm, group, category, section, search, color, path, detail, detailScale,
                fill, orientable, hasText, hasValue, strokeScale)
            SymbolKind.LINE -> LineSymbol(th, nm, group, category, section, search, color, width, dash, straight, closed,
                legacy, legacyAdvance, sketch)
            SymbolKind.AREA -> AreaSymbol(th, nm, group, category, section, search, color, pattern, closeHorizontal)
            null -> null
        }
    }

    private fun yes(w: String?) = w == "yes" || w == "1"

    private fun decodeInt(s: String): Int? = try {
        if (s.startsWith("0x") || s.startsWith("0X")) s.substring(2).toLong(16).toInt() else s.toInt()
    } catch (_: NumberFormatException) { null }

    /** moveTo / lineTo / cubicTo / addCircle lines, as TopoDroid writes them. */
    fun pathCommands(lines: List<String>, mirror: Boolean): List<Seg> {
        val out = ArrayList<Seg>()
        val sy = if (mirror) -1.0 else 1.0
        for (raw in lines) {
            val t = raw.trim().split(Regex("\\s+"))
            val n = t.drop(1).mapNotNull { it.toDoubleOrNull() }
            when (t[0]) {
                "moveTo" -> if (n.size >= 2) out += Seg.MoveTo(P2(n[0], sy * n[1]))
                "lineTo" -> if (n.size >= 2) out += Seg.LineTo(P2(n[0], sy * n[1]))
                "cubicTo" -> if (n.size >= 6) out += Seg.CubicTo(P2(n[0], sy * n[1]), P2(n[2], sy * n[3]), P2(n[4], sy * n[5]))
                "addCircle" -> if (n.size >= 3) out += Path2.circle(n[0], sy * n[1], n[2])
            }
        }
        return out
    }

    /** The repeat length of an `effect` pattern: its x extent, empty moveTo's included. */
    private fun patternSpan(lines: List<String>): Double {
        var lo = Double.POSITIVE_INFINITY
        var hi = Double.NEGATIVE_INFINITY
        for (raw in lines) {
            val t = raw.trim().split(Regex("\\s+"))
            val n = t.drop(1).mapNotNull { it.toDoubleOrNull() }
            val xs = when (t[0]) {
                "moveTo", "lineTo" -> listOfNotNull(n.getOrNull(0))
                "cubicTo" -> listOfNotNull(n.getOrNull(0), n.getOrNull(2), n.getOrNull(4))
                "addCircle" -> if (n.size >= 3) listOf(n[0] - n[2], n[0] + n[2]) else emptyList()
                else -> emptyList()
            }
            for (x in xs) { if (x < lo) lo = x; if (x > hi) hi = x }
        }
        return if (hi > lo) hi - lo else 0.0
    }

    private fun sketchEffect(lines: List<String>): SketchEffect {
        val stamp = ArrayList<String>()
        val gap = ArrayList<String>()
        val terminal = ArrayList<String>()
        val carriers = ArrayList<Carrier>()
        var mode = 0
        var stroke = false
        var terminalEnd = false
        var inset = 0.0
        var envelope: Envelope? = null
        for (raw in lines) {
            val t = raw.trim().split(Regex("\\s+"))
            if (t[0].isEmpty() || t[0].startsWith("#")) continue
            when (t[0]) {
                "stamp" -> mode = 1
                "gap_stamp" -> mode = 2
                "terminal_stamp" -> mode = 3
                "endstamp", "endgap_stamp", "endterminal_stamp" -> mode = 0
                "stroke" -> stroke = true
                "carrier" -> {
                    val a = t.getOrNull(1)?.toDoubleOrNull(); val b = t.getOrNull(2)?.toDoubleOrNull()
                    if (a != null && b != null) carriers += Carrier(minOf(a, b), maxOf(a, b))
                }
                "terminal" -> if (t.getOrNull(1) == "end") {
                    terminalEnd = true
                    if (t.getOrNull(2) == "inset") inset = maxOf(0.0, t.getOrNull(3)?.toDoubleOrNull() ?: 0.0)
                }
                "envelope" -> if (t.getOrNull(1) == "cosine") {
                    val v = t.drop(2).mapNotNull { it.toDoubleOrNull() }
                    if (v.size >= 3) {
                        val mn = v[1].takeIf { it > 0 } ?: 1.0
                        val mx = maxOf(mn, v[2].takeIf { it > 0 } ?: mn)
                        envelope = Envelope(v[0].coerceIn(mn, mx), mn, mx)
                    }
                }
                else -> when (mode) {
                    1 -> stamp += raw
                    2 -> gap += raw
                    3 -> terminal += raw
                }
            }
        }
        var stampPath = Path2(pathCommands(stamp, false))
        var terminalPath = Path2(pathCommands(terminal, false))
        // As in LineSymbolEffect: "terminal end" with no terminal_stamp puts the stamp at the end.
        if (terminalEnd && terminalPath.isEmpty) { terminalPath = stampPath; stampPath = Path2.EMPTY }
        return SketchEffect(stampPath, Path2(pathCommands(gap, false)), terminalPath, carriers, stroke,
            terminalEnd, if (terminalEnd) inset else 0.0, envelope)
    }

    private fun areaPattern(t: List<String>): AreaPattern? {
        val type = when (t.getOrNull(0)) {
            "parallel" -> AreaPatternType.PARALLEL
            "dashes" -> AreaPatternType.DASHES
            "bedrock" -> AreaPatternType.BEDROCK
            "crosshatch" -> AreaPatternType.CROSSHATCH
            else -> return null
        }
        var angle = -35.0; var color = 0x663366ff; var width = 5.0; var spacing = 10.0
        var dash = 14.0; var period = 24.0; var fade = 0.0
        var k = 1
        while (k < t.size) {
            val v = t.getOrNull(k + 1)
            when (t[k]) {
                "angle" -> { angle = v?.toDoubleOrNull() ?: angle; k++ }
                "color" -> {
                    val rgb = v?.let(::decodeInt) ?: return null
                    val a = t.getOrNull(k + 2)?.let(::decodeInt) ?: return null
                    color = ((a and 0xff) shl 24) or (rgb and 0xffffff); k += 2
                }
                "width" -> { width = v?.toDoubleOrNull()?.takeIf { it > 0 } ?: width; k++ }
                "spacing" -> { spacing = v?.toDoubleOrNull()?.takeIf { it > 0 } ?: spacing; k++ }
                "dash" -> { dash = v?.toDoubleOrNull()?.takeIf { it > 0 } ?: dash; k++ }
                "period" -> { period = v?.toDoubleOrNull()?.takeIf { it > 0 } ?: period; k++ }
                "fade" -> { fade = v?.toDoubleOrNull()?.takeIf { it >= 0 } ?: fade; k++ }
                "replaces" -> k++
            }
            k++
        }
        return AreaPattern(type, angle, color, width, spacing, dash, period, fade)
    }
}

/**
 * Every symbol the app can draw: TopoDroid's files plus two built in, the plain label and the
 * station mark. Looked up by Therion name.
 */
class SymbolLibrary(symbols: List<SketchSymbol>) {
    val points: List<PointSymbol> = symbols.filterIsInstance<PointSymbol>()
    val lines: List<LineSymbol> = symbols.filterIsInstance<LineSymbol>()
    val areas: List<AreaSymbol> = symbols.filterIsInstance<AreaSymbol>()
    private val byKey = symbols.associateBy { it.kind to it.thName }

    fun point(th: String) = byKey[SymbolKind.POINT to th] as? PointSymbol
    fun line(th: String) = byKey[SymbolKind.LINE to th] as? LineSymbol
    fun area(th: String) = byKey[SymbolKind.AREA to th] as? AreaSymbol
    fun get(kind: SymbolKind, th: String): SketchSymbol? = byKey[kind to th]

    val all: List<SketchSymbol> get() = points + lines + areas

    /** Symbols in one picker category, in TopoDroid's order. */
    fun inCategory(category: String) = all.filter { it.category == category }
        .sortedWith(compareBy({ sectionOrder(it.section) }, { it.label.lowercase() }, { it.kind.ordinal }))

    fun search(query: String): List<SketchSymbol> {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return all.filter { s ->
            val text = normalize(listOf(s.name, s.thName, s.group ?: "", s.category, s.searchTerms).joinToString(" "))
            words.all { it in text }
        }.sortedBy { it.label.lowercase() }
    }

    companion object {
        /** topodroid-sketch's picker categories, in order, with their labels. */
        val CATEGORIES = listOf(
            "passages" to "Passages", "speleothems" to "Speleothems", "speleoclasts" to "Speleoclasts",
            "hydrology" to "Hydrology", "geology" to "Geology", "biology" to "Biology",
            "other" to "Other", "text-marks" to "Text & marks",
        )

        const val LABEL = "label"
        const val STATION = "station"

        private fun sectionOrder(s: String?) = when (s) { "formations" -> 0; "mineral-pool" -> 1; "gypsum" -> 2; else -> 3 }

        private fun normalize(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

        /** The two built-in points. */
        fun builtIns(): List<SketchSymbol> = listOf(
            PointSymbol(LABEL, "label", "label", "text-marks", null, "text label name note", 0xffffffff.toInt(),
                Path2.EMPTY, null, 1.0, fill = false, orientable = true, hasText = true, hasValue = false, strokeScale = 0.5),
            PointSymbol(STATION, "station", "station", "text-marks", null, "station mark", 0xffffffff.toInt(),
                Path2(Path2.circle(0.0, 0.0, 2.0) + listOf(Seg.MoveTo(P2(-4.0, 0.0)), Seg.LineTo(P2(4.0, 0.0)),
                    Seg.MoveTo(P2(0.0, -4.0)), Seg.LineTo(P2(0.0, 4.0)))),
                null, 1.0, fill = false, orientable = false, hasText = true, hasValue = false, strokeScale = 0.5),
        )

        /** Reads the symbol files bundled with the app. Files that fail to read are left out. */
        fun bundled(): SymbolLibrary {
            val open: (String) -> InputStream? = { SymbolLibrary::class.java.getResourceAsStream("/cavesurvey/symbols/$it") }
            val index = open("index.txt")?.bufferedReader()?.use { it.readLines() } ?: emptyList()
            val list = ArrayList<SketchSymbol>(builtIns())
            for (name in index.map { it.trim() }.filter { it.isNotEmpty() }) {
                val text = open(name)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: continue
                val s = try { SymbolParser.parse(text) } catch (_: Exception) { null } ?: continue
                if (list.none { it.kind == s.kind && it.thName == s.thName }) list += s
            }
            return SymbolLibrary(list)
        }

        val default: SymbolLibrary by lazy { bundled() }
    }
}
