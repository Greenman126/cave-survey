package cavesurvey.app

import android.os.Looper
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyFolder
import org.junit.Assert.assertEquals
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
 * The shot list's toolbar is icons now: each one still has its name, for screen readers and a
 * long press, and does the same job as the word it replaced.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class ShotListToolbarTest {
    @get:Rule val compose = createComposeRule()

    private fun model(): AppModel {
        val dir = File(Files.createTempDirectory("bar").toFile(), "Upper-Series")
        val s = SurveyFolder.create(dir, SurveyInfo("Upper Series", LocalDate.parse("2026-12-21")))
        s.record(ShotKind.MANUAL, 6.02, 188.7, -3.1, from = "4", to = "5")
        val m = AppModel(RuntimeEnvironment.getApplication() as CaveSurveyApp)
        m.showSurvey(s)
        shadowOf(Looper.getMainLooper()).idle()
        return m
    }

    private fun tapGoesTo(name: String, screen: Screen) {
        val m = model()
        compose.setContent { FieldTheme { ShotListScreen(m) } }
        compose.onNodeWithContentDescription(name).performClick()
        compose.waitForIdle()
        assertEquals(screen, m.screen)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun lineplotOpensThePlot() = tapGoesTo("Lineplot", Screen.Plot)

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun sketchOpensTheSketch() = tapGoesTo("Sketch", Screen.Sketch)

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun statisticsOpensTheStats() = tapGoesTo("Statistics", Screen.SurveyStats)

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun statisticsSitsInTheToolbarSideways() = tapGoesTo("Statistics", Screen.SurveyStats)

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun theOtherIconsOpenTheirDialogs() {
        val m = model()
        compose.setContent { FieldTheme { ShotListScreen(m) } }
        compose.onNodeWithContentDescription("Add a shot").performClick()
        compose.onNodeWithText("Save").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithContentDescription("Survey details").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithContentDescription("Export").performClick()
        compose.waitForIdle()
    }
}
