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
import cavesurvey.core.SurveyInfo
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.Ink
import cavesurvey.core.sketch.ItemCodec
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.Node
import cavesurvey.core.sketch.PointItem
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.sketch.Toolbar
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.survex.Cavern
import org.junit.Assert.assertEquals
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
 * The eraser through the screen's own touch handling: it takes the points it passes over and
 * cuts the line there, leaves a line alone when it only crosses between points, takes a symbol
 * by its point, and one stroke is one undo step. On a phone and a sideways tablet.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class SketchEraseTest {
    @get:Rule val compose = createComposeRule()

    private fun waitFor(what: String, timeoutMs: Long = 15_000, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!done() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle(); compose.waitForIdle(); Thread.sleep(20)
        }
        assertTrue("timed out waiting for $what", done())
    }

    private fun pump(ms: Long) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        compose.waitForIdle()
    }

    private fun swipe(from: Offset, to: Offset) {
        compose.onNodeWithTag(SKETCH_CANVAS_TAG).performTouchInput {
            down(from)
            for (k in 1..8) moveTo(from + (to - from) * (k / 8f))
            up()
        }
        compose.waitForIdle()
    }

    private fun erase() {
        val dir = File(Files.createTempDirectory("erase").toFile(), "Upper-Series")
        val s = SurveyFolder.create(dir, SurveyInfo("Upper Series", LocalDate.parse("2026-12-21")))
        s.record(ShotKind.MANUAL, 6.2, 95.0, -4.0, from = "0", to = "1")
        s.record(ShotKind.MANUAL, 5.4, 120.0, -8.0, from = "1", to = "2")
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        val exe = File(System.getProperty("cavern.exe") ?: "")
        val lib = File(System.getProperty("survex.lib") ?: "")
        val model = AppModel(app) { Cavern(exe, lib, Files.createTempDirectory("cavern").toFile()) }
        model.showSurvey(s)
        val deadline = System.currentTimeMillis() + 30_000
        while (model.survexBusy && System.currentTimeMillis() < deadline) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        model.sketchView = SketchView.PLAN
        model.openSketch()
        val ui = SketchUi(Toolbar.DEFAULT)
        compose.setContent { FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { SketchScreen(model, ui) } } }
        val session = model.sketch(SketchView.PLAN)!!
        waitFor("the sketch to open") { session.loaded && ui.canvasView != null }
        pump(1_500)

        val node = compose.onNodeWithTag(SKETCH_CANVAS_TAG).fetchSemanticsNode()
        val mid = Offset(node.size.width / 2f, node.size.height / 2f)
        val dp = compose.density.density
        val step = 50f * dp // points 50 dp apart, well over the eraser's 14 dp
        val v = ui.canvasView!!
        fun at(i: Int, dy: Float = 0f) = Offset(mid.x + (i - 3) * step, mid.y + dy * dp)
        val start = session.items.size
        session.add(LineItem(0, "wall", Ink(2.0), (0..6).map { Node(v.toPage(at(it))) }))
        session.add(PointItem(0, "stalagmite", Ink(2.0), Node(v.toPage(at(1, 100f)))))
        waitFor("the wall and symbol to be added") { session.items.size == start + 2 }
        val wall = session.items.first { it is LineItem && it.nodes.size == 7 } as LineItem
        fun encoded() = session.items.map { ItemCodec.encode(it) }

        ui.mode = SketchMode.ERASE
        compose.waitForIdle()

        // Across the wall half way between two points: the line is crossed, no point is touched.
        val untouched = encoded()
        swipe(at(4, -60f) + Offset(step / 2, 0f), at(4, 60f) + Offset(step / 2, 0f))
        pump(500)
        assertEquals("crossing between points erases nothing", untouched, encoded())

        // Down through point 3: the wall is cut in two, three points each.
        swipe(at(3, -60f), at(3, 60f))
        waitFor("the wall to be cut") { session.items.count { it is LineItem } == 2 }
        val pieces = session.items.filterIsInstance<LineItem>().sortedBy { it.nodes.first().p.x }
        assertEquals(listOf(3, 3), pieces.map { it.nodes.size })
        assertEquals("the left piece keeps the wall's id", wall.id, pieces[0].id)
        assertEquals(wall.nodes.take(3).map { it.p }, pieces[0].nodes.map { it.p })
        assertEquals(wall.nodes.drop(4).map { it.p }, pieces[1].nodes.map { it.p })

        // Along the right piece from its first point to its last: all three go, so the piece goes.
        swipe(at(4) + Offset(0f, 2f), at(6) + Offset(0f, 2f))
        waitFor("the right piece to go") { session.items.count { it is LineItem } == 1 }

        // Past the symbol, outside the eraser: it stays. Over its point: it goes.
        swipe(at(1, 100f) + Offset(30f * dp, -40f * dp), at(1, 100f) + Offset(30f * dp, 40f * dp))
        pump(500)
        assertEquals(1, session.items.count { it is PointItem })
        swipe(at(1, 70f), at(1, 130f))
        waitFor("the symbol to go") { session.items.none { it is PointItem } }

        // Each stroke is one undo step: undo brings back the symbol, then the right piece, then the whole wall.
        session.undo(); waitFor("undo the symbol") { session.items.count { it is PointItem } == 1 }
        session.undo(); waitFor("undo the right piece") { session.items.count { it is LineItem } == 2 }
        session.undo(); waitFor("undo the cut") { session.items.count { it is LineItem } == 1 }
        assertEquals(untouched, encoded())
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun eraseOnAPhone() = erase()

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun eraseSideways() = erase()
}
