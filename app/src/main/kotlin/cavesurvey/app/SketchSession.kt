package cavesurvey.app

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cavesurvey.core.sketch.LegFrames
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.LineJoin
import cavesurvey.core.sketch.P2
import cavesurvey.core.sketch.Relayout
import cavesurvey.core.sketch.Reshape
import cavesurvey.core.sketch.Scraps
import cavesurvey.core.sketch.SketchItem
import cavesurvey.core.sketch.SketchOp
import cavesurvey.core.sketch.DrawingScale
import cavesurvey.core.sketch.SketchRenderer
import cavesurvey.core.sketch.SketchStore
import cavesurvey.core.sketch.SketchSvg
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.sketch.ProjectedFacing
import cavesurvey.core.sketch.SymbolLibrary
import cavesurvey.core.sketch.anchorItem
import java.io.File
import java.util.concurrent.Executors

/**
 * One open sketch: its files, its undo list and what the sketch screen shows. Every file
 * write runs on one background thread, in order, and a change is on disk (synced) before the
 * screen shows it as saved. The screen draws [items], which is replaced whole after each change.
 *
 * The view can have several scraps, each its own sketch with its own files and undo list;
 * one is on the screen at a time ([scrap]) and the others show faintly behind it.
 *
 * Station positions arrive through [updateLegs]. When they move the sketch (Survex closed a
 * loop), small moves are applied quietly once the pen is lifted; bigger ones wait in [pending]
 * for the person to look at and choose Reshape drawing or Keep as drawn, for all scraps at once.
 */
