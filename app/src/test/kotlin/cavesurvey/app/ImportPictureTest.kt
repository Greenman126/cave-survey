package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import cavesurvey.core.importer.SurveyImport
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The import preview, on a phone and on the Tab Active2 held sideways, for a two-survey Compass file. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class ImportPictureTest {
    private val dat = listOf(
        """
        FRIARS HOLE
        SURVEY NAME: FH1
        SURVEY DATE: 7 10 1985  COMMENT:Entrance series
        SURVEY TEAM:
        Joe Smith, Ann Bee
        DECLINATION: -2.00  FORMAT: DDDDLUDRLADNF  CORRECTIONS: 0.00 0.00 0.00

                FROM           TO   LENGTH  BEARING      INC     LEFT       UP     DOWN    RIGHT   FLAGS  COMMENTS

               FH1          FH2    25.00   135.00   -10.00     3.00     5.00     2.00     4.00  Big room
               FH2          FH3    10.50   180.00     0.00    -9.90    -9.90    -9.90    -9.90
        """.trimIndent(),
        """
        FRIARS HOLE
        SURVEY NAME: Upper_Series
        SURVEY DATE: 12 1 2003  COMMENT:
        SURVEY TEAM:
        Cy Dee
        DECLINATION: 0.00  FORMAT: DMMDLRUDLADBF  CORRECTIONS: 0.00 0.00 0.00 CORRECTIONS2: 0.00 0.00

                FROM           TO   LENGTH  BEARING      INC     LEFT       UP     DOWN    RIGHT     AZM2     INC2   FLAGS  COMMENTS

               FH2          B1    32.81    90.00     5.00    -9.90    -9.90    -9.90    -9.90   270.00    -5.00
        """.trimIndent(),
    ).joinToString("\n\u000c\n")

    private fun show(name: String) {
        val result = SurveyImport.read("Friars Hole.dat", dat.toByteArray())
        captureRoboImage("build/screenshots/$name.png") {
            FieldTheme {
                Box(Modifier.fillMaxSize().background(Field.background), contentAlignment = Alignment.Center) {
                    ImportForm(result, existing = setOf("Upper Series"), busy = false, onDismiss = {}, onImport = {})
                }
            }
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun importOnAPhone() = show("import-phone-411dp")

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun importSideways() = show("import-sideways-960dp")
}
