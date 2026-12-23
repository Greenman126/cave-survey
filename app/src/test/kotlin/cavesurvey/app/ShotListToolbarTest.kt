package cavesurvey.app

import android.os.Looper
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyFolder
import androidx.compose.ui.test.onNodeWithText as textNode
import androidx.compose.ui.test.assertIsDisplayed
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

    /** The splay button hides splay rows and nothing else; new splays still save while hidden. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun theSplayButtonHidesAndShowsSplayRows() {
        val dir = File(Files.createTempDirectory("splay").toFile(), "Upper-Series")
        val s = SurveyFolder.create(dir, SurveyInfo("Upper Series", LocalDate.parse("2026-12-21")))
        s.record(ShotKind.MANUAL, 6.02, 188.7, -3.1, from = "4", to = "5")
        s.record(ShotKind.SCAN, 1.23, 90.0, 4.0, from = "5")
        s.record(ShotKind.SCAN, 2.34, 180.0, 4.0, from = "5")
        repeat(3) { s.record(ShotKind.SHOT, 3.48, 204.0, -21.5, from = "5", to = "6") }
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        val m = AppModel(app)
        m.showSurvey(s)
        shadowOf(Looper.getMainLooper()).idle()
        compose.setContent { FieldTheme { ShotListScreen(m) } }

        assertTrue(m.showSplays)
        compose.textNode("1.23").assertIsDisplayed()
        compose.onNodeWithContentDescription("Splays shown: tap to hide").performClick()
        compose.waitForIdle()
        compose.textNode("1.23").assertDoesNotExist()
        compose.textNode("2.34").assertDoesNotExist()
        // Legs stay, still grouped as one row of three shots.
        compose.textNode("6.02").assertIsDisplayed()
        compose.textNode("×3 ▸").assertIsDisplayed()
        compose.onNodeWithContentDescription("2 splays hidden: tap to show").assertExists()
        compose.textNode("All saved · 2 legs · 2 splays").assertExists()

        // A splay arriving while they are hidden is saved and counted, just not listed.
        s.record(ShotKind.SCAN, 4.56, 270.0, 1.0, from = "6")
        m.showSurvey(s)
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
        assertEquals(3, s.shots.count { it.isSplay })
        compose.textNode("All saved · 2 legs · 3 splays").assertExists()
        compose.textNode("4.56").assertDoesNotExist()

        // The choice outlasts the screen and the app's restart.
        assertFalse(AppModel(app).showSplays)

        compose.onNodeWithContentDescription("3 splays hidden: tap to show").performClick()
        compose.waitForIdle()
        compose.textNode("4.56").assertIsDisplayed()
        compose.textNode("All saved · 2 legs · 3 splays").assertExists()
        assertTrue(AppModel(app).showSplays)
    }
}
