package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import cavesurvey.core.ShotKind
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyLibrary
import cavesurvey.core.stats.SurveyStats
import cavesurvey.core.survex.Cavern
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
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

/** The statistics pages, with figures from the real cavern built for this computer. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class StatsPictureTest {
    private val app get() = RuntimeEnvironment.getApplication() as CaveSurveyApp

    private fun model() = AppModel(app) {
        Cavern(File(System.getProperty("cavern.exe") ?: ""), File(System.getProperty("survex.lib") ?: ""),
            Files.createTempDirectory("cavern").toFile())
    }

    private fun idleUntil(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 30_000
        while (!done() && System.currentTimeMillis() < deadline) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    /** A pitch series in feet: BRIC4 legs shot three times, a backsight, a loop, splays and a duplicate. */
    private fun record(s: SurveyFolder, scale: Double = 1.0) {
        fun leg(from: String, to: String, d: Double, az: Double, inc: Double, times: Int = 3) =
            repeat(times) { s.record(ShotKind.MANUAL, d * scale + it * 0.1, az + it * 0.3, inc, from = from, to = to) }
        leg("1", "2", 32.4, 12.0, -8.0)
        leg("2", "3", 18.9, 95.0, -41.0)
        leg("3", "4", 46.0, 160.0, -88.0)
        leg("4", "5", 27.3, 210.0, -12.0)
        leg("5", "6", 22.1, 300.0, 15.0)
        // The leg back to 3 closes the loop 3-4-5-6 with a small miss, as a real loop would.
        fun vec(d: Double, az: Double, inc: Double): DoubleArray {
            val h = d * Math.cos(Math.toRadians(inc))
            return doubleArrayOf(h * Math.sin(Math.toRadians(az)), h * Math.cos(Math.toRadians(az)), d * Math.sin(Math.toRadians(inc)))
        }
        val sum = listOf(vec(46.0, 160.0, -88.0), vec(27.3, 210.0, -12.0), vec(22.1, 300.0, 15.0))
            .reduce { a, b -> doubleArrayOf(a[0] + b[0], a[1] + b[1], a[2] + b[2]) }
        val back = doubleArrayOf(-sum[0], -sum[1], -sum[2])
        val d = Math.sqrt(back[0] * back[0] + back[1] * back[1] + back[2] * back[2]) * 1.01
        val az = (Math.toDegrees(Math.atan2(back[0], back[1])) + 360) % 360
        val inc = Math.toDegrees(Math.asin(back[2] / Math.sqrt(back[0] * back[0] + back[1] * back[1] + back[2] * back[2])))
        leg("6", "3", d, az, inc)
        leg("5", "4", 27.3, 30.0, 12.0, times = 1)
        leg("5", "7", 61.5, 180.0, -3.0)
        for ((st, n) in listOf("2" to 3, "4" to 4, "7" to 3)) repeat(n) {
            s.record(ShotKind.SCAN, 3.0 + it, 90.0 * it, 5.0, from = st)
        }
        val dup = s.record(ShotKind.MANUAL, 15.0, 0.0, 0.0, from = "7", to = "8") as cavesurvey.core.store.RecordResult.Saved
        s.edit(dup.shot.id, mapOf("flags" to "dup"))
    }

    private fun sample(unit: String = "feet"): SurveyFolder {
        val dir = File(Files.createTempDirectory("pic").toFile(), "Wet-Pitch-Series")
        val s = SurveyFolder.create(dir, SurveyInfo("Wet Pitch Series", LocalDate.parse("2026-12-21"),
            team = "Ana, Ben", lengthUnit = unit))
        record(s)
        return s
    }

    private fun surveyStats(name: String) {
        val model = model()
        model.showSurvey(sample())
        idleUntil { !model.survexBusy && model.survex != null }
        model.openSurveyStats()
        assertEquals(Screen.SurveyStats, model.screen)
        val st = SurveyStats.of(model.survey!!.info, model.survey!!.shots, model.survex)
        if (model.survex?.processed == true) assertEquals(SurveyStats.Source.SURVEX, st.positionsFrom)
        captureRoboImage("build/screenshots/$name.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { SurveyStatsScreen(model) } }
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun surveyStatsOnAPhone() = surveyStats("stats-survey-phone-411dp")

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun surveyStatsSideways() = surveyStats("stats-survey-sideways-960dp")

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun allStatsOnAPhone() {
        val lib = SurveyLibrary(app.surveyRoot)
        record(lib.create(SurveyInfo("Wet Pitch Series", LocalDate.parse("2026-12-21"), lengthUnit = "feet")))
        record(lib.create(SurveyInfo("Upper Series", LocalDate.parse("2026-11-02"), lengthUnit = "feet")), scale = 0.6)
        record(lib.create(SurveyInfo("Old Rift (metres)", LocalDate.parse("2025-08-16"), lengthUnit = "metres")), scale = 0.3)
        val before = app.surveyRoot.walkTopDown().filter { it.isFile }.associate { it.path to it.lastModified() }
        val model = model()
        model.openAllStats()
        idleUntil { !model.allStatsLoading && model.allStats.size >= 3 }
        val names = model.allStats.map { it.name }
        assertTrue(names.toString(), names.containsAll(listOf("Wet Pitch Series", "Upper Series", "Old Rift (metres)")))
        assertFalse(model.allStatsLoading)
        // Reading for the totals changed no file.
        assertEquals(before, app.surveyRoot.walkTopDown().filter { it.isFile }.associate { it.path to it.lastModified() })
        captureRoboImage("build/screenshots/stats-all-phone-411dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { AllStatsScreen(model) } }
        }
        captureRoboImage("build/screenshots/survey-list-stats-phone-411dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { SurveyListScreen(model) } }
        }
    }
}
