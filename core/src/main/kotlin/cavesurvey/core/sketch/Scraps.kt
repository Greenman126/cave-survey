package cavesurvey.core.sketch

import cavesurvey.core.Durable
import java.io.File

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

    /** The longest name a scrap can have. */
    const val NAME_MAX = 40

    /**
     * A name as typed, made safe to keep: one line, spaces tidied, at most [NAME_MAX]
     * characters. Null when nothing is left, which means the scrap goes back to "Scrap 2".
     */
    fun cleanName(typed: String?): String? {
        val one = typed?.map { if (it.isISOControl() || it.isWhitespace()) ' ' else it }?.joinToString("") ?: return null
        return one.trim().replace(Regex(" +"), " ").take(NAME_MAX).trim().ifEmpty { null }
    }

    /**
     * The items of scrap [from] to add to another scrap when joining, with new numbers from
     * [newId] (item numbers are per scrap). Each keeps its shape and its ties to the legs.
     */
    fun joinOps(from: Collection<SketchItem>, newId: () -> Long): List<SketchOp> = from.map { SketchOp.Add(it.withId(newId())) }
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

/**
 * The names and deletions of a survey's scraps, in `sketches/scraps.txt`. The file is small
 * and always replaced whole, atomically, so a crash leaves either the old list or the new one.
 *
 * Deleting a scrap only marks it here: its log and SVG stay where they are, so a deleted scrap
 * can be brought back (Undo, or Deleted scraps on the sketch screen), a crash in the middle
 * of a delete can lose nothing, and an SD card backup copies the mark with the files. A
 * deleted scrap's number is never given to a new scrap. Joining a scrap into another copies
 * its items into the other one and then marks it deleted, joined into that scrap.
 *
 * One line per scrap that has a name or is deleted, the name last because it may hold spaces:
 *
 *     plan 2 name=Upper passage
 *     plan 3 deleted into=1 name=Crawl
 */
class ScrapIndex private constructor(private val entries: Map<Key, Entry>) {
    data class Key(val view: SketchView, val scrap: Int)
    data class Entry(val name: String? = null, val deleted: Boolean = false, val joinedInto: Int? = null) {
        val isEmpty get() = name == null && !deleted
    }

    /** The name the person gave scrap [n], or null if it has none. */
    fun customName(view: SketchView, n: Int): String? = entries[Key(view, n)]?.name

    /** "Upper passage", or "Scrap 2" if it has no name. */
    fun name(view: SketchView, n: Int): String = customName(view, n) ?: Scraps.name(n)

    fun isDeleted(view: SketchView, n: Int): Boolean = entries[Key(view, n)]?.deleted == true

    /** The scrap that deleted scrap [n] was joined into, or null if it was simply deleted. */
    fun joinedInto(view: SketchView, n: Int): Int? = entries[Key(view, n)]?.joinedInto

    /** The deleted scraps of [view], in order. */
    fun deleted(view: SketchView): List<Int> = entries.filter { it.key.view == view && it.value.deleted }.keys.map { it.scrap }.sorted()

    /** Every scrap of [view] this list mentions, deleted or named, so a new scrap never takes one's number. */
    fun numbers(view: SketchView): Set<Int> = entries.keys.filter { it.view == view }.map { it.scrap }.toSet()

    /** The same list with scrap [n] named [name] (cleaned by [Scraps.cleanName]); a blank name removes it. */
    fun withName(view: SketchView, n: Int, name: String?): ScrapIndex = with(view, n) { it.copy(name = Scraps.cleanName(name)) }

    /** The same list with scrap [n] deleted (joined into [into], if given) or brought back. */
    fun withDeleted(view: SketchView, n: Int, deleted: Boolean, into: Int? = null): ScrapIndex =
        with(view, n) { it.copy(deleted = deleted, joinedInto = if (deleted) into else null) }

    private fun with(view: SketchView, n: Int, change: (Entry) -> Entry): ScrapIndex {
        val key = Key(view, n)
        val next = change(entries[key] ?: Entry())
        return ScrapIndex(LinkedHashMap(entries).apply { if (next.isEmpty) remove(key) else put(key, next) })
    }

    fun text(): String = buildString {
        append(HEADER).append('\n')
        for ((k, e) in entries.entries.sortedWith(compareBy({ it.key.view.ordinal }, { it.key.scrap }))) {
            append(k.view.word).append(' ').append(k.scrap)
            if (e.deleted) append(" deleted")
            e.joinedInto?.let { append(" into=").append(it) }
            e.name?.let { append(" name=").append(it) }
            append('\n')
        }
    }

    /** Writes the list (temporary file, sync, rename). */
    fun save(surveyFolder: File) {
        Durable.replace(File(File(surveyFolder, SketchStore.DIR), FILE), text().toByteArray(Charsets.UTF_8))
    }

    override fun equals(other: Any?) = other is ScrapIndex && other.entries == entries
    override fun hashCode() = entries.hashCode()

    companion object {
        const val FILE = "scraps.txt"
        const val HEADER = "# cave-survey scraps v1"
        val EMPTY = ScrapIndex(emptyMap())
        private val LINE = Regex("""^(plan|profile) (\d{1,6})((?: deleted)?)((?: into=\d{1,6})?)(?: name=(.*))?$""")

        /** Reads the list; lines it can't read are skipped. A missing file is an empty list. */
        fun load(surveyFolder: File): ScrapIndex {
            val f = File(File(surveyFolder, SketchStore.DIR), FILE)
            val text = runCatching { f.readText(Charsets.UTF_8) }.getOrNull() ?: return EMPTY
            return parse(text)
        }

        fun parse(text: String): ScrapIndex {
            val out = LinkedHashMap<Key, Entry>()
            for (raw in text.lines()) {
                val m = LINE.matchEntire(raw.trimEnd('\r')) ?: continue
                val view = SketchView.entries.firstOrNull { it.word == m.groupValues[1] } ?: continue
                val n = m.groupValues[2].toIntOrNull()?.takeIf { it >= 1 } ?: continue
                val e = Entry(
                    name = Scraps.cleanName(m.groups[5]?.value),
                    deleted = m.groupValues[3].isNotEmpty(),
                    joinedInto = m.groupValues[4].removePrefix(" into=").toIntOrNull(),
                )
                if (!e.isEmpty) out[Key(view, n)] = e
            }
            return ScrapIndex(out)
        }
    }
}
