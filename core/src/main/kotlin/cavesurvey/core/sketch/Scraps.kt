package cavesurvey.core.sketch

/**
 * Scraps: each view of a survey (plan or profile) can be drawn as several separate sketches,
 * one passage or one trip each. Every scrap is a [SketchStore] of its own, with its own files,
 * log, undo list and item numbers, so the crash-safe saving of one sketch holds for each.
 * They share the centreline, the drawing scale and the decision to reshape after Survex.
 */
object Scraps {
    /** What the other scraps show behind the one being drawn. */
    enum class Behind(val label: String) {
        WALLS("Walls"), ALL("All"), NONE("None");

        fun next(): Behind = entries[(ordinal + 1) % entries.size]
    }

    /** A wall line, whatever its kind after the colon (wall, wall:presumed and so on). */
    fun isWall(item: SketchItem): Boolean = item is LineItem && item.symbol.substringBefore(':') == "wall"

    /** The items of another scrap to show faintly behind the one being drawn. */
    fun behind(items: List<SketchItem>, show: Behind): List<SketchItem> = when (show) {
        Behind.WALLS -> items.filter(::isWall)
        Behind.ALL -> items
        Behind.NONE -> emptyList()
    }

    /** The number a new scrap gets: one more than the highest so far. */
    fun next(existing: Collection<Int>): Int = (existing.maxOrNull() ?: 0) + 1

    /** "Scrap 2". */
    fun name(scrap: Int): String = "Scrap $scrap"
}

/**
 * New station positions for every scrap of a view at once, so one Reshape or Keep as drawn
 * answers for the whole view. [parts] is each scrap's own change, by scrap number; items are
 * numbered per scrap, so changes are kept apart.
 */
class Reshape(val parts: Map<Int, Relayout.Result>) {
    val isEmpty: Boolean get() = parts.values.all { it.isEmpty }
    val needsPreview: Boolean get() = parts.values.any { it.needsPreview }
    val maxShift: Double get() = parts.values.maxOfOrNull { it.maxShift } ?: 0.0
    val retied: Int get() = parts.values.sumOf { it.retied }
    /** How many items would move, over all scraps. */
    val moving: Int get() = parts.values.sumOf { it.changes.size }
    /** How many scraps have something that would move. */
    val scrapsMoving: Int get() = parts.values.count { !it.isEmpty }

    fun of(scrap: Int): Relayout.Result? = parts[scrap]

    companion object {
        val NONE = Reshape(emptyMap())

        fun compute(scraps: Map<Int, Collection<SketchItem>>, legs: LegFrames): Reshape =
            Reshape(scraps.mapValues { (_, items) -> Relayout.compute(items, legs) })
    }
}
