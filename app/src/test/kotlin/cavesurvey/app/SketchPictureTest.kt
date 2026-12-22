package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.plot.Layout
import cavesurvey.core.plot.SimpleTraverse
import cavesurvey.core.sketch.AreaItem
import cavesurvey.core.sketch.Ink
import cavesurvey.core.sketch.LegFrames
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.Node
import cavesurvey.core.sketch.P2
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

    private fun show(name: String, s: SurveyFolder, model: AppModel, waitForPreview: Boolean, ui: SketchUi? = null, then: (SketchSession) -> Unit = {}) {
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
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { SketchScreen(model, ui) } }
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
        session.review()
        idleUntil(5_000) { session.pending != null }
        assertNotNull("Reshape… shows the banner again", session.pending)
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
}
