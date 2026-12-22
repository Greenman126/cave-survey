package cavesurvey.app

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import cavesurvey.core.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.SurveyInfoFile
import cavesurvey.core.SurveyLibrary
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/**
 * The phone showed an endless spinner when a survey folder couldn't be read. Start-up must
 * always end on a screen that says what happened.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class StartupTest {

    private fun startAndWait(model: AppModel) {
        model.start()
        val deadline = System.currentTimeMillis() + 10_000
        while (model.screen == Screen.Loading && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun unreadableSurveyFolderOpensRecoveryNotASpinner() {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        app.surveyRoot.deleteRecursively()
        SurveyLibrary(app.surveyRoot).create(SurveyInfo("test", LocalDate.parse("2026-12-21")))
        // An earlier install's folder: survey.txt can't be opened (stood in for by a folder).
        val old = File(app.surveyRoot, "sidrd").apply { mkdirs() }
        File(old, SurveyInfoFile.NAME).mkdir()
        File(old, SurveyFolder.LOG).writeText("# cave-survey shots.log v1\n")

        val model = AppModel(app)
        startAndWait(model)

        val s = model.screen
        assertTrue("still on the spinner", s != Screen.Loading)
        assertTrue("expected the recovery screen, got $s", s is Screen.Recovery)
        val report = (s as Screen.Recovery).report
        assertTrue(report.folderError!!.contains("sidrd"))
        assertTrue(model.surveys.any { it.name == "test" && it.problem == null })
        captureRoboImage("build/screenshots/recovery-unreadable-phone-411dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { RecoveryScreen(report, model) } }
        }
    }

    @Test
    fun cleanFoldersGoStraightToTheList() {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        app.surveyRoot.deleteRecursively()
        app.crashMarker.delete()
        SurveyLibrary(app.surveyRoot).create(SurveyInfo("test", LocalDate.parse("2026-12-21")))
        val model = AppModel(app)
        startAndWait(model)
        assertTrue("got ${model.screen}", model.screen == Screen.Surveys)
    }
}
