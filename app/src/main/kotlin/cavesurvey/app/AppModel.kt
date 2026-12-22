package cavesurvey.app

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cavesurvey.core.store.RecordResult
import cavesurvey.core.Shot
import cavesurvey.core.Extend
import cavesurvey.core.ShotKind
import cavesurvey.core.store.SurveyBackup
import cavesurvey.core.store.SurveyCheck
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyLibrary
import cavesurvey.app.backup.CardBackupController
import cavesurvey.app.instrument.InstrumentController
import cavesurvey.core.live.LiveShots
import cavesurvey.core.instrument.SaveOutcome
import cavesurvey.core.survex.Cavern
import cavesurvey.core.survex.SurvexResult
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
    /** The sketch of the open survey, plan or profile. */
    data object Sketch : Screen()
    /** Statistics for the open survey. */
    data object SurveyStats : Screen()
    /** Statistics across every survey. */
    data object AllStats : Screen()
}

data class RecoveryReport(
    val crash: String?,
    val checks: List<SurveyCheck>,
    val folderError: String?,
    val root: File,
    /** Folders an earlier install made, offered for All files access; null when not offered. */
    val access: AccessOffer? = null,
)

/** Survey folders the app could open with All files access. */
data class AccessOffer(val folders: List<String>)

/**
 * Holds what the screens show. Every file write runs on one background thread, in order,
 * so the screen never waits on the storage chip and writes never overlap.
 */
