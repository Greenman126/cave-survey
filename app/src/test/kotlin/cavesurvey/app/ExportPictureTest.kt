package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The export dialog, on a phone and on the Tab Active2 held sideways. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class ExportPictureTest {
    private fun export(name: String, status: String?) {
        captureRoboImage("build/screenshots/$name.png") {
            FieldTheme {
                Box(Modifier.fillMaxSize().background(Field.background), contentAlignment = Alignment.Center) {
                    ExportForm("Upper Series", busy = false, status = status, onDismiss = {}, onSave = {}, onShare = {})
                }
            }
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun exportOnAPhone() = export("export-phone-411dp", null)

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun exportSideways() = export("export-sideways-960dp",
        "Saved 5 files in Documents/CaveSurvey/Upper-Series/export.")
}
