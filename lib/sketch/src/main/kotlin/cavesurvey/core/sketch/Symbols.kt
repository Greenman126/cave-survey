package cavesurvey.core.sketch

import cavesurvey.core.geom.Path2

/*
 * Sketch symbols: what each one is called, where it sits in the picker and how it is drawn.
 * The symbols themselves are defined in SymbolCatalog.kt. A drawn item names its symbol by the
 * symbol's Therion name ([SketchSymbol.thName]), which is what the sketch files store, so a
 * symbol can be redrawn without touching any saved sketch.
 *
 * Sizes: point shapes are in point units, line decorations in line widths (one ink thickness,
 * so they grow with the weight) and area patterns in pattern units. [SketchRenderer] turns
 * each unit into page metres for the drawing scale.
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
    /** ARGB. Symbols are light, for drawing on the dark screen. */
    abstract val color: Int
    /**
     * No longer offered for drawing (not in the picker, search or a toolbar slot), but still
     * drawn as it always was, so sketches that used it open unchanged.
     */
    open val retired: Boolean get() = false

    /** The name shown on buttons: "line_with_arrow" becomes "Line with arrow". */
    val label: String get() = name.replace('_', ' ').replace('-', ' ').trim().replaceFirstChar { it.uppercase() }
}

class PointSymbol(
    override val thName: String, override val name: String, override val group: String?,
    override val category: String, override val section: String?, override val searchTerms: String,
    override val color: Int,
    /** Drawn as lines, in point units, y down, centred on the point. */
    val outline: Path2,
    /** Filled (and outlined), in the same units. */
    val solid: Path2,
    /** Turns with the angle set on the item (an arrow, a person lying down); others stay upright. */
    val orientable: Boolean,
    /** Carries a label (text) or a value such as a height. */
    val hasText: Boolean,
    val hasValue: Boolean,
    /** A circle or square drawn round the item's text, sized to fit it (ceiling height, ledge drop). */
    val frame: Frame? = null,
    /** The text is a number, asked for with a number keyboard. */
    val numeric: Boolean = false,
    override val retired: Boolean = false,
) : SketchSymbol() {
    override val kind get() = SymbolKind.POINT
    val isEmpty: Boolean get() = outline.isEmpty && solid.isEmpty && frame == null
}

/** The shape a framed point draws round its text. */
enum class Frame { CIRCLE, SQUARE }

/** How the line itself is drawn under its decorations. */
sealed interface Base {
    data object None : Base
    data object Solid : Base
    /** [on] line widths drawn, [off] left out. */
    data class Dashed(val on: Double, val off: Double) : Base
    /** A dot every [gap] line widths. */
    data class Dotted(val gap: Double) : Base
    /** Two lines [half] line widths each side of where it was drawn, dashed when [dash] is set. */
    data class Rails(val half: Double, val dash: Dashed? = null) : Base
}

/**
 * A shape repeated along a line, every [every] line widths, the first at [first]. The shape
 * is in line widths with x along the line and y across it, negative y on the left of the
 * direction the line was drawn (a reversed line puts it on the other side).
 */
data class Repeat(val shape: Path2, val every: Double, val first: Double, val filled: Boolean)

/**
 * A slope fan's hachures grow from their plain length at the ends of the line to [default]
 * times as long in the middle; each line may set its own peak between [min] and [max].
 */
data class Fan(val default: Double, val min: Double, val max: Double) {
    fun clamp(peak: Double?) = (peak?.takeIf { it.isFinite() } ?: default).coerceIn(min, max)
}

class LineSymbol(
    override val thName: String, override val name: String, override val group: String?,
    override val category: String, override val section: String?, override val searchTerms: String,
    override val color: Int,
    val base: Base,
    val repeats: List<Repeat>,
    /** An arrowhead at the line's end (its start when reversed). */
    val arrow: Boolean,
    val fan: Fan?,
    /** Drawn as straight pieces. */
    val straight: Boolean,
    val closed: Boolean,
    /** The line's ink is this many times the chosen weight (the detail line is half as thick). */
    val widthScale: Double = 1.0,
    /** Whether a new line joins the end of a line of the same symbol, until the join button says otherwise. */
    val joins: Boolean = true,
    /** A letter shown beside the symbol's picture on the buttons, to tell look-alike lines apart. */
    val mark: String? = null,
) : SketchSymbol() {
    override val kind get() = SymbolKind.LINE
    /** The section line, which cross-sections hang from. */
    val isSection: Boolean get() = thName == "section"
}

enum class AreaPatternType { PARALLEL, DASHES, BRICKS, CROSSHATCH }

/** Lines drawn inside an area, sizes in pattern units, [angle] in degrees clockwise from east. */
data class AreaPattern(
    val type: AreaPatternType,
    val angle: Double,
    val color: Int,
    val width: Double,
    val spacing: Double,
    /** Dash length for [AreaPatternType.DASHES], brick length for [AreaPatternType.BRICKS]. */
    val length: Double = spacing,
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

/**
 * Every symbol the app can draw, looked up by kind and Therion name.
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

    /** Symbols in one picker category: formations, then pool minerals, then gypsum, then the rest; by name within each. */
    fun inCategory(category: String) = all.filter { it.category == category && !it.retired }
        .sortedWith(compareBy({ sectionOrder(it.section) }, { it.label.lowercase() }, { it.kind.ordinal }))

    fun search(query: String): List<SketchSymbol> {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return all.filter { s ->
            if (s.retired) return@filter false
            val text = normalize(listOf(s.name, s.thName, s.group ?: "", s.category, s.searchTerms).joinToString(" "))
            words.all { it in text }
        }.sortedBy { it.label.lowercase() }
    }

    companion object {
        /** The picker's categories, in order, with their labels. */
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

        val default: SymbolLibrary by lazy { SymbolLibrary(SymbolCatalog.all()) }
    }
}
