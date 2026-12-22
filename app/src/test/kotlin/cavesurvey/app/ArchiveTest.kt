package cavesurvey.app

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.SurveyLibrary
import com.github.takahirom.roborazzi.captureRoboImage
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
import java.time.LocalDate

/** A long press on a survey archives it; archived surveys sit behind one line and come back the same way. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class ArchiveTest {
    @get:Rule val compose = createComposeRule()

    private val app get() = RuntimeEnvironment.getApplication() as CaveSurveyApp

    private fun freshLibrary(): SurveyLibrary {
        app.surveyRoot.deleteRecursively()
        return SurveyLibrary(app.surveyRoot)
    }

    private fun started(): AppModel {
        val model = AppModel(app)
        model.start()
        waitFor { model.screen != Screen.Loading }
        return model
    }

    private fun waitFor(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!done() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("timed out", done())
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun longPressArchivesAndTheArchivedLineBringsItBack() {
        val lib = freshLibrary()
        lib.create(SurveyInfo("Upper Series", LocalDate.parse("2026-12-21")))
        val old = lib.create(SurveyInfo("Test shots", LocalDate.parse("2026-12-20")))
        old.record(ShotKind.MANUAL, 3.0, 10.0, 0.0, from = "1", to = "2")
        val model = started()
        compose.setContent { FieldTheme { SurveyListScreen(model) } }

        compose.onNodeWithText("Test shots").performTouchInput { longClick() }
        compose.onNodeWithText("Archive Test shots?").assertExists()
        compose.onNodeWithText("Archive").performClick()
        waitFor { model.surveys.any { it.name == "Test shots" && it.archived } }
        compose.waitForIdle()
        compose.onNodeWithText("Test shots").assertDoesNotExist()
        compose.onNodeWithText("Archived (1)").assertExists()
        assertEquals(1, lib.open(old.folder).shots.size)

        compose.onNodeWithText("Show").performClick()
        compose.onNodeWithText("Test shots").performTouchInput { longClick() }
        compose.onNodeWithText("Unarchive").performClick()
        waitFor { model.surveys.none { it.archived } }
        compose.waitForIdle()
        compose.onNodeWithText("Archived (1)").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun deleteOnlyFromTheArchivedListAfterAConfirmation() {
        val lib = freshLibrary()
        val keep = lib.create(SurveyInfo("Upper Series", LocalDate.parse("2026-12-21")))
        val old = lib.create(SurveyInfo("Test shots", LocalDate.parse("2026-12-20")))
        lib.setArchived(old.folder, true)
        val model = started()
        compose.setContent { FieldTheme { SurveyListScreen(model, startShowArchived = true) } }

        // An active survey's dialog has no delete.
        compose.onNodeWithText("Upper Series").performTouchInput { longClick() }
        compose.onNodeWithText("Delete…").assertDoesNotExist()
        compose.onNodeWithText("Cancel").performClick()

        compose.onNodeWithText("Test shots").performTouchInput { longClick() }
        compose.onNodeWithText("Delete…").performClick()
        compose.onNodeWithText("Delete Test shots for good?").assertExists()
        compose.onNodeWithText("Delete").performClick()
        waitFor { model.surveys.size == 1 }
        assertFalse(old.folder.exists())
        assertTrue(keep.folder.exists())
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun statsLeaveArchivedSurveysOut() {
        val lib = freshLibrary()
        lib.create(SurveyInfo("Upper Series", LocalDate.parse("2026-12-21")))
            .record(ShotKind.MANUAL, 3.0, 10.0, 0.0, from = "1", to = "2")
        val old = lib.create(SurveyInfo("Test shots", LocalDate.parse("2026-12-20")))
        lib.setArchived(old.folder, true)
        val model = started()
        model.openAllStats()
        waitFor { model.allStats.isNotEmpty() }
        assertEquals(listOf("Upper Series"), model.allStats.map { it.name })
    }

    /** Pictures: the list with the archived ones shown, and the two dialogs. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun archivePictures() {
        val lib = freshLibrary()
        lib.create(SurveyInfo("Upper Series lower extension", LocalDate.parse("2026-12-21")))
        lib.create(SurveyInfo("Upper Passage", LocalDate.parse("2026-12-21")))
        val a = lib.create(SurveyInfo("Test shots", LocalDate.parse("2026-12-19")))
        val b = lib.create(SurveyInfo("Friars Hole 1985", LocalDate.parse("2026-12-18")))
        lib.setArchived(a.folder, true)
        lib.setArchived(b.folder, true)
        val model = started()
        captureRoboImage("build/screenshots/archive-list-phone-411dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { SurveyListScreen(model, startShowArchived = true) } }
        }
        val entry = model.surveys.first { !it.archived }
        for ((ask, name) in listOf(SurveyAsk.ARCHIVE to "archive-ask", SurveyAsk.ARCHIVED to "archived-ask", SurveyAsk.DELETE to "delete-ask")) {
            val e = if (ask == SurveyAsk.ARCHIVE) entry else model.surveys.first { it.archived }
            captureRoboImage("build/screenshots/$name-phone-411dp.png") {
                FieldTheme {
                    Box(Modifier.fillMaxSize().background(Field.background), contentAlignment = Alignment.Center) {
                        SurveyAskForm(e, ask, cardOn = true)
                    }
                }
            }
        }
    }
}
