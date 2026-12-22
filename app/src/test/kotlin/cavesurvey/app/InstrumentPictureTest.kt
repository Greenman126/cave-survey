package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import cavesurvey.app.instrument.FoundInstrument
import cavesurvey.app.instrument.InstrumentSheet
import cavesurvey.core.ShotKind
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.instrument.Command
import cavesurvey.core.instrument.LinkState
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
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

/**
 * The shot list with the practice BRIC4 (the simulated one debug builds offer) connected:
 * shots go through the real driver, the live leg rule and shots.log, then the screen is drawn.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class InstrumentPictureTest {

    private fun model(): AppModel {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        val exe = File(System.getProperty("cavern.exe") ?: "")
        val lib = File(System.getProperty("survex.lib") ?: "")
        return AppModel(app) { cavesurvey.core.survex.Cavern(exe, lib, Files.createTempDirectory("cavern").toFile()) }
    }

    private fun survey(): SurveyFolder {
        val dir = File(Files.createTempDirectory("instr").toFile(), "Entrance-Series")
        val s = SurveyFolder.create(dir, SurveyInfo("Entrance Series", LocalDate.parse("2026-12-22"), team = "Ana, Ben"))
        s.record(ShotKind.MANUAL, 4.10, 85.0, -6.0, from = "0", to = "1")
        return s
    }

    private fun waitUntil(what: String, ok: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15_000
        while (!ok()) {
            check(System.currentTimeMillis() < deadline) { "timed out waiting for $what" }
            // Moves the main thread's clock on too, so the 1.5 s pause before Survex runs passes.
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            Thread.sleep(20)
        }
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    /** Connects the practice BRIC4 and takes three agreeing shots and two scans. */
    private fun connectedWithShots(): Pair<AppModel, SurveyFolder> {
        val m = model()
        val s = survey()
        m.showSurvey(s)
        val c = m.instrument
        c.connect(FoundInstrument("BRIC4_PRACTICE", "practice", simulated = true))
        waitUntil("the practice BRIC4 to connect") { c.state is LinkState.Connected }
        repeat(3) { i ->
            c.send(Command.SHOT)
            waitUntil("shot ${i + 1}") { s.shots.size == 2 + i }
        }
        repeat(2) { i ->
            c.send(Command.SCAN)
            waitUntil("scan ${i + 1}") { s.shots.size == 5 + i }
        }
        waitUntil("Survex") { !m.survexBusy && m.survex != null }
        return m to s
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun practiceBric4OnAPhone() {
        val (m, s) = connectedWithShots()
        // Three agreeing shots made the leg 1 to 2; the scans are splays from 2.
        val reopened = SurveyFolder.open(s.folder).shots
        assertEquals(3, reopened.count { it.isLeg && it.from == "1" && it.to == "2" && it.source == "bric4-practice" })
        assertEquals(2, reopened.count { it.kind == ShotKind.SCAN && it.isSplay && it.from == "2" })
        assertTrue(reopened.filter { it.source != null }.all { it.raw != null && it.index != null })
        captureRoboImage("build/screenshots/bric4-connected-phone-411dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { ShotListScreen(m) } }
        }
        m.instrument.disconnect()
    }

    /** Renaming a leg taken as three shots renames all three, so they stay one row. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun renamingALegKeepsItsShotsTogether() {
        val (m, s) = connectedWithShots()
        val leg = cavesurvey.core.ShotRow.of(s.shots).filterIsInstance<cavesurvey.core.ShotRow.Leg>().single()
        captureRoboImage("build/screenshots/leg-rename-phone-411dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { LegRenameForm(leg, {}, { _, _ -> }) } }
        }
        m.instrument.disconnect()
        m.editAll(leg.shots.map { it.id }, mapOf("from" to "A1", "to" to "A2"))
        waitUntil("the rename") { s.shots.count { it.from == "A1" && it.to == "A2" } == 3 }
        val after = cavesurvey.core.ShotRow.of(SurveyFolder.open(s.folder).shots).filterIsInstance<cavesurvey.core.ShotRow.Leg>()
        assertEquals(1, after.size)
        assertEquals("A1" to "A2", after[0].from to after[0].to)
        assertEquals(3, after[0].shots.size)
    }

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun practiceBric4Sideways() {
        val (m, _) = connectedWithShots()
        captureRoboImage("build/screenshots/bric4-connected-sideways-960dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { ShotListScreen(m) } }
        }
        m.instrument.disconnect()
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun notConnectedOnAPhone() {
        val m = model()
        m.showSurvey(survey())
        waitUntil("Survex") { !m.survexBusy && m.survex != null }
        captureRoboImage("build/screenshots/bric4-not-connected-phone-411dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { ShotListScreen(m) } }
        }
    }

    @Test @Config(qualifiers = "w960dp-h552dp-land-tvdpi")
    fun notConnectedSideways() {
        val m = model()
        m.showSurvey(survey())
        waitUntil("Survex") { !m.survexBusy && m.survex != null }
        captureRoboImage("build/screenshots/bric4-not-connected-sideways-960dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { ShotListScreen(m) } }
        }
    }

    /** What a tap on the instrument button opens before any instrument has been used. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun instrumentSheetOnAPhone() {
        val m = model()
        m.showSurvey(survey())
        waitUntil("Survex") { !m.survexBusy && m.survex != null }
        captureRoboImage("build/screenshots/bric4-sheet-phone-411dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { InstrumentSheet(m.instrument, {}) } }
        }
    }

    /** What a long press opens while connected: the remote buttons as well. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun remoteButtonsOnAPhone() {
        val (m, _) = connectedWithShots()
        captureRoboImage("build/screenshots/bric4-remote-phone-411dp.png") {
            FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { InstrumentSheet(m.instrument, {}, remote = true) } }
        }
        m.instrument.disconnect()
    }
}
