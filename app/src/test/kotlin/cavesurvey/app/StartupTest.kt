package cavesurvey.app

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyInfoFile
import cavesurvey.core.store.SurveyLibrary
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

    /** Android 11+ without All files access: an earlier install's folder looks empty to the app. */
    private fun oldInstallFolder(app: CaveSurveyApp): File {
        app.surveyRoot.deleteRecursively()
        app.crashMarker.delete()
        app.accessDeclined = false
        SurveyLibrary(app.surveyRoot).create(SurveyInfo("new one", LocalDate.parse("2026-12-22")))
        return File(app.surveyRoot, "sidrd").apply { mkdirs() }
    }

    private fun snapshot(dir: File) = dir.walkTopDown().map { it.relativeTo(dir).path + ":" + it.length() }.toList()

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun foldersFromAnEarlierInstallAreOfferedOnce() {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        val old = oldInstallFolder(app)
        val before = snapshot(old)
        app.allFilesAccess = { FileAccess.NOT_GRANTED }

        val model = AppModel(app)
        startAndWait(model)
        val s = model.screen
        assertTrue("expected the access offer, got $s", s is Screen.Recovery && s.report.access?.folders == listOf("sidrd"))
        val report = (s as Screen.Recovery).report
        captureRoboImage("build/screenshots/access-offer-phone-411dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { RecoveryScreen(report, model) } }
        }

        // Not now: an empty start, a reminder on the list, and the old folder left alone.
        model.declineAccess(report.access!!.folders)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(model.screen == Screen.Surveys)
        assertTrue(model.closedFolders == listOf("sidrd"))
        assertTrue(app.accessDeclined)
        captureRoboImage("build/screenshots/survey-list-access-reminder-phone-411dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { SurveyListScreen(model) } }
        }

        // The next start doesn't ask again.
        val again = AppModel(app)
        startAndWait(again)
        assertTrue("got ${again.screen}", again.screen == Screen.Surveys)
        assertTrue(again.closedFolders == listOf("sidrd"))
        assertTrue("the old folder changed", snapshot(old) == before)
    }

    @Test
    fun withAccessOnNothingIsOffered() {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        oldInstallFolder(app)
        app.allFilesAccess = { FileAccess.GRANTED }
        val model = AppModel(app)
        startAndWait(model)
        assertTrue("got ${model.screen}", model.screen == Screen.Surveys)
        assertTrue(model.closedFolders.isEmpty())
    }

    @Test
    fun comingBackFromSettingsWithAccessChecksAgain() {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        oldInstallFolder(app)
        var access = FileAccess.NOT_GRANTED
        app.allFilesAccess = { access }
        val model = AppModel(app)
        startAndWait(model)
        assertTrue(model.screen is Screen.Recovery)
        model.awaitAccess()
        access = FileAccess.GRANTED
        model.onResumed()
        val deadline = System.currentTimeMillis() + 10_000
        while (model.screen != Screen.Surveys && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        assertTrue("got ${model.screen}", model.screen == Screen.Surveys)
    }
}
