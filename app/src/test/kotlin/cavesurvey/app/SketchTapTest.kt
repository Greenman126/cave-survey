package cavesurvey.app

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import cavesurvey.core.ShotKind
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.sketch.Ink
import cavesurvey.core.sketch.ItemCodec
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.Node
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.sketch.Toolbar
import cavesurvey.core.survex.Cavern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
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
 * Select and Edit tapped as a finger taps: a press, a few pixels of shake, a lift, sent through
 * the screen's own touch handling on the drawing. A real finger nearly always moves a little
 * between press and lift; before the touch slop, that shake counted as a drag and nothing was
 * picked. Checked on a phone and a sideways tablet, in all three views and in a second scrap.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class SketchTapTest {
    @get:Rule val compose = createComposeRule()

    private fun survey(): SurveyFolder {
        val dir = File(Files.createTempDirectory("tap").toFile(), "Upper-Series")
        val s = SurveyFolder.create(dir, SurveyInfo("Upper Series", LocalDate.parse("2026-12-21")))
        s.record(ShotKind.MANUAL, 6.2, 95.0, -4.0, from = "0", to = "1")
        s.record(ShotKind.MANUAL, 5.4, 120.0, -8.0, from = "1", to = "2")
        s.record(ShotKind.MANUAL, 7.9, 88.0, 2.0, from = "2", to = "3")
        return s
    }

    private fun pump(ms: Long) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        compose.waitForIdle()
    }

    private fun waitFor(what: String, timeoutMs: Long = 15_000, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!done() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            Thread.sleep(20)
        }
        assertTrue("timed out waiting for $what", done())
    }

    private class Open(val model: AppModel, val ui: SketchUi, val session: SketchSession)

    /** The sketch screen on [view], with Survex done (when it can run here) and the drawing settled. */
    private fun open(view: SketchView): Open {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        val exe = File(System.getProperty("cavern.exe") ?: "")
        val lib = File(System.getProperty("survex.lib") ?: "")
        val model = AppModel(app) { Cavern(exe, lib, Files.createTempDirectory("cavern").toFile()) }
        model.showSurvey(survey())
        val deadline = System.currentTimeMillis() + 30_000
        while (model.survexBusy && System.currentTimeMillis() < deadline) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        model.sketchView = view
        model.openSketch()
        val ui = SketchUi(Toolbar.DEFAULT)
        compose.setContent { FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { SketchScreen(model, ui) } } }
        val session = model.sketch(view)!!
        waitFor("the sketch to open") { session.loaded && ui.canvasView != null }
        // The projected profile picks its bearing first, then fits the drawing to the screen.
        pump(1_500)
        return Open(model, ui, session)
    }

    private fun canvasSize(): Offset {
        val size = compose.onNodeWithTag(SKETCH_CANVAS_TAG).fetchSemanticsNode().size
        return Offset(size.width.toFloat(), size.height.toFloat())
    }

    /** Adds a straight wall of nine points across the middle of the drawing, 240 px long on screen. */
    private fun wallAcrossTheMiddle(o: Open): LineItem {
        val v = o.ui.canvasView!!
        val mid = v.toPage(canvasSize() * 0.5f)
        val step = 30.0 / v.scale
        val wall = LineItem(0, "wall", Ink(2.0), (-4..4).map { Node(P2(mid.x + it * step, mid.y)) })
        val before = o.session.items.map { it.id }.toSet()
        o.session.add(wall)
        waitFor("the wall to be added") { o.session.items.any { it.id !in before } }
        return o.session.items.first { it.id !in before } as LineItem
    }

    /** Where point [i] of the item with [id] is on the drawing now, in the canvas's pixels. */
    private fun onScreen(o: Open, id: Long, i: Int = 4): Offset {
        val line = o.session.items.first { it.id == id } as LineItem
        val at = o.ui.canvasView!!.toScreen(line.nodes[i].p)
        val size = canvasSize()
        assertTrue("point $i is on the drawing: $at in $size", at.x in 0f..size.x && at.y in 0f..size.y)
        return at
    }

    /** A finger's tap: down, a few pixels of shake well inside the touch slop, up. */
    private fun shakyTap(at: Offset) {
        compose.onNodeWithTag(SKETCH_CANVAS_TAG).performTouchInput {
            down(at)
            moveTo(at + Offset(3f, -2f))
            moveTo(at + Offset(5f, 1f))
            moveTo(at + Offset(4f, 3f))
            up()
        }
        compose.waitForIdle()
    }

    private fun drag(from: Offset, by: Offset) {
        compose.onNodeWithTag(SKETCH_CANVAS_TAG).performTouchInput {
            down(from)
            for (k in 1..6) moveTo(from + by * (k / 6f))
            up()
        }
        compose.waitForIdle()
    }

    private fun encoded(o: Open) = o.session.items.map { ItemCodec.encode(it) }

    /** Select and Edit pick with a shaky tap, still drag past the slop, and a shaky tap moves nothing. */
    private fun selectAndEdit() {
        val o = open(SketchView.PLAN)
        val wall = wallAcrossTheMiddle(o)

        // Select: a shaky tap on the wall picks it; a shaky tap well off it lets it go.
        o.ui.mode = SketchMode.SELECT
        shakyTap(onScreen(o, wall.id))
        waitFor("Select to pick the wall") { o.ui.selected == wall.id }
        val unchanged = encoded(o)
        shakyTap(onScreen(o, wall.id) + Offset(0f, -200f))
        waitFor("Select to let the wall go") { o.ui.selected == null }
        assertEquals("shaky taps in Select move nothing", unchanged, encoded(o))

        // A drag past the slop on the chosen wall still moves its point.
        shakyTap(onScreen(o, wall.id))
        waitFor("Select to pick the wall again") { o.ui.selected == wall.id }
        val scale = o.ui.canvasView!!.scale
        val y0 = (o.session.items.first { it.id == wall.id } as LineItem).nodes[4].p.y
        drag(onScreen(o, wall.id), Offset(0f, -150f))
        waitFor("the dragged point to move") { (o.session.items.first { it.id == wall.id } as LineItem).nodes[4].p.y != y0 }
        val y1 = (o.session.items.first { it.id == wall.id } as LineItem).nodes[4].p.y
        assertEquals("the point follows the finger", y0 - 150.0 / scale, y1, 3.0 / scale)

        // Edit: nothing chosen, a shaky tap picks the wall and its nearest point.
        o.ui.selected = null
        o.ui.mode = SketchMode.EDIT
        compose.waitForIdle()
        shakyTap(onScreen(o, wall.id, 2))
        waitFor("Edit to pick the wall") { o.ui.selected == wall.id }
        assertEquals("Edit makes the tapped point current", 2, o.ui.editPoint)
        // A shaky tap on another point of the chosen wall makes it current, and moves nothing.
        val before = encoded(o)
        shakyTap(onScreen(o, wall.id, 6))
        waitFor("Edit to make point 6 current") { o.ui.editPoint == 6 }
        pump(300)
        assertEquals("a shaky tap in Edit moves no point", before, encoded(o))
        // A real drag in Edit still moves the point.
        drag(onScreen(o, wall.id, 6), Offset(0f, -120f))
        waitFor("Edit to move point 6") { encoded(o) != before }

        // Pen only: a finger still picks in Select.
        o.ui.penOnly = true
        o.ui.mode = SketchMode.SELECT
        o.ui.selected = null
        compose.waitForIdle()
        shakyTap(onScreen(o, wall.id, 0))
        waitFor("a finger to pick with Pen only on") { o.ui.selected == wall.id }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun selectAndEditOnAPhone() = selectAndEdit()

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun selectAndEditSideways() = selectAndEdit()

    private fun selectIn(view: SketchView) {
        val o = open(view)
        val wall = wallAcrossTheMiddle(o)
        o.ui.mode = SketchMode.SELECT
        shakyTap(onScreen(o, wall.id))
        waitFor("Select to pick the wall in $view") { o.ui.selected == wall.id }
        o.ui.selected = null
        o.ui.mode = SketchMode.EDIT
        compose.waitForIdle()
        shakyTap(onScreen(o, wall.id))
        waitFor("Edit to pick the wall in $view") { o.ui.selected == wall.id }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun selectInTheProfile() = selectIn(SketchView.PROFILE)

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun selectInTheProjectedProfile() = selectIn(SketchView.PROJECTED)

    /** In a second scrap a tap picks that scrap's wall, not the faint one from scrap 1 under it. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun selectInASecondScrap() {
        val o = open(SketchView.PLAN)
        val first = wallAcrossTheMiddle(o)
        val firstCode = ItemCodec.encode(first)
        o.session.newScrap()
        waitFor("scrap 2") { o.session.scrap == 2 && o.session.items.isEmpty() }
        val second = wallAcrossTheMiddle(o)
        o.ui.mode = SketchMode.SELECT
        shakyTap(onScreen(o, second.id))
        waitFor("Select to pick scrap 2's wall") { o.ui.selected == second.id }
        assertNotNull(o.session.items.firstOrNull { it.id == o.ui.selected })
        o.ui.selected = null
        o.session.switchScrap(1)
        waitFor("scrap 1") { o.session.scrap == 1 && o.session.items.any { ItemCodec.encode(it) == firstCode } }
        o.ui.mode = SketchMode.EDIT
        compose.waitForIdle()
        assertNull(o.ui.selected)
        shakyTap(onScreen(o, first.id))
        waitFor("Edit to pick scrap 1's wall") { o.ui.selected == first.id }
    }
}
