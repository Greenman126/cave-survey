package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import cavesurvey.core.ShotKind
import cavesurvey.core.store.SurveyCheck
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.survex.Cavern
import com.github.takahirom.roborazzi.captureRoboImage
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
 * Draws the main screens on Android 9 (the Tab Active2's last version) at the sizes the
 * Tab Active2 may report, and saves the pictures under app/build/screenshots. They show the
 * layout; only a real tablet shows how it feels with gloves.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class ScreenPictureTest {

    private fun sampleSurvey(lengthUnit: String = "metres", turnLeft: Boolean = false): SurveyFolder {
        val dir = File(Files.createTempDirectory("pic").toFile(), "Upper-Series")
        val s = SurveyFolder.create(dir, SurveyInfo("Upper Series", LocalDate.parse("2026-12-21"), team = "Ana, Ben",
            lengthUnit = lengthUnit))
        s.record(ShotKind.MANUAL, 6.02, 188.7, -3.1, from = "4", to = "5")
        repeat(3) { s.record(ShotKind.SCAN, 1.2 + it, 90.0 * it, 4.0, from = "5") }
        s.record(ShotKind.MANUAL, 3.48, 204.0, -21.5, from = "5", to = "6", comment = "pit on left")
        s.record(ShotKind.MANUAL, 5.11, 12.9, 8.4, from = "6", to = "2", comment = "closes loop to 2")
        val wrong = s.record(ShotKind.MANUAL, 9.99, 0.0, 0.0, from = "6", to = "7")
        s.delete((wrong as cavesurvey.core.store.RecordResult.Saved).shot.id)
        s.record(ShotKind.MANUAL, 2.95, 247.2, -6.0, from = "6", to = "7")
        if (turnLeft) {
            // The pit leg turned left on the extended profile; the legs after it follow.
            val pit = s.shots.first { it.from == "5" && it.to == "6" }
            s.edit(pit.id, mapOf("extend" to "left"))
        }
        return s
    }

    /**
     * A model that runs the real cavern, built for this computer by :core:buildHostCavern.
     * Without it (no C compiler), the pictures show Survex as not available.
     */
    private fun survexModel(): AppModel {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        val exe = File(System.getProperty("cavern.exe") ?: "")
        val lib = File(System.getProperty("survex.lib") ?: "")
        return AppModel(app) { Cavern(exe, lib, Files.createTempDirectory("cavern").toFile()) }
    }

    private fun waitForSurvex(model: AppModel) {
        val deadline = System.currentTimeMillis() + 20_000
        while ((model.survexBusy || model.survex == null) && System.currentTimeMillis() < deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    private fun shotList(name: String, lengthUnit: String = "metres", turnLeft: Boolean = false) {
        val model = survexModel()
        model.showSurvey(sampleSurvey(lengthUnit, turnLeft))
        waitForSurvex(model)
        captureRoboImage("build/screenshots/$name.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { ShotListScreen(model) } }
        }
    }

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun shotListSideways() = shotList("shot-list-sideways-960dp")

    private fun hiddenSplays(name: String) {
        val model = survexModel()
        model.showSurvey(sampleSurvey())
        if (model.showSplays) model.toggleSplays()
        waitForSurvex(model)
        captureRoboImage("build/screenshots/$name.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { ShotListScreen(model) } }
        }
    }

    /** The splay button pressed: the splay rows go, the button is struck through and outlined. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun splaysHiddenOnAPhone() = hiddenSplays("shot-list-splays-hidden-phone-411dp")

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun splaysHiddenSideways() = hiddenSplays("shot-list-splays-hidden-sideways-960dp")

    /**
     * A backsight named 7 to 6 that agrees with 6 to 7 (quiet blue row), then three BRIC4 readings
     * shot back towards 6 that the app named 7 to 8, about 4° off (red rows).
     */
    private fun backsightList(name: String) {
        val model = survexModel()
        val s = sampleSurvey()
        s.record(ShotKind.MANUAL, 2.96, 68.0, 5.5, from = "7", to = "6", comment = "backsight")
        repeat(3) { s.record(ShotKind.SHOT, 2.97 - it * 0.01, 71.0 + it * 0.1, 6.2, from = "7", to = "8") }
        model.showSurvey(s)
        waitForSurvex(model)
        captureRoboImage("build/screenshots/$name.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { ShotListScreen(model) } }
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun backsightOnAPhone() = backsightList("shot-list-backsight-phone-411dp")

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun backsightSideways() = backsightList("shot-list-backsight-sideways-960dp")

    @Test @Config(qualifiers = "w853dp-h480dp-land-hdpi")
    fun shotListSidewaysIfDenser() = shotList("shot-list-sideways-853dp")

    @Test @Config(qualifiers = "w600dp-h912dp-port-tvdpi")
    fun shotListUpright() = shotList("shot-list-upright-600dp")

    /** A typical phone held upright, like the one the app was first tried on. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun shotListOnAPhone() = shotList("shot-list-phone-411dp")

    /** One leg turned left on the extended profile: its arrow is bold, the legs after it follow in grey. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun shotListWithALegTurnedLeftOnAPhone() = shotList("shot-list-extend-phone-411dp", turnLeft = true)

    /** The choices a tap on a leg's arrow offers. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun extendChoicesOnAPhone() {
        captureRoboImage("build/screenshots/extend-choices-phone-411dp.png") {
            FieldTheme {
                Box(Modifier.fillMaxSize().background(Field.background)) {
                    Box(Modifier.background(Field.raised)) {
                        ExtendChoices("5", "6", cavesurvey.core.ShotExtend(cavesurvey.core.Extend.LEFT, chosen = true)) {}
                    }
                }
            }
        }
    }

    /** A survey in feet, as new surveys are: the distance column says ft. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun feetShotListOnAPhone() = shotList("shot-list-feet-phone-411dp", "feet")

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun surveyListOnAPhone() {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        val lib = cavesurvey.core.store.SurveyLibrary(app.surveyRoot)
        lib.create(SurveyInfo("Upper Series lower extension", LocalDate.parse("2026-12-21")))
        lib.create(SurveyInfo("Upper Series lower extension", LocalDate.parse("2026-12-21")))
        lib.create(SurveyInfo("test", LocalDate.parse("2026-12-21")))
        val model = AppModel(app)
        model.start()
        val deadline = System.currentTimeMillis() + 10_000
        while (model.screen == Screen.Loading && System.currentTimeMillis() < deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        captureRoboImage("build/screenshots/survey-list-phone-411dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { SurveyListScreen(model) } }
        }
    }

    /** A small cave with a loop, a side passage, a pitch and splays at most stations. */
    private fun plotSurvey(): SurveyFolder {
        val dir = File(Files.createTempDirectory("plot").toFile(), "Upper-Series")
        val s = SurveyFolder.create(dir, SurveyInfo("Upper Series", LocalDate.parse("2026-12-21"), team = "Ana, Ben"))
        val legs = listOf(
            Triple("0", "1", doubleArrayOf(6.2, 95.0, -4.0)), Triple("1", "2", doubleArrayOf(5.4, 120.0, -8.0)),
            Triple("2", "3", doubleArrayOf(7.9, 88.0, 2.0)), Triple("3", "4", doubleArrayOf(4.1, 20.0, -35.0)),
            Triple("4", "5", doubleArrayOf(6.6, 330.0, -5.0)), Triple("5", "1", doubleArrayOf(8.3, 228.0, 14.0)),
            Triple("3", "6", doubleArrayOf(5.0, 140.0, -60.0)), Triple("6", "7", doubleArrayOf(9.0, 150.0, -3.0)),
            Triple("7", "8", doubleArrayOf(6.4, 200.0, 4.0)), Triple("8", "9", doubleArrayOf(5.2, 175.0, -2.0)),
        )
        for ((from, to, m) in legs) {
            s.record(ShotKind.MANUAL, m[0], m[1], m[2], from = from, to = to)
            for (k in 0 until 4) s.record(ShotKind.SCAN, 1.0 + (k % 2) * 1.4, (m[1] + 45.0 + k * 90.0) % 360.0, -5.0 + k * 6, from = to)
        }
        return s
    }

    private fun plot(name: String, view: PlotView, facing: Double? = null, swivel: Boolean = false) {
        val model = survexModel()
        model.showSurvey(plotSurvey())
        waitForSurvex(model)
        model.openPlot()
        val method = cavesurvey.core.survex.CavernLayout(model.survex)
        captureRoboImage("build/screenshots/$name.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { PlotScreen(model, method, initialView = view, initialFacing = facing, holdSwivel = swivel) } }
        }
    }

    /**
     * A station picked on the plot, with its passage size: up typed in, the other sides
     * estimated from a scan of splays and shown grey.
     */
    private fun stationLrud(name: String) {
        val dir = File(Files.createTempDirectory("lrud").toFile(), "Upper-Series")
        val s = SurveyFolder.create(dir, SurveyInfo("Upper Series", LocalDate.parse("2026-12-21"), team = "Ana, Ben",
            lengthUnit = "feet"))
        val legs = listOf(Triple("A1", "A2", doubleArrayOf(21.0, 80.0, -4.0)), Triple("A2", "A3", doubleArrayOf(18.5, 120.0, 3.0)),
            Triple("A3", "A4", doubleArrayOf(25.2, 95.0, -8.0)))
        for ((from, to, m) in legs) {
            s.record(ShotKind.MANUAL, m[0], m[1], m[2], from = from, to = to)
            // A ring of splays round each station: walls 4.2 ft left and 6.8 ft right, roof 5.5 ft up, floor 1.5 ft down.
            for (k in 0 until 8) {
                val az = m[1] + k * 45.0
                val side = Math.sin(Math.toRadians(k * 45.0))
                val d = if (side > 0.3) 6.8 / side else if (side < -0.3) -4.2 / side else 9.0
                s.record(ShotKind.SCAN, d, az % 360.0, 0.0, from = to)
            }
            s.record(ShotKind.SCAN, 5.5, m[1], 88.0, from = to)
            s.record(ShotKind.SCAN, 1.5, m[1], -86.0, from = to)
        }
        s.setLrud("A3", cavesurvey.core.Lrud(null, null, 7.0, null))
        val model = survexModel()
        model.showSurvey(s)
        waitForSurvex(model)
        model.openPlot()
        val method = cavesurvey.core.survex.CavernLayout(model.survex)
        captureRoboImage("build/screenshots/$name.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) {
                PlotScreen(model, method, initialView = PlotView.PLAN, initialStation = "A3")
            } }
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun stationLrudOnAPhone() = stationLrud("station-lrud-phone-411dp")

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun stationLrudSideways() = stationLrud("station-lrud-sideways-960dp")

    /** The Details button: survey name, cave, team, sketcher and comment, for the survey sheet and exports. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun surveyDetailsOnAPhone() {
        val info = sampleSurvey().info.copy(cave = "Spring Hollow Cave", sketcher = "Ben",
            comment = "Pushed the upper passage past the squeeze.\nWet below station 6; bring a wetsuit next time.")
        captureRoboImage("build/screenshots/survey-details-phone-411dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { DetailsForm(info, {}, {}) } }
        }
    }

    /** What tapping the Survex line shows: the loop and its closure. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun survexDetailsOnAPhone() {
        val model = survexModel()
        val s = plotSurvey()
        model.showSurvey(s)
        waitForSurvex(model)
        val r = model.survex!!
        captureRoboImage("build/screenshots/survex-details-phone-411dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { SurvexDetails(r, s.shots, {}) } }
        }
    }

    /** A typing slip Survex rejects: the line on the shot list and the message tied to its shot. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun survexErrorOnAPhone() {
        val model = survexModel()
        val s = sampleSurvey()
        s.record(ShotKind.MANUAL, 4.0, 10.0, 0.0, from = "7", to = "7")
        model.showSurvey(s)
        waitForSurvex(model)
        captureRoboImage("build/screenshots/survex-error-shot-list-phone-411dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { ShotListScreen(model) } }
        }
        val r = model.survex!!
        captureRoboImage("build/screenshots/survex-error-details-phone-411dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { SurvexDetails(r, s.shots, {}) } }
        }
    }

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun plotPlanSideways() = plot("plot-plan-sideways-960dp", PlotView.PLAN)

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun plotProfileSideways() = plot("plot-profile-sideways-960dp", PlotView.PROFILE)

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun plotPlanOnAPhone() = plot("plot-plan-phone-411dp", PlotView.PLAN)

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun plotProfileOnAPhone() = plot("plot-profile-phone-411dp", PlotView.PROFILE)

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun plotProjectedOnAPhone() = plot("plot-projected-phone-411dp", PlotView.PROJECTED)

    /** Mid-pick: the plot tipped forward and swivelled to the bearing being chosen. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun plotProjectedSwivelOnAPhone() = plot("plot-projected-swivel-phone-411dp", PlotView.PROJECTED, facing = 60.0, swivel = true)

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun plotProjectedSideways() = plot("plot-projected-sideways-960dp", PlotView.PROJECTED)

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun plot3dOnAPhone() = plot("plot-3d-phone-411dp", PlotView.TURN, facing = 30.0)

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun plot3dSideways() = plot("plot-3d-sideways-960dp", PlotView.TURN, facing = 30.0)

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun recoveryScreen() {
        val s = sampleSurvey()
        val log = File(s.folder, SurveyFolder.LOG)
        val lines = log.readLines().toMutableList()
        lines[3] = lines[3].replace("dist=", "dist=8")
        log.writeText(lines.joinToString("\n", postfix = "\n"))
        val check: SurveyCheck = SurveyFolder.open(s.folder).check
        val model = AppModel(RuntimeEnvironment.getApplication() as CaveSurveyApp)
        val report = RecoveryReport("crash", listOf(check), null, s.folder.parentFile!!)
        captureRoboImage("build/screenshots/recovery-sideways-960dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { RecoveryScreen(report, model) } }
        }
    }

    // Typing a shot in, in a feet survey: full-width readings on a phone, one row on the tablet.
    private val typedShot = cavesurvey.core.Shot(7, java.time.Instant.parse("2026-12-22T10:00:00Z"), ShotKind.MANUAL, "5", "6", 11.4, 204.0, -21.5,
        null, null, null, "pit on left", emptySet(), null, false)

    private fun shotEntry(name: String, initial: cavesurvey.core.Shot?) {
        captureRoboImage("build/screenshots/$name.png") {
            FieldTheme {
                Box(Modifier.fillMaxSize().background(Field.background)) {
                    ShotForm(initial, "6", "7", {}, {}, onDelete = {}, lengthUnit = cavesurvey.core.Lengths.FEET)
                }
            }
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun typeAShotInOnAPhone() = shotEntry("shot-entry-phone-411dp", null)

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun changeAShotOnAPhone() = shotEntry("shot-change-phone-411dp", typedShot)

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun typeAShotInSideways() = shotEntry("shot-entry-sideways-960dp", null)

    @Test @Config(qualifiers = "w600dp-h912dp-port-tvdpi")
    fun typeAShotInUpright() = shotEntry("shot-entry-upright-600dp", null)
}
