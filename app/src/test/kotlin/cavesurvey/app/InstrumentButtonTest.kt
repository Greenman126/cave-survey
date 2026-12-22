package cavesurvey.app

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import cavesurvey.app.instrument.InstrumentButton
import cavesurvey.app.instrument.linkColor
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.instrument.LinkState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

/**
 * The instrument button at the top of the shot list: a tap opens connecting, a long press
 * also shows the remote buttons (Shot, Scan, Laser, Get missed), and the dot is green only
 * while connected.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class InstrumentButtonTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun model(): AppModel {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        val m = AppModel(app) { cavesurvey.core.survex.Cavern(File(""), File(""), Files.createTempDirectory("cavern").toFile()) }
        val dir = File(Files.createTempDirectory("button").toFile(), "Entrance-Series")
        m.showSurvey(SurveyFolder.create(dir, SurveyInfo("Entrance Series", LocalDate.parse("2026-12-22"))))
        return m
    }

    @Test
    fun theDotIsGreenOnlyWhileConnected() {
        assertEquals(Field.good, linkColor(LinkState.Connected("BRIC4_1234")))
        assertEquals(Field.danger, linkColor(LinkState.Off))
        assertEquals(Field.danger, linkColor(LinkState.Connecting("BRIC4_1234")))
    }

    @Test
    fun aTapOpensConnectingWithoutTheRemoteButtons() {
        val m = model()
        compose.setContent { FieldTheme { InstrumentButton(m.instrument) } }
        compose.onNodeWithContentDescription("No instrument connected. Tap to connect.").performClick()
        compose.onNodeWithText("Instrument").assertExists()
        compose.onNodeWithText("Remote buttons").assertDoesNotExist()
        compose.onNodeWithText("Shot").assertDoesNotExist()
    }

    @Test
    fun aLongPressAlsoShowsTheRemoteButtons() {
        val m = model()
        compose.setContent { FieldTheme { InstrumentButton(m.instrument) } }
        compose.onNodeWithContentDescription("No instrument connected. Tap to connect.").performTouchInput { longClick() }
        compose.onNodeWithText("Remote buttons").assertExists()
        compose.onNodeWithText("Shot").assertExists()
        compose.onNodeWithText("Scan").assertExists()
    }
}
