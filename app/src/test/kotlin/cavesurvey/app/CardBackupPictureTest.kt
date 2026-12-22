package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cavesurvey.app.backup.CardBackupController
import cavesurvey.app.backup.CardBackupPanel
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyLibrary
import cavesurvey.core.backup.CardBackup
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.LocalDate

/** The SD card backup: its line on the Surveys screen and its dialog, on a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w411dp-h891dp-port-xxhdpi")
class CardBackupPictureTest {
    private val app get() = RuntimeEnvironment.getApplication() as CaveSurveyApp
    private val copied = Instant.parse("2026-12-22T19:42:00Z")

    private fun model(status: CardBackupController.Status): AppModel {
        val lib = SurveyLibrary(app.surveyRoot)
        if (lib.list().isEmpty()) {
            lib.create(SurveyInfo("Upper Passage", LocalDate.parse("2026-12-21")))
            lib.create(SurveyInfo("Lower Series", LocalDate.parse("2026-12-14")))
        }
        val model = AppModel(app)
        model.start()
        val deadline = System.currentTimeMillis() + 10_000
        while (model.screen == Screen.Loading && System.currentTimeMillis() < deadline) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        model.card.status = status
        return model
    }

    private fun surveys(name: String, status: CardBackupController.Status) {
        val model = model(status)
        captureRoboImage("build/screenshots/$name.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { SurveyListScreen(model) } }
        }
    }

    private fun panel(name: String, model: AppModel, restoring: Boolean = false) {
        captureRoboImage("build/screenshots/$name.png") {
            FieldTheme {
                Box(Modifier.fillMaxSize().background(Field.background).padding(16.dp), contentAlignment = Alignment.Center) {
                    CardBackupPanel(model, {}, {}, startRestoring = restoring)
                }
            }
        }
    }

    private val working = CardBackupController.Status(CardBackupController.State.OK, "SD card › CaveSurvey", lastCopy = copied)

    @Test fun surveysBackingUp() = surveys("card-backup-on-surveys-phone-411dp", working)

    @Test fun surveysCardMissing() = surveys("card-backup-missing-surveys-phone-411dp",
        working.copy(state = CardBackupController.State.MISSING))

    @Test fun surveysBackupOff() = surveys("card-backup-off-surveys-phone-411dp", CardBackupController.Status(CardBackupController.State.OFF))

    @Test fun setUp() = panel("card-backup-setup-phone-411dp", model(CardBackupController.Status(CardBackupController.State.OFF)))

    @Test fun working() = panel("card-backup-dialog-phone-411dp", model(working))

    @Test fun full() = panel("card-backup-full-phone-411dp", model(working.copy(state = CardBackupController.State.FULL)))

    @Test
    fun restoreList() {
        val model = model(working)
        model.card.cardSurveys = listOf(
            CardBackup.CardSurvey("Upper-Passage", "Upper Passage", LocalDate.parse("2026-12-21"), 46, copied, 20_000,
                File(app.surveyRoot, "Upper-Passage")),
            CardBackup.CardSurvey("Bat-Crawl", "Bat Crawl", LocalDate.parse("2026-11-30"), 112,
                Instant.parse("2026-11-30T23:10:00Z"), 40_000, null),
        )
        panel("card-backup-restore-phone-411dp", model, restoring = true)
    }
}
