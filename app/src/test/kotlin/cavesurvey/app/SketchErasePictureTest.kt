package cavesurvey.app

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.Ink
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.Node
import cavesurvey.core.sketch.PointItem
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.sketch.Toolbar
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.survex.Cavern
import com.github.takahirom.roborazzi.captureRoboImage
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
import kotlin.math.sin

/**
 * Pictures of the eraser half way through a stroke, pen still down, on a phone and a sideways
 * tablet: two walls and a symbol across the middle, the eraser dragged down through both walls.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class SketchErasePictureTest {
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

    /** Drawn straight from the screen's views, since Compose's own capture waits for a frame that never comes here. */
    private fun save(name: String) = compose.onRoot().captureRoboImage("build/screenshots/$name.png")

    private fun pictures(name: String) {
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
        val v = ui.canvasView!!
        // Two wavy walls, 280 dp long, a point every 12 dp, 70 dp apart; a stalagmite between them.
        fun wall(dy: Float) = (0..23).map { i ->
            val x = mid.x + (i - 11.5f) * 12f * dp
            Node(v.toPage(Offset(x, mid.y + dy * dp + 6f * dp * sin(i * 0.7f))))
        }
        val before = session.items.size
        session.add(LineItem(0, "wall", Ink(2.0), wall(-35f)))
        session.add(LineItem(0, "wall", Ink(2.0), wall(35f)))
        session.add(PointItem(0, "stalagmite", Ink(2.0), Node(v.toPage(mid + Offset(70f * dp, 0f)))))
        waitFor("the walls to be added") { session.items.size == before + 3 }
        ui.mode = SketchMode.ERASE
        compose.waitForIdle()

        // Down above the top wall, through it, through the gap and on to just past the bottom wall.
        val from = mid + Offset(-30f * dp, -80f * dp)
        val to = mid + Offset(-10f * dp, 45f * dp)
        compose.onNodeWithTag(SKETCH_CANVAS_TAG).performTouchInput {
            down(from)
            for (k in 1..12) moveTo(from + (to - from) * (k / 12f))
        }
        compose.waitForIdle()
        pump(200)
        save("$name-erasing")
        compose.onNodeWithTag(SKETCH_CANVAS_TAG).performTouchInput { up() }
        compose.waitForIdle()
        pump(500)
        save("$name-erased")
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun eraseOnAPhone() = pictures("sketch-erase-phone-411dp")

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun eraseSideways() = pictures("sketch-erase-sideways-960dp")
}
