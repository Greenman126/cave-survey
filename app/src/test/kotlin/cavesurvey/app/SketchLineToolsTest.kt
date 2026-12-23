package cavesurvey.app

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTouchInput
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.LineStyle
import cavesurvey.core.sketch.PointItem
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.sketch.Slot
import cavesurvey.core.sketch.SymbolKind
import cavesurvey.core.sketch.Toolbar
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.survex.Cavern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * Lines drawn through the screen's own touch handling: a smooth line starts where the pen went
 * down and ends where it lifted, the detail line doesn't join until its join switch is on, the
 * curves switch picks Smooth or Fine, the preset and weight buttons pick from their menus, and
 * a ceiling height asks for its number when it is placed.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class SketchLineToolsTest {
    @get:Rule val compose = createComposeRule()

    private fun survey(): SurveyFolder {
        val dir = File(Files.createTempDirectory("lines").toFile(), "Upper-Series")
        val s = SurveyFolder.create(dir, SurveyInfo("Upper Series", LocalDate.parse("2026-12-21")))
        s.record(ShotKind.MANUAL, 6.2, 95.0, -4.0, from = "0", to = "1")
        s.record(ShotKind.MANUAL, 5.4, 120.0, -8.0, from = "1", to = "2")
        return s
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

    private class Open(val ui: SketchUi, val session: SketchSession)

    private fun open(): Open {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        val exe = File(System.getProperty("cavern.exe") ?: "")
        val lib = File(System.getProperty("survex.lib") ?: "")
        val model = AppModel(app) { Cavern(exe, lib, Files.createTempDirectory("cavern").toFile()) }
        model.showSurvey(survey())
        val deadline = System.currentTimeMillis() + 30_000
        while (model.survexBusy && System.currentTimeMillis() < deadline) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        model.sketchView = SketchView.PLAN
        model.openSketch()
        val ui = SketchUi(Toolbar.DEFAULT)
        compose.setContent { FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { SketchScreen(model, ui) } } }
        val session = model.sketch(SketchView.PLAN)!!
        waitFor("the sketch to open") { session.loaded && ui.canvasView != null }
        return Open(ui, session)
    }

    private fun canvasSize(): Offset {
        val size = compose.onNodeWithTag(SKETCH_CANVAS_TAG).fetchSemanticsNode().size
        return Offset(size.width.toFloat(), size.height.toFloat())
    }

    /** A stroke through [pts], one move event each, as a finger draws it. */
    private fun stroke(pts: List<Offset>) {
        compose.onNodeWithTag(SKETCH_CANVAS_TAG).performTouchInput {
            down(pts.first())
            for (p in pts.drop(1)) moveTo(p)
            up()
        }
        compose.waitForIdle()
    }

    /** From [from], 35 px down, then a long gentle curve to the right: a start a hook check could take for a hook. */
    private fun jStroke(from: Offset): List<Offset> =
        (0..7).map { from + Offset(0f, it * 5f) } +
            (1..60).map { k -> from + Offset(k * 6f, 35f + 20f * kotlin.math.sin(k / 12f)) }

    private fun lines(o: Open) = o.session.items.filterIsInstance<LineItem>()

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun aSmoothLineStartsWherethePenWentDownAndEndsWhereItLifted() {
        val o = open()
        assertEquals("smooth curves to start with", LineStyle.SMOOTH, o.ui.toolbar.presets[o.ui.preset].style)
        val pts = jStroke(canvasSize() * 0.3f)
        stroke(pts)
        waitFor("the line") { lines(o).size == 1 }
        val v = o.ui.canvasView!!
        val line = lines(o).single()
        assertTrue("curves were fitted", line.nodes.drop(1).any { it.c1 != null })
        val start = v.toScreen(line.nodes.first().p)
        val end = v.toScreen(line.nodes.last().p)
        assertTrue("starts at the pen-down point: $start vs ${pts.first()}", (start - pts.first()).getDistance() < 1.5f)
        assertTrue("ends at the lift point: $end vs ${pts.last()}", (end - pts.last()).getDistance() < 1.5f)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun theDetailLineJoinsOnlyWithItsSwitchOnAndTheWallJoinsByDefault() {
        val o = open()
        val c = canvasSize()
        fun across(y: Float, x0: Float, x1: Float) = (0..20).map { Offset(x0 + (x1 - x0) * it / 20f, y) }
        // Detail line: the second stroke starts at the first one's end, but stays its own line.
        o.ui.slot = Slot(SymbolKind.LINE, "u:user")
        compose.onNodeWithContentDescription("Line joining off for Detail line: tap to turn on").assertExists()
        stroke(across(c.y * 0.3f, c.x * 0.1f, c.x * 0.45f))
        waitFor("detail line 1") { lines(o).size == 1 }
        stroke(across(c.y * 0.3f, c.x * 0.46f, c.x * 0.8f))
        waitFor("detail line 2") { lines(o).size == 2 }
        // Join on for the detail line: the next one joins.
        compose.onNodeWithContentDescription("Line joining off for Detail line: tap to turn on").performClick()
        waitFor("joining on") { o.ui.toolbar.joins(o.session.library.line("u:user")!!) }
        stroke(across(c.y * 0.3f, c.x * 0.81f, c.x * 0.95f))
        // Joined: still two lines, and the second now reaches the third stroke's end.
        val v = o.ui.canvasView!!
        waitFor("detail line 3 joined") {
            lines(o).size == 2 && lines(o).any { l -> l.nodes.maxOf { v.toScreen(it.p).x } > c.x * 0.9f && l.nodes.minOf { v.toScreen(it.p).x } < c.x * 0.5f }
        }
        // Wall: joins by default.
        o.ui.slot = Slot(SymbolKind.LINE, "wall")
        compose.onNodeWithContentDescription("Line joining on for Wall: tap to turn off").assertExists()
        stroke(across(c.y * 0.6f, c.x * 0.1f, c.x * 0.45f))
        waitFor("wall 1") { lines(o).size == 3 }
        stroke(across(c.y * 0.6f, c.x * 0.46f, c.x * 0.8f))
        Thread.sleep(500)
        waitFor("wall 2 joined") { lines(o).size == 3 && lines(o).count { it.symbol == "wall" } == 1 }
        // Points have nothing to join: the switch is off and can't be pressed.
        o.ui.slot = Slot(SymbolKind.POINT, "sand")
        compose.onNodeWithContentDescription("Line joining: only for lines").assertExists()
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun theCurvesSwitchAndThePresetAndWeightButtons() {
        val o = open()
        compose.onNodeWithContentDescription("Smooth curves on: tap to keep lines as drawn").performClick()
        compose.waitForIdle()
        assertEquals(LineStyle.FINE, o.ui.toolbar.presets[o.ui.preset].style)
        compose.onNodeWithContentDescription("Smooth curves off: tap to smooth new lines").performClick()
        compose.waitForIdle()
        assertEquals(LineStyle.SMOOTH, o.ui.toolbar.presets[o.ui.preset].style)

        compose.onNodeWithContentDescription("Preset: Smooth").performClick()
        compose.onNodeWithText("Straight").performClick()
        compose.waitForIdle()
        assertEquals(LineStyle.STRAIGHT, o.ui.toolbar.presets[o.ui.preset].style)
        compose.onNodeWithContentDescription("Smooth curves off: tap to smooth new lines").assertExists()

        compose.onNodeWithContentDescription("Weight: Standard").performClick()
        compose.onNodeWithText("Thick").performClick()
        compose.waitForIdle()
        assertEquals("Thick", o.ui.toolbar.weights[o.ui.weight].name)
        compose.onNodeWithContentDescription("Weight: Thick").assertExists()
    }

    /** The curves switch, the preset and the weight sit in the bar under the drawing; joining stays in the top bar. */
    private fun lineLookButtonsAreUnderTheDrawing() {
        open()
        val canvas = compose.onNodeWithTag(SKETCH_CANVAS_TAG).fetchSemanticsNode().boundsInRoot
        for (name in listOf("Smooth curves on: tap to keep lines as drawn", "Preset: Smooth", "Weight: Standard")) {
            val b = compose.onNodeWithContentDescription(name).fetchSemanticsNode().boundsInRoot
            assertTrue("$name under the drawing ($b, drawing $canvas)", b.top >= canvas.bottom - 1f)
            assertTrue("$name on the screen", b.right <= compose.onRoot().fetchSemanticsNode().boundsInRoot.right + 1f)
        }
        val join = compose.onNodeWithContentDescription("Line joining on for Wall: tap to turn off").fetchSemanticsNode().boundsInRoot
        assertTrue("join above the drawing", join.bottom <= canvas.top + 1f)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun lineLookButtonsAreUnderTheDrawingOnAPhone() = lineLookButtonsAreUnderTheDrawing()

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun lineLookButtonsAreUnderTheDrawingSideways() = lineLookButtonsAreUnderTheDrawing()

    /** Smooth to start with, also with a toolbar saved by an older copy of the app (no header line). */
    @Test
    fun smoothIsTheDefaultWithAnOlderSavedToolbar() {
        assertEquals(LineStyle.SMOOTH, Toolbar.DEFAULT.presets[SketchUi(Toolbar.DEFAULT).preset].style)
        val older = Toolbar.DEFAULT.encode().lines().drop(1).joinToString("\n")
        val loaded = Toolbar.decode(older)
        assertEquals(LineStyle.SMOOTH, loaded.presets[SketchUi(loaded).preset].style)
    }

    /**
     * A tap with the ceiling height chosen asks for its number. Any dialog over the sketch screen
     * (the label's too, as before) keeps Robolectric's Compose from ever going idle, so the clock
     * is stopped while the dialog is up and only the ask itself is checked here; what counts as a
     * number is checked on its own below.
     */
    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun aCeilingHeightAsksForItsNumber() {
        val o = open()
        o.ui.slot = Slot(SymbolKind.POINT, Toolbar.CEILING_HEIGHT)
        val at = canvasSize() * 0.5f
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(SKETCH_CANVAS_TAG).performTouchInput { down(at); up() }
        compose.mainClock.advanceTimeBy(500)
        val asked = o.ui.askText
        assertTrue("the number is asked for", asked != null)
        assertEquals(Toolbar.CEILING_HEIGHT, asked!!.symbol)
        assertTrue("nothing is placed before the number", o.session.items.none { it is PointItem })
        o.ui.askText = null
        compose.mainClock.advanceTimeBy(500)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun whatCountsAsANumber() {
        assertEquals("12", numberText(" 12 "))
        assertEquals("12.5", numberText("12,5"))
        assertEquals("3.5", numberText("3.5"))
        assertEquals(".5", numberText(".5"))
        assertEquals("7", numberText("7."))
        for (bad in listOf("", "12x", "-3", "1.2.3", "abc", "123456789")) assertEquals(bad, null, numberText(bad))
    }
}