class AppModel(
    private val app: CaveSurveyApp,
    private val makeCavern: () -> Cavern = { app.makeCavern() },
) {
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

    /**
     * Whether the shot list shows splay rows. Kept for every survey alike; hiding them only
     * changes the list, so shots keep saving and the plot, sketch, stats and exports still use them.
     */
    var showSplays by mutableStateOf(app.showSplays)
        private set

    fun toggleSplays() {
        showSplays = !showSplays
        app.showSplays = showSplays
    }

    /** The latest Survex run for the open survey, or null before the first one finishes. */
    var survex by mutableStateOf<SurvexResult?>(null)
        private set
    /** True while Survex is working on the latest shots. */
    var survexBusy by mutableStateOf(false)
        private set

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "survey-io") }
    /** Survex runs on its own thread, so it never holds up saving. */
    private val survexWorker = Executors.newSingleThreadExecutor { r -> Thread(r, "survex").apply { isDaemon = true } }
    private val cavern by lazy { makeCavern() }
    @Volatile private var survexTicket = 0
    private val main = Handler(Looper.getMainLooper())
    private val library get() = SurveyLibrary(app.surveyRoot, appVersion = BuildConfig.VERSION_NAME)

    /** The SD card backup. It runs on its own thread and only reads the survey folders. */
    val card: CardBackupController by lazy {
        CardBackupController(app).also { it.onTrouble = { t -> notice = t } }
    }

    private fun background(work: () -> Unit) = io.execute {
        try {
            work()
        } catch (e: Exception) {
            onMain { notice = "Could not save: ${e.message}. Nothing already saved was changed." }
        }
    }

    private fun onMain(block: () -> Unit) = main.post(block)

    fun needPermission() { screen = Screen.NeedPermission }

    /** Folders from an earlier install still closed to the app, after the person said Not now. */
    var closedFolders by mutableStateOf<List<String>>(emptyList())
        private set
    private var awaitingAccess = false

    /** What the start-up check is doing, shown under the spinner so a slow step is visible. */
    var loadingDetail by mutableStateOf<String?>(null)
        private set

    /**
     * Checks every survey folder at start-up. Any problem opens the recovery screen, and so
     * does anything going wrong in the check itself: start-up never stays on the spinner.
     * The check only reads, apart from the repairs SurveyFolder.open makes to damaged files.
     */
    fun start() {
        screen = Screen.Loading
        loadingDetail = null
        val root = app.surveyRoot
        io.execute {
            val report: Screen = try {
                checkAll(root)
            } catch (e: Throwable) {
                Screen.Recovery(RecoveryReport(null, emptyList(),
                    "The start-up check stopped with an error: ${SurveyLibrary.describe(e)}. " +
                        "Nothing was changed. Survey folders are in ${root.path}.", root))
            }
            onMain {
                loadingDetail = null
                screen = report
                card.start()
            }
        }
    }

    private fun checkAll(root: File): Screen {
        val crash = app.crashMarker.takeIf { it.exists() }?.readText()
        if (!root.exists() && !root.mkdirs()) {
            return Screen.Recovery(RecoveryReport(crash, emptyList(), "Can't create ${root.path}", root))
        }
        val entries = library.list()
        val checks = ArrayList<SurveyCheck>()
        val failed = ArrayList<String>()
        val denied = ArrayList<String>()
        for (e in entries) {
            onMain { loadingDetail = "Checking ${e.name}" }
            // Paths in error messages are long on a phone; the folder name says enough.
            fun short(reason: String) = reason.replace(e.folder.path + File.separator, "")
            val problem = e.problem
            if (e.denied) { denied += e.folder.name; continue }
            if (problem != null) { failed += "${e.folder.name}: ${short(problem)}"; continue }
            try {
                checks += library.open(e.folder).check
            } catch (ex: Exception) {
                if (SurveyLibrary.isDenied(ex)) denied += e.folder.name
                else failed += "${e.folder.name}: ${short(SurveyLibrary.describe(ex))}"
            }
        }
        val low = root.usableSpace in 0 until LOW_STORAGE_BYTES
        // On Android 11 and later an earlier install's files are refused or hidden. Folders
        // with no survey files the app can see may be such surveys, so they count too.
        val access = app.allFilesAccess()
        val closed = if (access == FileAccess.NOT_GRANTED) denied + library.otherFolders().map { it.name } else emptyList()
        if (access != FileAccess.NOT_GRANTED) {
            failed += denied.map { "$it: ${SurveyLibrary.describe(SecurityException("Permission denied"))}" }
        }
        val offer = closed.isNotEmpty() && !app.accessDeclined
        onMain {
            surveys = entries
            lowStorage = low
            closedFolders = if (offer) emptyList() else closed
        }
        val bad = checks.filter { !it.isClean }
        if (crash == null && bad.isEmpty() && failed.isEmpty() && !offer) return Screen.Surveys
        val folderError = if (failed.isEmpty()) null else buildString {
            append(plural(failed.size, "survey folder")).append(" could not be opened. ")
            append(failed.joinToString("; ")).append(". ")
            append("Their files are still in ${root.path} and have not been changed.")
        }
        return Screen.Recovery(RecoveryReport(crash, checks, folderError, root, if (offer) AccessOffer(closed) else null))
    }

    /** The app is leaving the screen: bring survey.svx up to date now rather than after the pause. */
    fun onStopped() {
        val s = survey ?: return
        background { s.flushSvx(); card.syncNow(s.folder) }
    }

    /** The person is going to Android settings to turn on All files access. */
    fun awaitAccess() { awaitingAccess = true }

    /** Back from settings: with access now on, check every folder again. */
    fun onResumed() {
        if (!awaitingAccess) return
        awaitingAccess = false
        if (app.allFilesAccess() == FileAccess.GRANTED) start()
    }

    /**
     * Not now: start fresh. The old folders stay exactly as they are; the survey list keeps
     * a reminder with a way to allow access later, and start-up doesn't ask again.
     */
    fun declineAccess(folders: List<String>) {
        app.accessDeclined = true
        closedFolders = folders
        leaveRecovery()
    }

    fun leaveRecovery() {
        app.crashMarker.delete()
        refreshList()
        screen = Screen.Surveys
    }

    fun backupAll(done: (String) -> Unit) = background {
        val readable = library.list().filter { it.problem == null }
        val made = readable.mapNotNull { runCatching { SurveyBackup.zip(it.folder) }.getOrNull() }
        val missed = readable.size - made.size
        onMain {
            done("Made ${plural(made.size, "backup zip")}, one in each survey's backups folder." +
                if (missed > 0) " ${plural(missed, "survey")} could not be zipped." else "")
        }
    }

    /** Copies a survey from the SD card into a new folder; the survey list then shows it. */
    fun restoreFromCard(dir: String, done: (String) -> Unit) = card.restore(dir) { folder, error ->
        if (folder != null) {
            refreshList()
            val archived = runCatching { cavesurvey.core.store.SurveyInfoFile(folder).read().info?.archived }.getOrNull() == true
            done("Restored. It's in your ${if (archived) "archived surveys" else "survey list"}" +
                if (folder.name != dir) " as ${folder.name}." else ".")
        } else done(error ?: "Couldn't restore $dir.")
    }

    private fun refreshList() = background {
        val entries = library.list()
        onMain { surveys = entries }
    }

    /**
     * Hides a survey from the list. Only its survey.txt changes; the SD card copy is brought up
     * to date straight away so it says archived too.
     */
    fun archiveSurvey(entry: SurveyLibrary.Entry) = setArchived(entry, true)

    fun unarchiveSurvey(entry: SurveyLibrary.Entry) = setArchived(entry, false)

    private fun setArchived(entry: SurveyLibrary.Entry, archived: Boolean) = background {
        if (survey?.folder == entry.folder) return@background
        val error = try {
            library.setArchived(entry.folder, archived)
            card.syncNow(entry.folder)
            null
        } catch (e: Exception) {
            "Couldn't ${if (archived) "archive" else "unarchive"} ${entry.name}: ${SurveyLibrary.describe(e)}."
        }
        val entries = library.list()
        onMain {
            surveys = entries
            notice = error
        }
    }

    /** Deletes an archived survey from the tablet for good. Any SD card copy is left on the card. */
    fun deleteSurvey(entry: SurveyLibrary.Entry) = background {
        if (survey?.folder == entry.folder) return@background
        val error = try {
            library.deleteArchived(entry.folder)
            null
        } catch (e: Exception) {
            "Couldn't delete ${entry.name}: ${SurveyLibrary.describe(e)}."
        }
        val entries = library.list()
        onMain {
            surveys = entries
            notice = error ?: "Deleted ${entry.name}."
        }
    }

    fun createSurvey(info: SurveyInfo) = background {
        val s = library.create(info)
        onMain { openLoaded(s) }
    }

    /** A file read for import, waiting for the person to look it over; null when none is. */
    var importing by mutableStateOf<cavesurvey.core.importer.ImportResult?>(null)
        private set
    var importBusy by mutableStateOf(false)
        private set

    /** Reads a picked file for import. Nothing is saved until [importSurveys]. */
    fun readImport(read: () -> Pair<String, ByteArray>) {
        importBusy = true
        io.execute {
            val outcome = try {
                val (name, bytes) = read()
                Result.success(cavesurvey.core.importer.SurveyImport.read(name, bytes))
            } catch (e: cavesurvey.core.importer.ImportException) {
                Result.failure(e)
            } catch (e: Exception) {
                Result.failure(Exception("Could not read that file: ${SurveyLibrary.describe(e)}"))
            }
            onMain {
                importBusy = false
                outcome.onSuccess { importing = it }.onFailure { notice = it.message }
            }
        }
    }

    fun cancelImport() { importing = null }

    /**
     * Saves each survey in the file as a new survey. Existing surveys are never changed: each
     * import gets a folder of its own. One survey opens straight away; several are listed.
     */
    fun importSurveys() {
        val r = importing ?: return
        importBusy = true
        io.execute {
            val source = cavesurvey.core.importer.SurveyImport.source(r.format)
            val made = ArrayList<File>()
            var error: String? = null
            for (s in r.surveys) {
                try {
                    made += library.importSurvey(s, source)
                } catch (e: Exception) {
                    error = "Could not save ${s.info.name}: ${SurveyLibrary.describe(e)}. Nothing already saved was changed."
                    break
                }
            }
            // Imported surveys go to the SD card backup straight away, like any other change.
            for (f in made) card.syncNow(f)
            val opened = if (made.size == 1 && error == null) runCatching { library.open(made[0]) }.getOrNull() else null
            val entries = library.list()
            onMain {
                importBusy = false
                importing = null
                surveys = entries
                notice = error ?: if (opened == null) "Imported ${plural(made.size, "survey")} from ${r.fileName}." else null
                if (opened != null) openLoaded(opened)
            }
        }
    }

    /** Saves the open survey's cave, team and sketcher. Shots and Survex are not touched. */
    fun updateDetails(info: SurveyInfo) {
        val s = survey ?: return
        background {
            s.updateInfo(info)
            onMain { if (survey === s) revision++ }
        }
    }

    fun openSurvey(entry: SurveyLibrary.Entry) = background {
        val s = try {
            library.open(entry.folder)
        } catch (e: Exception) {
            onMain { notice = "Can't open ${entry.name}: ${SurveyLibrary.describe(e)}. Its files were not changed." }
            return@background
        }
        onMain {
            if (!s.check.isClean) {
                screen = Screen.Recovery(RecoveryReport(null, listOf(s.check), null, app.surveyRoot))
            } else openLoaded(s)
        }
    }

    /** Shows an already opened survey. Used by the screen picture tests. */
    fun showSurvey(s: SurveyFolder) = openLoaded(s)

    private fun openLoaded(s: SurveyFolder) {
        // survey.svx is rewritten once after a burst of changes; shots.log still gets each at once.
        s.svxDelayMs = SVX_SAVE_PAUSE_MS
        background { s.refreshSvxIfStale() }
        survey = s
        card.watch(s.folder)
        survex = null
        revision++
        screen = Screen.Shots
        runSurvex(now = true)
    }

    private val survexTimer = Runnable { startSurvex() }

    /**
     * Asks for a Survex run on the shots as they are now. It waits [SURVEX_PAUSE_MS] after the
     * last change, so a burst of instrument shots gives one run, and it is skipped when the
     * legs Survex is given haven't changed (a comment edit or a new splay).
     */
    private fun runSurvex(now: Boolean = false) {
        val s = survey ?: return
        main.removeCallbacks(survexTimer)
        val last = survex
        if (!now && last != null && last.problem == null && last.isFor(s.info, s.shots)) {
            // The answer on screen already fits these shots; drop any run for an older state.
            survexTicket++
            survexBusy = false
            return
        }
        survexBusy = true
        survexTicket++
        if (now || SURVEX_PAUSE_MS <= 0) startSurvex() else main.postDelayed(survexTimer, SURVEX_PAUSE_MS)
    }

    /**
     * Runs cavern. Cavern works on its own copy, made from the shots in memory, so nothing it
     * does can reach the survey folder. If the shots change while it runs, the older run's
     * answer is dropped and a new run follows.
     */
    private fun startSurvex() {
        val s = survey ?: return
        val ticket = ++survexTicket
        survexBusy = true
        survexWorker.execute {
            if (ticket != survexTicket) return@execute
            val r = try {
                cavern.process(s.info, s.shots)
            } catch (e: Throwable) {
                SurvexResult.failed("", "Survex could not be run: ${e.message ?: e.javaClass.simpleName}")
            }
            onMain {
                if (survey === s && ticket == survexTicket) {
                    survex = r
                    survexBusy = false
                }
            }
        }
    }

    /** Shows a Survex result directly. Used by the screen picture tests. */
    fun showSurvex(r: SurvexResult) {
        survexTicket++
        survex = r
        survexBusy = false
    }

    fun openPlot() {
        if (survey != null) screen = Screen.Plot
    }

    fun closePlot() {
        screen = if (survey != null) Screen.Shots else Screen.Surveys
    }

    /** The open survey's sketches, one per view, opened when first shown. */
    private val sketches = HashMap<cavesurvey.core.sketch.SketchView, SketchSession>()
    var sketchView by mutableStateOf(cavesurvey.core.sketch.SketchView.PLAN)

    fun sketch(view: cavesurvey.core.sketch.SketchView): SketchSession? {
        val s = survey ?: return null
        return sketches.getOrPut(view) {
            SketchSession(s.folder, s.info.name, view, lengthUnit = s.info.lengthUnit).also { it.open(lastScrap["${s.folder.path}|${view.word}"]) }
        }
    }

    /** The scrap last drawn in each survey's plan and profile, so the sketch opens on it again. */
    private val lastScrap = HashMap<String, Int>()

    fun openSketch() {
        if (survey != null) screen = Screen.Sketch
    }

    /** Leaves the sketch screen; each open sketch writes its SVG file on its own thread. */
    fun closeSketch() {
        survey?.let { sv -> for ((v, s) in sketches) lastScrap["${sv.folder.path}|${v.word}"] = s.scrap }
        for (s in sketches.values) s.close()
        sketches.clear()
        screen = if (survey != null) Screen.Shots else Screen.Surveys
    }

    /** Where the sketch toolbar file lives: next to the survey folders. */
    val toolbarRoot: File get() = app.surveyRoot

    fun closeSurvey() {
        // Readings go into the open survey only; the instrument keeps any later ones in memory.
        instrument.disconnect()
        val s = survey
        if (s != null) background { s.flushSvx(); card.syncNow(s.folder); SurveyBackup.zip(s.folder) }
        card.watch(null)
        survey = null
        survex = null
        survexBusy = false
        survexTicket++
        main.removeCallbacks(survexTimer)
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
                runSurvex()
            }
        }
    }

    /**
     * The instrument link. Its readings are saved on the driver's thread, straight into the
     * open survey's shots.log, before anything else happens; the screen hears about it after.
     */
    val instrument: InstrumentController by lazy {
        InstrumentController(app,
            currentSurvey = { survey },
            onRecorded = { r -> onMain { liveShot(r) } },
            onNotice = { t -> onMain { notice = t } },
            offerSimulated = BuildConfig.DEBUG)
    }

    private fun liveShot(r: LiveShots.Result) {
        if (r.outcome == SaveOutcome.NOT_SAVED_YET) {
            notice = "A shot from the instrument isn't saved yet (${r.notSavedReason}). It is kept on screen and " +
                "retried; the instrument's memory still has it too."
        }
        revision++
        runSurvex()
    }

    fun edit(shotId: Long, changes: Map<String, String?>) = change { it.edit(shotId, changes) }

    /** The same change on several shots, such as new stations for every shot of a leg. */
    fun editAll(shotIds: List<Long>, changes: Map<String, String?>) = change { s ->
        shotIds.map { s.edit(it, changes) }.firstOrNull { it != null }
    }
    fun delete(shotId: Long) = change { it.delete(shotId) }

    /**
     * Sets which way [shot]'s leg runs on the extended profile, or clears it with null so the
     * leg follows the passage. Every shot of the leg gets it (a BRIC4 leg is three shots), turned
     * round for one taken from the other end, so they never disagree.
     */
    fun setExtend(shot: Shot, extend: Extend?) {
        if (!shot.isLeg) return
        val a = shot.from!!.trim()
        val b = shot.to!!.trim()
        change { folder ->
            var err: java.io.IOException? = null
            for (s in folder.shots) {
                if (s.deleted || !s.isLeg) continue
                val sf = s.from!!.trim()
                val st = s.to!!.trim()
                val value = when {
                    sf == a && st == b -> extend
                    sf == b && st == a -> extend?.reversed()
                    else -> continue
                }
                if (Extend.parse(s.extend) == value && (value != null || s.extend == null)) continue
                folder.edit(s.id, mapOf("extend" to value?.code))?.let { if (err == null) err = it }
            }
            err
        }
    }
    fun restore(shotId: Long) = change { it.restore(shotId) }

    /** Saves the passage size typed for a station. It changes no station's position, so Survex isn't rerun. */
    fun setLrud(station: String, lrud: cavesurvey.core.Lrud) {
        val s = survey ?: return
        background {
            val err = s.setLrud(station, lrud)
            onMain {
                if (err != null) notice = "Not saved yet (${err.message}). It is kept on screen and retried."
                revision++
            }
        }
    }

    fun retry() {
        val s = survey ?: return
        background {
            val left = s.retryPending()
            onMain {
                notice = if (left == 0) "Everything is saved." else "${plural(left, "change")} still not saved."
                revision++
                runSurvex()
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
                runSurvex()
            }
        }
    }

    // Statistics. The all-surveys page only reads the survey folders, never changes them.
    var allStats by mutableStateOf<List<cavesurvey.core.stats.SurveyStats>>(emptyList())
        private set
    var allStatsLoading by mutableStateOf(false)
        private set
    var allStatsUnreadable by mutableIntStateOf(0)
        private set
    @Volatile private var statsTicket = 0

    fun openSurveyStats() {
        if (survey != null) screen = Screen.SurveyStats
    }

    /**
     * Reads every survey for the totals, then runs Survex on each in turn, on the Survex
     * thread so runs never overlap, and swaps in its heights as each one finishes.
     */
    fun openAllStats() {
        val ticket = ++statsTicket
        allStats = emptyList()
        allStatsUnreadable = 0
        allStatsLoading = true
        screen = Screen.AllStats
        io.execute {
            val read = ArrayList<Pair<SurveyInfo, List<cavesurvey.core.Shot>>>()
            var bad = 0
            // Archived surveys are hidden, so they are left out of the totals too.
            for (e in runCatching { library.list() }.getOrDefault(emptyList()).filter { !it.archived }) {
                if (ticket != statsTicket) return@execute
                val got = if (e.problem == null) runCatching { cavesurvey.core.stats.SurveyStats.readFolder(e.folder) }.getOrNull() else null
                if (got == null) bad++ else read += got
            }
            val first = read.map { (info, shots) -> cavesurvey.core.stats.SurveyStats.of(info, shots) }
            onMain {
                if (ticket != statsTicket) return@onMain
                allStats = first
                allStatsUnreadable = bad
                allStatsLoading = read.isNotEmpty()
            }
            read.forEachIndexed { i, (info, shots) ->
                survexWorker.execute {
                    if (ticket != statsTicket) return@execute
                    val st = runCatching {
                        if (shots.none { it.isLeg && !it.deleted }) null
                        else cavesurvey.core.stats.SurveyStats.of(info, shots, cavern.process(info, shots))
                    }.getOrNull()
                    onMain {
                        if (ticket != statsTicket) return@onMain
                        if (st != null && i < allStats.size) allStats = allStats.toMutableList().also { it[i] = st }
                        if (i == read.size - 1) allStatsLoading = false
                    }
                }
            }
        }
    }

    fun closeStats() {
        statsTicket++
        allStatsLoading = false
        screen = if (screen == Screen.SurveyStats && survey != null) Screen.Shots else Screen.Surveys
    }

    companion object {
        const val LOW_STORAGE_BYTES = 200L * 1024 * 1024
        /** Wait this long after the last change before running Survex. 0 runs it after every save. */
        const val SURVEX_PAUSE_MS = 1500L
        /** Wait this long after the last change before rewriting survey.svx. */
        const val SVX_SAVE_PAUSE_MS = 2000L
    }
}