class SketchSession(
    val folder: File,
    val title: String,
    val view: SketchView,
    val library: SymbolLibrary = SymbolLibrary.default,
    /** The survey's length unit, which picks the drawing scales offered. */
    val lengthUnit: String = "metres",
) {
    /** The survey's drawing scale, 1:ratio (240 is 20 ft to the inch); shared by plan and profile. */
    var drawingRatio by mutableIntStateOf(DrawingScale.load(folder, lengthUnit))
        private set
    /** Draws items with lines, symbols and lettering sized for paper at [drawingRatio]. */
    var renderer by mutableStateOf(SketchRenderer(library, drawingRatio))
        private set

    /** Sets the drawing scale: symbols and line weights follow it; nothing drawn moves. */
    fun setDrawingScale(ratio: Int) {
        if (ratio == drawingRatio) return
        drawingRatio = ratio
        renderer = SketchRenderer(library, ratio)
        onIo {
            try { DrawingScale.save(folder, ratio) } catch (e: Exception) {
                onMain { notice = "The drawing scale could not be saved (${e.message}); it is used until the sketch closes." }
            }
        }
    }

    /**
     * The bearing the projected profile faces (null until one is chosen, and for the other
     * views). Kept in sketches/projected-facing.txt; see [ProjectedFacing].
     */
    var facing by mutableStateOf(if (view == SketchView.PROJECTED) runCatching { ProjectedFacing.load(folder) }.getOrNull() else null)
        private set

    /** Turns the projected profile to face [bearing]; what is drawn follows through [updateLegs]. */
    fun setFacing(bearing: Double) {
        if (view != SketchView.PROJECTED || bearing == facing) return
        facing = bearing
        onIo {
            try { ProjectedFacing.save(folder, bearing) } catch (e: Exception) {
                onMain { notice = "The projected profile's bearing could not be saved (${e.message}); it is used until the sketch closes." }
            }
        }
    }

    /** Reads the drawing scale again, for when the other view (plan or profile) changed it. */
    fun reloadScale() {
        val r = DrawingScale.load(folder, lengthUnit)
        if (r != drawingRatio) { drawingRatio = r; renderer = SketchRenderer(library, r) }
    }

    /** The items of the scrap being drawn. */
    var items by mutableStateOf<List<SketchItem>>(emptyList())
        private set
    /** The scrap being drawn: 1, 2, 3... Scrap 1 is the sketch a survey had before scraps. */
    var scrap by mutableIntStateOf(1)
        private set
    /** Every scrap of this view, in order. */
    var scraps by mutableStateOf(listOf(1))
        private set
    /** How many items each scrap has. */
    var scrapSizes by mutableStateOf<Map<Int, Int>>(emptyMap())
        private set
    /** The items of the other scraps, by scrap, for drawing faintly behind this one. */
    var otherScraps by mutableStateOf<Map<Int, List<SketchItem>>>(emptyMap())
        private set
    var revision by mutableIntStateOf(0)
        private set
    var loaded by mutableStateOf(false)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    var unsaved by mutableIntStateOf(0)
        private set
    /** Problems found in the sketch files when they were opened, in plain words. */
    var warnings by mutableStateOf<List<String>>(emptyList())
        private set
    var notice by mutableStateOf<String?>(null)
    /** A change of station positions big enough to show first, for every scrap of the view. */
    var pending by mutableStateOf<Reshape?>(null)
        private set
    /**
     * The person chose Keep as drawn: the banner closes, nothing stays on screen, and the
     * sketch keeps its old positions through later runs that give the same positions. When
     * the data moves the legs again, the banner comes back. Reshape in the tool panel
     * ([review]) asks again at any time.
     */
    var held by mutableStateOf(false)
        private set
    /** The legs as they were when Keep as drawn was chosen. */
    private var heldFrames: LegFrames? = null

    /**
     * True when every leg in [before] is still there and within a centimetre of where it was.
     * New legs don't count: they don't move anything already drawn.
     */
    private fun sameLegs(before: LegFrames, now: LegFrames): Boolean = before.frames.all { f ->
        val g = now.byShot[f.shot] ?: return@all false
        f.a.distance(g.a) < 0.01 && f.b.distance(g.b) < 0.01
    }

    /** Set by the screen while a finger or the pen is drawing; position changes wait for it. */
    @Volatile var penDown = false

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "sketch-io").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    /** Every scrap's files and undo list, by scrap number. Used on the storage thread only. */
    private val stores = LinkedHashMap<Int, SketchStore>()
    /** The scrap being drawn, as the storage thread knows it; [scrap] follows it on screen. */
    private var active = 1
    @Volatile var legs: LegFrames = LegFrames.EMPTY
        private set
    @Volatile private var centreline: SketchSvg.Centreline? = null
    private var waitingForPen: Reshape? = null

    private fun onMain(block: () -> Unit) = main.post(block)

    /** Runs [task] on the storage thread; does nothing once the sketch has been closed. */
    private fun onIo(task: () -> Unit) {
        try { io.execute(task) } catch (_: java.util.concurrent.RejectedExecutionException) { }
    }

    /**
     * Runs [work] on the storage thread for scrap [target]: the scrap that was on the screen
     * when the person drew or pressed, so a change never lands in a scrap they weren't looking at.
     */
    private fun background(target: Int, work: (SketchStore) -> Unit) = onIo {
        val s = stores[target] ?: return@onIo
        try {
            work(s)
        } catch (e: Exception) {
            onMain { notice = "Sketch not saved: ${e.message}. Nothing already saved was changed." }
        }
        publish()
    }

    private fun publish() {
        val s = stores[active] ?: return
        val list = s.all
        val u = s.canUndo
        val r = s.canRedo
        val n = stores.values.sumOf { it.unsaved }
        val a = active
        val numbers = stores.keys.sorted()
        val others = stores.filterKeys { it != a }.mapValues { it.value.all }
        val sizes = stores.mapValues { if (it.key == a) list.size else others[it.key]?.size ?: 0 }
        onMain {
            items = list
            scrap = a
            scraps = numbers
            scrapSizes = sizes
            otherScraps = others
            canUndo = u
            canRedo = r
            unsaved = n
            revision++
        }
    }

    /** Opens every scrap of the view, and shows [startScrap] if it is there, or else the last one. */
    fun open(startScrap: Int? = null) = onIo {
        val numbers = SketchStore.scraps(folder, view).ifEmpty { listOf(1) }
        val w = ArrayList<String>()
        for (n in numbers) {
            val s = try {
                SketchStore.open(folder, view, scrap = n)
            } catch (e: Exception) {
                val which = if (numbers.size > 1) "${Scraps.name(n).lowercase()} of the " else ""
                onMain { notice = "The $which${view.label.lowercase()} sketch could not be opened: ${e.message}. Its files were not changed." }
                continue
            }
            stores[n] = s
            for (x in s.warnings) w += if (numbers.size > 1) "${Scraps.name(n)}: $x" else x
        }
        if (stores.isEmpty()) return@onIo
        active = startScrap?.takeIf { it in stores } ?: stores.keys.max()
        onMain { warnings = w; loaded = true }
        publish()
        legs.takeIf { it.frames.isNotEmpty() }?.let { checkLayout(it) }
    }

    /**
     * Starts a new scrap and shows it: a clean page with the centreline, and the other scraps
     * faintly behind. It has no files until the first stroke, so one left empty leaves nothing behind.
     */
    fun newScrap() = onIo {
        if (stores.isEmpty()) return@onIo
        val n = Scraps.next(stores.keys + SketchStore.scraps(folder, view))
        val s = try {
            SketchStore.open(folder, view, scrap = n)
        } catch (e: Exception) {
            onMain { notice = "A new scrap could not be started: ${e.message}" }
            return@onIo
        }
        stores[n] = s
        active = n
        publish()
    }

    /** Shows scrap [n]; drawing, Undo and Redo then work on it. */
    fun switchScrap(n: Int) = onIo {
        if (n == active || n !in stores) return@onIo
        active = n
        publish()
    }

    /** Adds a new item, tied to the legs nearest each of its points. */
    fun add(item: SketchItem) = background(scrap) { s ->
        val tied = anchorItem(item.withId(s.newId()), legs)
        s.commit(listOf(SketchOp.Add(tied)))?.let { e -> onMain { notice = "Not saved yet (${e.message}); kept on screen and retried." } }
        snapshotIfDue(s)
    }

    /** Replaces an item, for an edit. [retie] ties its points again, for points the person moved. */
    fun replace(item: SketchItem, retie: Boolean = false) = background(scrap) { s ->
        val next = if (retie) anchorItem(item, legs) else item
        s.commit(listOf(SketchOp.Replace(next)))?.let { e -> onMain { notice = "Not saved yet (${e.message}); kept on screen and retried." } }
        snapshotIfDue(s)
    }

    fun remove(ids: Collection<Long>) = background(scrap) { s ->
        if (ids.isEmpty()) return@background
        s.commit(ids.map { SketchOp.Remove(it) })?.let { e -> onMain { notice = "Not saved yet (${e.message}); kept on screen and retried." } }
        snapshotIfDue(s)
    }

    /**
     * Several changes as one undo step, used by the eraser (which can shorten, split and remove
     * items in one stroke). New items (id 0) get ids here and keep the ties of their points.
     */
    fun edit(ops: List<SketchOp>) = background(scrap) { s ->
        if (ops.isEmpty()) return@background
        val fixed = ops.map { if (it is SketchOp.Add && it.item.id <= 0) SketchOp.Add(it.item.withId(s.newId())) else it }
        s.commit(fixed)?.let { e -> onMain { notice = "Not saved yet (${e.message}); kept on screen and retried." } }
        snapshotIfDue(s)
    }

    /**
     * Adds a new line, or joins it to the line whose end it starts (or ends) within [tol] page
     * metres of, in the scrap on the screen only, as one undo step. Worked out here on the
     * saved sketch, so a change still on its way to the files is never overwritten.
     * [onJoined] gets the join, for the Unjoin button.
     */
    fun addLine(item: LineItem, penDown: P2, penUp: P2, tol: Double, onJoined: (LastJoin) -> Unit) {
        val target = scrap
        background(target) { s ->
            val join = if (tol > 0) LineJoin.plan(s.all, item.symbol, item.ink, item.nodes, penDown, penUp, tol) { legs.anchor(it) } else null
            val ops = join?.ops ?: listOf(SketchOp.Add(anchorItem(item.withId(s.newId()), legs)))
            s.commit(ops)?.let { e -> onMain { notice = "Not saved yet (${e.message}); kept on screen and retried." } }
            snapshotIfDue(s)
            if (join != null) onMain { onJoined(LastJoin(join, target)) }
        }
    }

    /** Unjoin: the joined lines go back as they were and the new line as it was drawn, as one undo step. */
    fun unjoin(last: LastJoin) = background(last.scrap) { s ->
        if (!last.join.current(s.all)) return@background
        val ops = last.join.undo.map { if (it is SketchOp.Add && it.item.id <= 0) SketchOp.Add(it.item.withId(s.newId())) else it }
        s.commit(ops)?.let { e -> onMain { notice = "Not saved yet (${e.message}); kept on screen and retried." } }
        snapshotIfDue(s)
    }

    /** Undo and Redo work on the scrap on the screen only; each scrap has its own list. */
    fun undo() = background(scrap) { s -> s.undo(); snapshotIfDue(s) }
    fun redo() = background(scrap) { s -> s.redo(); snapshotIfDue(s) }
    fun retry() = onIo {
        val left = stores.values.sumOf { it.retryPending() }
        onMain { notice = if (left == 0) "Sketch saved." else "$left changes still not saved." }
        publish()
    }

    private fun titleOf(s: SketchStore) = if (s.scrap == 1) title else "$title, ${Scraps.name(s.scrap).lowercase()}"

    private fun snapshotIfDue(s: SketchStore) {
        if (s.snapshotDue) s.snapshot(renderer, centreline, titleOf(s))
    }

    /** New station positions for this view. */
    fun updateLegs(frames: LegFrames, line: SketchSvg.Centreline) {
        legs = frames
        centreline = line
        onIo { if (stores.isNotEmpty()) checkLayout(frames) }
    }

    /** Works out what new positions would move in every scrap; storage thread only. */
    private fun checkLayout(frames: LegFrames) {
        val r = Reshape.compute(stores.mapValues { it.value.all }, frames)
        onMain {
            val kept = heldFrames
            when {
                r.isEmpty -> { pending = null; held = false; heldFrames = null }
                // Kept as drawn: stay quiet while the legs are where they were when they chose it.
                held && kept != null && sameLegs(kept, frames) -> pending = null
                // The data moved the legs again since then: ask afresh.
                held -> { held = false; heldFrames = null; pending = r }
                r.needsPreview -> pending = r
                penDown -> waitingForPen = r
                else -> apply(r)
            }
        }
    }

    /** The pen was lifted: apply a small position change that was waiting. */
    fun penUp() {
        penDown = false
        waitingForPen?.let { waitingForPen = null; if (!held) apply(it) }
    }

    /** Applies new positions to every scrap, one change in each, so Undo brings a scrap's old shape back. */
    fun applyPending() {
        val r = pending ?: return
        held = false
        heldFrames = null
        pending = null
        apply(r)
    }

    /** Keep as drawn: the banner closes and every scrap stays where it is. */
    fun hold() {
        held = true
        heldFrames = legs
        pending = null
        waitingForPen = null
    }

    /** After Keep as drawn: look at the current positions again and show the banner. */
    fun review() {
        held = false
        heldFrames = null
        onIo { if (stores.isNotEmpty()) checkLayout(legs) }
    }

    private fun apply(r: Reshape) = onIo {
        for (s in stores.values) {
            try {
                // Work it out again on the latest sketch, in case it changed meanwhile.
                val fresh = Relayout.compute(s.all, legs)
                if (!fresh.isEmpty) s.commit(fresh.changes.map { SketchOp.Replace(it.second) })
                snapshotIfDue(s)
            } catch (e: Exception) {
                onMain { notice = "Sketch not saved: ${e.message}. Nothing already saved was changed." }
            }
        }
        publish()
        if (r.retied > 0) onMain { notice = "${r.retied} drawn items lost their leg and were tied to the nearest one. They are marked for a look." }
    }

    /**
     * Writes the SVG files and stops. Called when the sketch screen closes. The scrap on the
     * screen is always written; another only if it changed (a reshape, say). A new scrap that
     * was never drawn in has no files and is left that way.
     */
    fun close(done: () -> Unit = {}) {
        onIo {
            for ((n, s) in stores) {
                if (!s.hasFiles) continue
                if (n != active && !s.changedSinceSnapshot) continue
                try { s.snapshot(renderer, centreline, titleOf(s)) } catch (e: Exception) {
                    onMain { notice = "The sketch picture could not be written (${e.message}); every stroke is still in its log." }
                }
            }
            onMain(done)
        }
        io.shutdown()
    }
}
