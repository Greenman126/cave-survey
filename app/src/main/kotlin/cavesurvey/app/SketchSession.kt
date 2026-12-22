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
import cavesurvey.core.sketch.SketchItem
import cavesurvey.core.sketch.SketchOp
import cavesurvey.core.sketch.DrawingScale
import cavesurvey.core.sketch.SketchRenderer
import cavesurvey.core.sketch.SketchStore
import cavesurvey.core.sketch.SketchSvg
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.sketch.SymbolLibrary
import cavesurvey.core.sketch.anchorItem
import java.io.File
import java.util.concurrent.Executors

/**
 * One open sketch: its files, its undo list and what the sketch screen shows. Every file
 * write runs on one background thread, in order, and a change is on disk (synced) before the
 * screen shows it as saved. The screen draws [items], which is replaced whole after each change.
 *
 * Station positions arrive through [updateLegs]. When they move the sketch (Survex closed a
 * loop), small moves are applied quietly once the pen is lifted; bigger ones wait in [pending]
 * for the person to look at and choose Reshape drawing or Keep as drawn.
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

    /** Reads the drawing scale again, for when the other view (plan or profile) changed it. */
    fun reloadScale() {
        val r = DrawingScale.load(folder, lengthUnit)
        if (r != drawingRatio) { drawingRatio = r; renderer = SketchRenderer(library, r) }
    }

    var items by mutableStateOf<List<SketchItem>>(emptyList())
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
    /** A change of station positions big enough to show first. */
    var pending by mutableStateOf<Relayout.Result?>(null)
        private set
    /**
     * The person chose Keep as drawn: the banner closes and the sketch stays on its old
     * positions, through later Survex runs too, until they choose Reshape ([review]).
     */
    var held by mutableStateOf(false)
        private set

    /** Set by the screen while a finger or the pen is drawing; position changes wait for it. */
    @Volatile var penDown = false

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "sketch-io").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private var store: SketchStore? = null
    @Volatile var legs: LegFrames = LegFrames.EMPTY
        private set
    @Volatile private var centreline: SketchSvg.Centreline? = null
    private var waitingForPen: Relayout.Result? = null

    private fun onMain(block: () -> Unit) = main.post(block)

    /** Runs [task] on the storage thread; does nothing once the sketch has been closed. */
    private fun onIo(task: () -> Unit) {
        try { io.execute(task) } catch (_: java.util.concurrent.RejectedExecutionException) { }
    }

    private fun background(work: (SketchStore) -> Unit) = onIo {
        val s = store ?: return@onIo
        try {
            work(s)
        } catch (e: Exception) {
            onMain { notice = "Sketch not saved: ${e.message}. Nothing already saved was changed." }
        }
        publish(s)
    }

    private fun publish(s: SketchStore) {
        val list = s.all
        val u = s.canUndo
        val r = s.canRedo
        val n = s.unsaved
        onMain {
            items = list
            canUndo = u
            canRedo = r
            unsaved = n
            revision++
        }
    }

    fun open() = onIo {
        val s = try {
            SketchStore.open(folder, view)
        } catch (e: Exception) {
            onMain { notice = "The ${view.label.lowercase()} sketch could not be opened: ${e.message}. Its files were not changed." }
            return@onIo
        }
        store = s
        val w = s.warnings.toList()
        onMain { warnings = w; loaded = true }
        publish(s)
        legs.takeIf { it.frames.isNotEmpty() }?.let { checkLayout(s, it) }
    }

    /** Adds a new item, tied to the legs nearest each of its points. */
    fun add(item: SketchItem) = background { s ->
        val tied = anchorItem(item.withId(s.newId()), legs)
        s.commit(listOf(SketchOp.Add(tied)))?.let { e -> onMain { notice = "Not saved yet (${e.message}); kept on screen and retried." } }
        snapshotIfDue(s)
    }

    /** Replaces an item, for an edit. [retie] ties its points again, for points the person moved. */
    fun replace(item: SketchItem, retie: Boolean = false) = background { s ->
        val next = if (retie) anchorItem(item, legs) else item
        s.commit(listOf(SketchOp.Replace(next)))?.let { e -> onMain { notice = "Not saved yet (${e.message}); kept on screen and retried." } }
        snapshotIfDue(s)
    }

    fun remove(ids: Collection<Long>) = background { s ->
        if (ids.isEmpty()) return@background
        s.commit(ids.map { SketchOp.Remove(it) })?.let { e -> onMain { notice = "Not saved yet (${e.message}); kept on screen and retried." } }
        snapshotIfDue(s)
    }

    /**
     * Several changes as one undo step, used by the eraser (which can shorten, split and remove
     * items in one stroke). New items (id 0) get ids here and keep the ties of their points.
     */
    fun edit(ops: List<SketchOp>) = background { s ->
        if (ops.isEmpty()) return@background
        val fixed = ops.map { if (it is SketchOp.Add && it.item.id <= 0) SketchOp.Add(it.item.withId(s.newId())) else it }
        s.commit(fixed)?.let { e -> onMain { notice = "Not saved yet (${e.message}); kept on screen and retried." } }
        snapshotIfDue(s)
    }

    /**
     * Adds a new line, or joins it to the line whose end it starts (or ends) within [tol] page
     * metres of, as one undo step. Worked out here on the saved sketch, so a change still on
     * its way to the files is never overwritten. [onJoined] gets the join, for the Unjoin button.
     */
    fun addLine(item: LineItem, penDown: P2, penUp: P2, tol: Double, onJoined: (LineJoin.Join) -> Unit) = background { s ->
        val join = if (tol > 0) LineJoin.plan(s.all, item.symbol, item.ink, item.nodes, penDown, penUp, tol) { legs.anchor(it) } else null
        val ops = join?.ops ?: listOf(SketchOp.Add(anchorItem(item.withId(s.newId()), legs)))
        s.commit(ops)?.let { e -> onMain { notice = "Not saved yet (${e.message}); kept on screen and retried." } }
        snapshotIfDue(s)
        if (join != null) onMain { onJoined(join) }
    }

    /** Unjoin: the joined lines go back as they were and the new line as it was drawn, as one undo step. */
    fun unjoin(join: LineJoin.Join) = background { s ->
        if (!join.current(s.all)) return@background
        val ops = join.undo.map { if (it is SketchOp.Add && it.item.id <= 0) SketchOp.Add(it.item.withId(s.newId())) else it }
        s.commit(ops)?.let { e -> onMain { notice = "Not saved yet (${e.message}); kept on screen and retried." } }
        snapshotIfDue(s)
    }

    fun undo() = background { s -> s.undo(); snapshotIfDue(s) }
    fun redo() = background { s -> s.redo(); snapshotIfDue(s) }
    fun retry() = background { s -> val left = s.retryPending(); onMain { notice = if (left == 0) "Sketch saved." else "$left changes still not saved." } }

    private fun snapshotIfDue(s: SketchStore) {
        if (s.snapshotDue) s.snapshot(renderer, centreline, title)
    }

    /** New station positions for this view. */
    fun updateLegs(frames: LegFrames, line: SketchSvg.Centreline) {
        legs = frames
        centreline = line
        onIo { store?.let { checkLayout(it, frames) } }
    }

    private fun checkLayout(s: SketchStore, frames: LegFrames) {
        val r = Relayout.compute(s.all, frames)
        onMain {
            when {
                r.isEmpty -> { pending = null; held = false }
                held -> pending = null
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

    /** Applies new positions as one change, so Undo brings the old shape back. */
    fun applyPending() {
        val r = pending ?: return
        held = false
        pending = null
        apply(r)
    }

    /** Keep as drawn: the banner closes and the sketch stays where it is. */
    fun hold() {
        held = true
        pending = null
        waitingForPen = null
    }

    /** After Keep as drawn: look at the current positions again and show the banner. */
    fun review() {
        held = false
        onIo { store?.let { checkLayout(it, legs) } }
    }

    private fun apply(r: Relayout.Result) = background { s ->
        // Work it out again on the latest sketch, in case it changed meanwhile.
        val fresh = Relayout.compute(s.all, legs)
        if (!fresh.isEmpty) s.commit(fresh.changes.map { SketchOp.Replace(it.second) })
        snapshotIfDue(s)
        if (r.retied > 0) onMain { notice = "${r.retied} drawn items lost their leg and were tied to the nearest one. They are marked for a look." }
    }

    /** Writes the SVG and stops. Called when the sketch screen closes. */
    fun close(done: () -> Unit = {}) {
        onIo {
            store?.let {
                try { it.snapshot(renderer, centreline, title) } catch (e: Exception) {
                    onMain { notice = "The sketch picture could not be written (${e.message}); every stroke is still in its log." }
                }
            }
            onMain(done)
        }
        io.shutdown()
    }
}
