package cavesurvey.app

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyLibrary
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** Pictures of archiving: the list with the archived ones shown, and the dialogs. Kept apart from the
 *  long-press tests, whose Compose rule leaves captureRoboImage drawing a blank screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class ArchivePictureTest {
    private val app get() = RuntimeEnvironment.getApplication() as CaveSurveyApp

    private fun freshLibrary(): SurveyLibrary {
        app.surveyRoot.deleteRecursively()
        return SurveyLibrary(app.surveyRoot)
    }

    private fun started(): AppModel {
        val model = AppModel(app)
        model.start()
        val deadline = System.currentTimeMillis() + 10_000
        while (model.screen == Screen.Loading && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
        return model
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
