package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import cavesurvey.core.ShotKind
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.plot.Layout
import cavesurvey.core.plot.SimpleTraverse
import cavesurvey.core.sketch.AreaItem
import cavesurvey.core.sketch.Ink
import cavesurvey.core.sketch.LegFrames
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.Node
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.PointItem
import cavesurvey.core.sketch.SketchItem
import cavesurvey.core.sketch.SketchOp
import cavesurvey.core.sketch.SketchRenderer
import cavesurvey.core.sketch.SketchStore
import cavesurvey.core.sketch.SketchSvg
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.sketch.anchorItem
import cavesurvey.core.survex.Cavern
import cavesurvey.core.survex.CavernLayout
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

/**
 * Pictures of the sketch screen at the Tab Active2's sideways size and on a phone, with a
 * sketch drawn around a small cave with a loop, and the loop-closure preview.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class SketchPictureTest {

    private fun survey(feet: Boolean = false): SurveyFolder {
        val dir = File(Files.createTempDirectory("sk").toFile(), "Upper-Series")
        val s = SurveyFolder.create(dir, SurveyInfo("Upper Series", LocalDate.parse("2026-12-21"), team = "Ana, Ben",
            lengthUnit = if (feet) "feet" else "metres"))
        val k = if (feet) 1 / 0.3048 else 1.0
        val legs = listOf(
            Triple("0", "1", doubleArrayOf(6.2, 95.0, -4.0)), Triple("1", "2", doubleArrayOf(5.4, 120.0, -8.0)),
            Triple("2", "3", doubleArrayOf(7.9, 88.0, 2.0)), Triple("3", "4", doubleArrayOf(4.1, 20.0, -35.0)),
            Triple("4", "5", doubleArrayOf(6.6, 330.0, -5.0)), Triple("5", "1", doubleArrayOf(8.3, 228.0, 14.0)),
            Triple("3", "6", doubleArrayOf(5.0, 140.0, -60.0)), Triple("6", "7", doubleArrayOf(9.0, 150.0, -3.0)),
        )
        for ((from, to, m) in legs) s.record(ShotKind.MANUAL, m[0] * k, m[1], m[2], from = from, to = to)
        return s
    }

    /** Walls either side of every leg, a pit, some symbols, a pool and a label. */
    private fun drawAround(layout: Layout): List<SketchItem> {
        val out = ArrayList<SketchItem>()
        var id = 1L
        fun page(x: Double, y: Double) = P2(x, -y)
        for (leg in layout.legs) {
            val a = page(leg.start.x, leg.start.y); val b = page(leg.end.x, leg.end.y)
            val d = (b - a).normalized(); val n = P2(-d.y, d.x)
            for (side in listOf(-1.4, 1.6)) {
                val pts = (0..10).map { i -> a + (b - a) * (i / 10.0) + n * (side + 0.25 * kotlin.math.sin(i * 1.3)) }
                out += LineItem(id++, if (leg.from == "3" && leg.to == "6" && side < 0) "pit" else "wall", Ink(2.0), pts.map { Node(it) })
            }
        }
        val s2 = layout.stations["2"]!!.at; val s7 = layout.stations["7"]!!.at; val s4 = layout.stations["4"]!!.at
        out += PointItem(id++, "stalactite", Ink(2.0), Node(page(s2.x + 0.6, s2.y + 0.5)))
        out += PointItem(id++, "blocks", Ink(2.0), Node(page(s4.x - 0.5, s4.y)))
        out += PointItem(id++, "label", Ink(2.0), Node(page(s2.x, s2.y - 2.6)), text = "Pit Chamber")
        out += AreaItem(id++, "water", Ink(1.0), (0..7).map { i ->
            val t = i / 8.0 * 2 * Math.PI; Node(page(s7.x + 1.2 * kotlin.math.cos(t), s7.y + 0.8 * kotlin.math.sin(t)))
        })
        out += LineItem(id++, "u:line-with-arrow", Ink(2.0), listOf(Node(page(s7.x - 3, s7.y + 2)), Node(page(s7.x - 1, s7.y + 1))))
        return out
    }

    private fun idleUntil(timeoutMs: Long = 20_000, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!done() && System.currentTimeMillis() < deadline) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    private fun model(): AppModel {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        val exe = File(System.getProperty("cavern.exe") ?: "")
        val lib = File(System.getProperty("survex.lib") ?: "")
        return AppModel(app) { Cavern(exe, lib, Files.createTempDirectory("cavern").toFile()) }
    }

    /** Draws the sample sketch tied to [layout]'s legs straight into the survey's files. */
    private fun writeSketch(s: SurveyFolder, layout: Layout) {
        val legs = LegFrames.plan(layout)
        val store = SketchStore.open(s.folder, SketchView.PLAN)
        store.commit(drawAround(layout).map { SketchOp.Add(anchorItem(it, legs)) })
        store.snapshot(SketchRenderer())
    }

    /**
     * Draws the sample sketch in two scraps: the loop's walls in scrap 1, and the passage
     * beyond station 3 with the symbols, pool and label in scrap 2.
     */
    private fun writeScraps(s: SurveyFolder, layout: Layout) {
        val legs = LegFrames.plan(layout)
        val all = drawAround(layout)
        val beyond = layout.legs.filter { it.from == "3" && it.to == "6" || it.from == "6" }
            .map { P2(it.start.x, -it.start.y) to P2(it.end.x, -it.end.y) }
        fun nearBeyond(item: SketchItem) = item !is LineItem || item.nodes.all { n ->
            beyond.any { (a, b) -> n.p.distance((a + b) * 0.5) < (b - a).length * 0.5 + 2.0 } }
        for ((scrap, items) in listOf(1 to all.filterNot(::nearBeyond), 2 to all.filter(::nearBeyond))) {
            val store = SketchStore.open(s.folder, SketchView.PLAN, scrap = scrap)
            store.commit(items.map { SketchOp.Add(anchorItem(it, legs)) })
            store.snapshot(SketchRenderer())
        }
    }

    private fun show(name: String, s: SurveyFolder, model: AppModel, waitForPreview: Boolean, ui: SketchUi? = null,
                     then: (SketchSession) -> Unit = {}) {
        model.showSurvey(s)
        idleUntil { !model.survexBusy && model.survex != null }
        model.openSketch()
        val session = model.sketch(SketchView.PLAN)!!
        idleUntil { session.loaded }
        val layout = CavernLayout(model.survex).layout(s.info, s.shots)
        session.updateLegs(LegFrames.plan(layout), SketchSvg.Centreline(
            layout.legs.map { P2(it.start.x, -it.start.y) to P2(it.end.x, -it.end.y) }, emptyList(),
            layout.stations.values.map { it.name to P2(it.at.x, -it.at.y) }))
        idleUntil(5_000) { if (waitForPreview) session.pending != null else false }
        then(session)
        captureRoboImage("build/screenshots/$name.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { if (ui != null) SketchScreen(model, ui) else SketchScreen(model) } }
        }
    }

    private fun drawn(name: String, feet: Boolean = false) {
        val model = model()
        val s = survey(feet)
        // Draw against Survex's own positions, so nothing moves when the screen opens.
        model.showSurvey(s)
        idleUntil { !model.survexBusy && model.survex != null }
        writeSketch(s, CavernLayout(model.survex).layout(s.info, s.shots))
        show(name, s, model, waitForPreview = false)
    }

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun sketchSideways() = drawn("sketch-sideways-960dp")

    /**
     * The projected profile sketch, facing broadside to the cave, and its bearing button's
     * swivelling picker.
     */
    private fun projected(name: String, picker: Boolean) {
        val model = model()
        val s = survey()
        model.showSurvey(s)
        idleUntil { !model.survexBusy && model.survex != null }
        model.sketchView = SketchView.PROJECTED
        model.openSketch()
        val session = model.sketch(SketchView.PROJECTED)!!
        idleUntil { session.loaded }
        val ui = SketchUi(cavesurvey.core.sketch.Toolbar.DEFAULT).also { it.facingOpen = picker }
        captureRoboImage("build/screenshots/$name.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { SketchScreen(model, ui) } }
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun projectedSketchOnAPhone() = projected("sketch-projected-phone-411dp", picker = false)

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun projectedFacingPickerOnAPhone() = projected("sketch-projected-facing-phone-411dp", picker = true)

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun projectedSketchSideways() = projected("sketch-projected-sideways-960dp", picker = false)

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun sketchOnAPhone() = drawn("sketch-phone-411dp")

    /** The same cave surveyed in feet: the grid and scale bar are in feet. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun sketchInFeetOnAPhone() = drawn("sketch-feet-phone-411dp", feet = true)

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun sketchInFeetSideways() = drawn("sketch-feet-sideways-960dp", feet = true)

    /** Drawn on the quick traverse; Survex then closes the loop and the preview shows. */
    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun loopClosurePreview() {
        val s = survey()
        writeSketch(s, SimpleTraverse.layout(s.info, s.shots))
        show("sketch-loop-closure-sideways-960dp", s, model(), waitForPreview = true)
    }

    /** The same in a feet survey on a phone: distances in feet, zoom buttons out of the way. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun loopClosurePreviewOnAPhone() {
        val s = survey(feet = true)
        writeSketch(s, SimpleTraverse.layout(s.info, s.shots))
        show("sketch-loop-closure-feet-phone-411dp", s, model(), waitForPreview = true)
    }

    /** Keep as drawn closes the banner and leaves the drawing alone; Reshape… brings it back. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun keepAsDrawnClosesTheBanner() {
        val s = survey(feet = true)
        writeSketch(s, SimpleTraverse.layout(s.info, s.shots))
        var kept: SketchSession? = null
        show("sketch-kept-as-drawn-phone-411dp", s, model(), waitForPreview = true) { session ->
            assertNotNull("the banner shows first", session.pending)
            val before = session.items
            session.hold()
            idleUntil(1_000) { false }
            assertNull("Keep as drawn closes the banner", session.pending)
            assertTrue(session.held)
            assertEquals("and leaves the drawing as it was", before, session.items)
            kept = session
        }
        val session = kept!!
        // Survex runs again and gives the same positions: nothing comes back on screen.
        val line = cavesurvey.core.sketch.SketchSvg.Centreline(emptyList(), emptyList(), emptyList())
        val same = session.legs
        session.updateLegs(cavesurvey.core.sketch.LegFrames(same.frames.map { it.copy() }), line)
        idleUntil(1_000) { false }
        assertNull("same positions after Keep as drawn: no prompt", session.pending)
        assertTrue(session.held)
        // The data changes again and moves a leg: the banner asks afresh.
        val moved = same.frames.mapIndexed { i, f ->
            if (i == 0) f.copy(b = cavesurvey.core.geom.P2(f.b.x + 2.0, f.b.y + 2.0)) else f
        }
        session.updateLegs(cavesurvey.core.sketch.LegFrames(moved), line)
        idleUntil(5_000) { session.pending != null }
        assertNotNull("a new change that moves the sketch asks again", session.pending)
        assertTrue(!session.held)
        session.hold()
        session.updateLegs(same, line)
        idleUntil(5_000) { session.pending != null }
        session.hold()
        session.review()
        idleUntil(5_000) { session.pending != null }
        assertNotNull("Reshape… shows the banner again", session.pending)
    }

    /**
     * A survey drawn in two scraps opens on the last one, scrap 2, with scrap 1's walls faint
     * behind it and the scrap strip open.
     */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun scrapsOnAPhone() {
        val model = model()
        val s = survey(feet = true)
        model.showSurvey(s)
        idleUntil { !model.survexBusy && model.survex != null }
        writeScraps(s, CavernLayout(model.survex).layout(s.info, s.shots))
        val ui = SketchUi(cavesurvey.core.sketch.Toolbar.DEFAULT).apply { scrapsOpen = true }
        show("sketch-scraps-phone-411dp", s, model, waitForPreview = false, ui = ui) { session ->
            assertEquals(listOf(1, 2), session.scraps)
            assertEquals("opens on the last scrap", 2, session.scrap)
            assertTrue("scrap 1 shows behind", session.otherScraps[1].orEmpty().any { it.symbol == "wall" })
        }
    }

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun scrapsSideways() {
        val model = model()
        val s = survey(feet = true)
        model.showSurvey(s)
        idleUntil { !model.survexBusy && model.survex != null }
        writeScraps(s, CavernLayout(model.survex).layout(s.info, s.shots))
        show("sketch-scraps-sideways-960dp", s, model, waitForPreview = false, ui = SketchUi(cavesurvey.core.sketch.Toolbar.DEFAULT).apply { scrapsOpen = true })
    }

    /** New scrap gives a clean page; a stroke lands in it; one never drawn in leaves no files. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun newScrapStartsClean() {
        val model = model()
        val s = survey(feet = true)
        model.showSurvey(s)
        idleUntil { !model.survexBusy && model.survex != null }
        writeSketch(s, CavernLayout(model.survex).layout(s.info, s.shots))
        val ui = SketchUi(cavesurvey.core.sketch.Toolbar.DEFAULT).apply { scrapsOpen = true }
        show("sketch-new-scrap-phone-411dp", s, model, waitForPreview = false, ui = ui) { session ->
            val drawn = session.items.size
            assertEquals(listOf(1), session.scraps)
            session.newScrap()
            idleUntil(5_000) { session.scrap == 2 }
            assertEquals(2, session.scrap)
            assertTrue("a new scrap is a clean page", session.items.isEmpty())
            assertEquals("scrap 1 is behind it", drawn, session.otherScraps[1]?.size)
        }
        val session = model.sketch(SketchView.PLAN)!!
        session.add(LineItem(0, "wall", Ink(2.0), listOf(Node(P2(0.0, 0.0)), Node(P2(2.0, 1.0)))))
        idleUntil(5_000) { session.items.size == 1 }
        assertEquals(1, session.items.size)
        assertEquals("scrap 1 is untouched", drawAround(CavernLayout(model.survex).layout(s.info, s.shots)).size, session.otherScraps[1]?.size)
        // A third scrap, left empty, is gone once the sketch closes.
        session.newScrap()
        idleUntil(5_000) { session.scrap == 3 }
        model.closeSketch()
        idleUntil(5_000) { false }
        assertEquals(listOf(1, 2), SketchStore.scraps(s.folder, SketchView.PLAN))
        assertEquals(1, SketchStore.read(s.folder, SketchView.PLAN, 2)?.size)
    }

    /** Survex closes the loop: one Reshape moves every scrap, and Undo puts back one scrap at a time. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun reshapeMovesEveryScrap() {
        val model = model()
        val s = survey(feet = true)
        writeScraps(s, SimpleTraverse.layout(s.info, s.shots))
        val before1 = SketchStore.read(s.folder, SketchView.PLAN, 1)!!.toSet()
        val before2 = SketchStore.read(s.folder, SketchView.PLAN, 2)!!.toSet()
        show("sketch-scraps-reshape-phone-411dp", s, model, waitForPreview = true) { session ->
            val r = session.pending
            assertNotNull("the banner shows first", r)
            assertEquals("both scraps would move", 2, r!!.scrapsMoving)
            session.applyPending()
            idleUntil(5_000) { session.pending == null && session.items.toSet() != before2 }
            assertTrue("scrap 2 moved", session.items.toSet() != before2)
            assertTrue("scrap 1 moved too", session.otherScraps[1].orEmpty().toSet() != before1)
            session.undo()
            idleUntil(5_000) { session.items.toSet() == before2 }
            assertEquals("Undo puts scrap 2 back", before2, session.items.toSet())
            assertTrue("and leaves scrap 1 reshaped", session.otherScraps[1].orEmpty().toSet() != before1)
        }
    }

    /**
     * The Edit tool: a wall picked, its points shown with the current one ringed. A drag of
     * that point with Near reach is committed, the neighbours follow, and one Undo puts it back.
     */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun editToolOnAPhone() {
        val model = model()
        val s = survey(feet = true)
        model.showSurvey(s)
        idleUntil { !model.survexBusy && model.survex != null }
        writeSketch(s, CavernLayout(model.survex).layout(s.info, s.shots))
        val ui = SketchUi(cavesurvey.core.sketch.Toolbar.DEFAULT)
        show("sketch-edit-phone-411dp", s, model, waitForPreview = false, ui = ui) { session ->
            val wall = session.items.first { it is LineItem && it.symbol == "wall" } as LineItem
            val before = session.items
            val moved = cavesurvey.core.sketch.LineEdit.move(wall, 5, P2(0.0, -1.2), reach = 2.0) as LineItem
            commitEdit(session, moved)
            idleUntil { session.items != before }
            val now = session.items.first { it.id == wall.id } as LineItem
            assertEquals(wall.nodes[5].p.y - 1.2, now.nodes[5].p.y, 0.002)
            assertTrue("a neighbour follows part way", now.nodes[4].p.y < wall.nodes[4].p.y - 0.1 && now.nodes[4].p.y > wall.nodes[4].p.y - 1.2)
            assertEquals("the far end stays", wall.nodes[0].p, now.nodes[0].p)
            assertTrue("moved points are tied to the legs again", now.nodes[5].anchors.isNotEmpty())
            assertEquals("untouched points keep their ties", wall.nodes[0].anchors, now.nodes[0].anchors)
            val edited = session.items
            session.undo()
            idleUntil { session.items != edited }
            assertEquals("one Undo puts it back", before.map { cavesurvey.core.sketch.ItemCodec.encode(it) },
                session.items.map { cavesurvey.core.sketch.ItemCodec.encode(it) })
            session.redo()
            idleUntil { session.items == edited }
            ui.mode = SketchMode.EDIT
            ui.selected = wall.id
            ui.editPoint = 5
            ui.reach = 1
        }
    }

    /** The icon bar's symbol panel open on a phone: the rows of slots and All symbols. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun symbolPanelOnAPhone() = barPanel("sketch-symbols-phone-411dp", BarPanel.SYMBOLS)

    /** The icon bar's settings panel open on a phone: preset, weight, drawing scale, pen only. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun settingsPanelOnAPhone() = barPanel("sketch-settings-phone-411dp", BarPanel.SETTINGS)

    /** Upright on a small tablet: room for the current row's symbols in the bar itself. */
    @Test @Config(qualifiers = "w600dp-h960dp-port-tvdpi")
    fun sketchUpright600() = drawn("sketch-upright-600dp")

    /**
     * The detail line, sand, a ceiling height and a ledge drop beside the sample drawing, with the
     * detail line chosen so the top bar shows its join switch off and the bar shows its D.
     */
    private fun lineTools(name: String, panel: BarPanel?) {
        val model = model()
        val s = survey(feet = true)
        model.showSurvey(s)
        idleUntil { !model.survexBusy && model.survex != null }
        val layout = CavernLayout(model.survex).layout(s.info, s.shots)
        val legs = LegFrames.plan(layout)
        val store = SketchStore.open(s.folder, SketchView.PLAN)
        val s1 = layout.stations["1"]!!.at; val s3 = layout.stations["3"]!!.at; val s5 = layout.stations["5"]!!.at
        fun page(x: Double, y: Double) = P2(x, -y)
        val extra = listOf<SketchItem>(
            LineItem(0, "u:user", Ink(2.0), (0..8).map { Node(page(s1.x + 1.0 + it * 0.5, s1.y - 0.4 + 0.2 * kotlin.math.sin(it * 1.1))) }),
            LineItem(0, "u:user", Ink(2.0), (0..6).map { Node(page(s3.x - 3.5 + it * 0.45, s3.y + 0.5 + 0.15 * kotlin.math.cos(it * 1.3))) }),
            PointItem(0, "sand", Ink(2.0), Node(page(s3.x - 2.0, s3.y - 0.6))),
            PointItem(0, "u:ceiling-height", Ink(2.0), Node(page(s5.x + 1.0, s5.y - 2.0)), text = "12"),
            PointItem(0, "u:ledge-drop", Ink(2.0), Node(page(s1.x + 2.5, s1.y + 1.2)), text = "3.5"),
        )
        val start = drawAround(layout)
        var id = start.maxOf { it.id }
        store.commit((start + extra.map { it.withId(++id) }).map { SketchOp.Add(anchorItem(it, legs)) })
        store.snapshot(SketchRenderer())
        val ui = SketchUi(cavesurvey.core.sketch.Toolbar.DEFAULT)
        ui.slot = cavesurvey.core.sketch.Slot(cavesurvey.core.sketch.SymbolKind.LINE, "u:user")
        ui.panel = panel
        show(name, s, model, waitForPreview = false, ui = ui)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun lineToolsOnAPhone() = lineTools("sketch-line-tools-phone-411dp", null)

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun lineToolsSymbolsOnAPhone() = lineTools("sketch-line-tools-symbols-phone-411dp", BarPanel.SYMBOLS)

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun lineToolsSideways() = lineTools("sketch-line-tools-sideways-960dp", null)

    private fun barPanel(name: String, which: BarPanel) {
        val model = model()
        val s = survey(feet = true)
        model.showSurvey(s)
        idleUntil { !model.survexBusy && model.survex != null }
        writeSketch(s, CavernLayout(model.survex).layout(s.info, s.shots))
        val ui = SketchUi(cavesurvey.core.sketch.Toolbar.DEFAULT)
        ui.panel = which
        show(name, s, model, waitForPreview = false, ui = ui)
    }

    /**
     * Scraps named, deleted and joined: Undo takes back a delete or a join as a whole, a delete
     * keeps the files, and a deleted scrap can be brought back later. The picture shows the
     * strip just after a delete, with its Undo and the Deleted list.
     */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun scrapsNamedDeletedAndJoined() {
        val model = model()
        val s = survey(feet = true)
        model.showSurvey(s)
        idleUntil { !model.survexBusy && model.survex != null }
        writeScraps(s, CavernLayout(model.survex).layout(s.info, s.shots))
        val ui = SketchUi(cavesurvey.core.sketch.Toolbar.DEFAULT).apply { scrapsOpen = true }
        show("sketch-scrap-deleted-phone-411dp", s, model, waitForPreview = false, ui = ui) { session ->
            val size1 = session.scrapSizes[1]!!
            session.newScrap()
            idleUntil(5_000) { session.scrap == 3 }
            session.add(LineItem(0, "wall", Ink(2.0), listOf(Node(P2(0.0, 0.0)), Node(P2(2.0, 1.0)))))
            idleUntil(5_000) { session.items.size == 1 }

            session.rename(2, "  Pit series ")
            idleUntil(5_000) { session.scrapNames[2] == "Pit series" }
            assertEquals("Pit series", session.nameOf(2))
            assertEquals("Pit series", cavesurvey.core.sketch.ScrapIndex.load(s.folder).name(SketchView.PLAN, 2))

            // Delete scrap 3: the one before it shows, its files stay, Undo brings it back.
            session.deleteScrap(3)
            idleUntil(5_000) { session.scraps == listOf(1, 2) }
            assertEquals(2, session.scrap)
            assertEquals("Scrap 3 deleted", session.scrapUndo)
            assertEquals(listOf(1, 2), SketchStore.scraps(s.folder, SketchView.PLAN))
            assertTrue(File(s.folder, "sketches/plan-3.log").exists())
            session.undo()
            idleUntil(5_000) { session.scraps == listOf(1, 2, 3) }
            assertEquals(3, session.scrap)
            assertEquals(1, session.items.size)
            assertNull(session.scrapUndo)
            assertEquals(listOf(1, 2, 3), SketchStore.scraps(s.folder, SketchView.PLAN))

            // Join scrap 3 into scrap 1: its line moves there; Undo puts both back.
            session.joinScrap(3, 1)
            idleUntil(5_000) { session.scraps == listOf(1, 2) }
            assertEquals(1, session.scrap)
            assertEquals(size1 + 1, session.items.size)
            assertEquals("Scrap 3 joined into Scrap 1", session.scrapUndo)
            session.undo()
            idleUntil(5_000) { session.scraps == listOf(1, 2, 3) }
            assertEquals(3, session.scrap)
            assertEquals(1, session.items.size)
            assertEquals(size1, session.otherScraps[1]?.size)

            // Joined again and drawn over: Undo now takes back the drawing only; the join stays.
            session.joinScrap(3, 1)
            idleUntil(5_000) { session.scraps == listOf(1, 2) }
            session.add(LineItem(0, "pit", Ink(2.0), listOf(Node(P2(1.0, 0.0)), Node(P2(3.0, 1.0)))))
            idleUntil(5_000) { session.items.size == size1 + 2 }
            assertNull(session.scrapUndo)
            session.undo()
            idleUntil(5_000) { session.items.size == size1 + 1 }
            assertEquals(listOf(1, 2), session.scraps)
            assertEquals(listOf(DeletedScrap(3, "Scrap 3", "Scrap 1")), session.deletedScraps)

            // Brought back from Deleted scraps, as it was.
            session.restoreScrap(3)
            idleUntil(5_000) { session.scraps == listOf(1, 2, 3) }
            assertEquals(1, session.items.size)

            // Pit series deleted, for the picture.
            session.switchScrap(2)
            idleUntil(5_000) { session.scrap == 2 }
            session.deleteScrap(2)
            idleUntil(5_000) { session.scraps == listOf(1, 3) }
            assertEquals("Pit series deleted", session.scrapUndo)
            assertEquals(listOf("Pit series"), session.deletedScraps.map { it.name })
        }
        model.closeSketch()
        idleUntil(3_000) { false }
        assertEquals(listOf(1, 3), SketchStore.scraps(s.folder, SketchView.PLAN))
        assertNotNull("a deleted scrap's drawing is still in its files", SketchStore.read(s.folder, SketchView.PLAN, 2))
        // Opened again, it starts on the scraps that are left, and the only scrap can't be deleted.
        val again = model.sketch(SketchView.PLAN)!!
        idleUntil { again.loaded }
        assertEquals(listOf(1, 3), again.scraps)
        again.deleteScrap(1)
        idleUntil(5_000) { again.scraps == listOf(3) }
        again.deleteScrap(3)
        idleUntil(2_000) { again.notice != null }
        assertEquals(listOf(3), again.scraps)
        assertTrue(again.notice!!.contains("only scrap"))
    }
}
