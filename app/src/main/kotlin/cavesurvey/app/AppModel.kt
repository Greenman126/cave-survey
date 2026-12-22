package cavesurvey.app

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cavesurvey.core.RecordResult
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyBackup
import cavesurvey.core.SurveyCheck
import cavesurvey.core.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.SurveyLibrary
import java.io.File
import java.util.concurrent.Executors

sealed class Screen {
    data object Loading : Screen()
    data object NeedPermission : Screen()
    data class Recovery(val report: RecoveryReport) : Screen()
    data object Surveys : Screen()
    data object Shots : Screen()
    /** The lineplot of the open survey. Read only. */
    data object Plot : Screen()
}

data class RecoveryReport(
    val crash: String?,
    val checks: List<SurveyCheck>,
    val folderError: String?,
    val root: File,
)

/**
 * Holds what the screens show. Every file write runs on one background thread, in order,
 * so the screen never waits on the storage chip and writes never overlap.
 */
class AppModel(private val app: CaveSurveyApp) {
    var screen by mutableStateOf<Screen>(Screen.Loading)
        private set
    var surveys by mutableStateOf<List<SurveyLibrary.Entry>>(emptyList())
        private set
    var survey by mutableStateOf<SurveyFolder?>(null)
        private set
    /** Bumped after every change so the shot list redraws. */
    var revision by mutableIntStateOf(0)
        private set
    var notice by mutableStateOf<String?>(null)
    var lowStorage by mutableStateOf(false)
        private set

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "survey-io") }
    private val main = Handler(Looper.getMainLooper())
    private val library get() = SurveyLibrary(app.surveyRoot, appVersion = BuildConfig.VERSION_NAME)

    private fun background(work: () -> Unit) = io.execute {
        try {
            work()
        } catch (e: Exception) {
            onMain { notice = "Could not save: ${e.message}. Nothing already saved was changed." }
        }
    }

    private fun onMain(block: () -> Unit) = main.post(block)

    fun needPermission() { screen = Screen.NeedPermission }

    /** Checks every survey folder at start-up. Any problem opens the recovery screen. */
    fun start() {
        screen = Screen.Loading
        background {
            val root = app.surveyRoot
            val crash = app.crashMarker.takeIf { it.exists() }?.readText()
            if (!root.exists() && !root.mkdirs()) {
                onMain { screen = Screen.Recovery(RecoveryReport(crash, emptyList(), "Can't create ${root.path}", root)) }
                return@background
            }
            val entries = library.list()
            val checks = entries.mapNotNull { e ->
                try { library.open(e.folder).check } catch (ex: Exception) { null }
            }
            val unreadable = entries.size - checks.size
            val low = root.usableSpace in 0 until LOW_STORAGE_BYTES
            onMain {
                surveys = entries
                lowStorage = low
                val bad = checks.filter { !it.isClean }
                screen = if (crash != null || bad.isNotEmpty() || unreadable > 0) {
                    Screen.Recovery(RecoveryReport(crash, checks,
                        if (unreadable > 0) "${plural(unreadable, "survey folder")} could not be opened" else null, root))
                } else Screen.Surveys
            }
        }
    }

    fun leaveRecovery() {
        app.crashMarker.delete()
        refreshList()
        screen = Screen.Surveys
    }

    fun backupAll(done: (String) -> Unit) = background {
        val made = library.list().map { SurveyBackup.zip(it.folder).name }
        onMain { done("Made ${plural(made.size, "backup zip")}, one in each survey's backups folder.") }
    }

    private fun refreshList() = background {
        val entries = library.list()
        onMain { surveys = entries }
    }

    fun createSurvey(info: SurveyInfo) = background {
        val s = library.create(info)
        onMain { openLoaded(s) }
    }

    fun openSurvey(entry: SurveyLibrary.Entry) = background {
        val s = library.open(entry.folder)
        onMain {
            if (!s.check.isClean) {
                screen = Screen.Recovery(RecoveryReport(null, listOf(s.check), null, app.surveyRoot))
            } else openLoaded(s)
        }
    }

    /** Shows an already opened survey. Used by the screen picture tests. */
    fun showSurvey(s: SurveyFolder) = openLoaded(s)

    private fun openLoaded(s: SurveyFolder) {
        survey = s
        revision++
        screen = Screen.Shots
    }

    fun openPlot() {
        if (survey != null) screen = Screen.Plot
    }

    fun closePlot() {
        screen = if (survey != null) Screen.Shots else Screen.Surveys
    }

    fun closeSurvey() {
        val s = survey
        if (s != null) background { SurveyBackup.zip(s.folder) }
        survey = null
        refreshList()
        screen = Screen.Surveys
    }

    fun addManual(from: String, to: String?, distance: Double, azimuth: Double, clino: Double, comment: String?) {
        val s = survey ?: return
        background {
            val r = s.record(ShotKind.MANUAL, distance, azimuth, clino, from = from, to = to, comment = comment)
            onMain {
                if (r is RecordResult.Pending) notice = "Not saved yet (${r.error.message}). It is kept on screen and retried."
                revision++
            }
        }
    }

    fun edit(shotId: Long, changes: Map<String, String?>) = change { it.edit(shotId, changes) }
    fun delete(shotId: Long) = change { it.delete(shotId) }
    fun restore(shotId: Long) = change { it.restore(shotId) }

    fun retry() {
        val s = survey ?: return
        background {
            val left = s.retryPending()
            onMain {
                notice = if (left == 0) "Everything is saved." else "${plural(left, "change")} still not saved."
                revision++
            }
        }
    }

    private fun change(op: (SurveyFolder) -> java.io.IOException?) {
        val s = survey ?: return
        background {
            val err = op(s)
            onMain {
                if (err != null) notice = "Not saved yet (${err.message}). It is kept on screen and retried."
                revision++
            }
        }
    }

    companion object {
        const val LOW_STORAGE_BYTES = 200L * 1024 * 1024
    }
}
