package cavesurvey.app.backup

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cavesurvey.app.CaveSurveyApp
import cavesurvey.core.store.SurveyLibrary
import cavesurvey.core.backup.CardBackup
import cavesurvey.core.backup.CardFolder
import cavesurvey.core.backup.CardProblem
import cavesurvey.core.backup.CardTrouble
import java.io.File
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Keeps the SD card copy of the surveys up to date, on a thread of its own so that saving a
 * shot never waits for the card. The open survey is looked at every [TICK_MS]; only files
 * that changed are copied. Every survey is brought up to date at start-up, and the open one
 * when it is closed and when the app leaves the screen.
 *
 * It only reads the survey folders on the tablet (see [CardBackup]); a missing or full card
 * pauses the backup and nothing else.
 */
class CardBackupController(
    private val app: CaveSurveyApp,
    /** Opens the picked folder. The screen picture tests replace it. */
    private val openCard: (String) -> CardFolder = { SafCardFolder(app, Uri.parse(it)) },
) {
    enum class State { OFF, OK, MISSING, FULL, READ_ONLY, FAILED }

    data class Status(
        val state: State,
        /** The picked folder in words, e.g. "SD card › CaveSurvey". */
        val where: String? = null,
        /** False when the picked folder is on the tablet's own storage, not a card. */
        val onCard: Boolean = true,
        /** When a change was last written to the card. */
        val lastCopy: Instant? = null,
        val detail: String? = null,
    ) {
        val paused: Boolean get() = state != State.OFF && state != State.OK
    }

    var status by mutableStateOf(Status(State.OFF))
        internal set

    /** The surveys on the card, once [loadCardSurveys] has read them. */
    var cardSurveys by mutableStateOf<List<CardBackup.CardSurvey>?>(null)
        internal set

    /** Told, on the main thread, when the backup stops for a card problem. */
    var onTrouble: ((String) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "card-backup").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }
    @Volatile private var watched: File? = null
    private var ticking: ScheduledFuture<*>? = null

    // Only touched on the worker thread.
    private var tree: String? = null
    private var backup: CardBackup? = null
    private var state = State.OFF
    private var lastCopy: Instant? = null
    private var troubleTicks = 0

    private val root: File get() = app.surveyRoot

    init {
        val t = app.cardTree
        if (t != null) status = Status(State.OK, describe(t), onCard(t))
    }

    /** After the start-up check: bring every survey up to date and start watching. */
    fun start() {
        work { connect()?.let { catchUpAll(it) } }
        if (ticking == null) {
            ticking = worker.scheduleWithFixedDelay({ guarded { tick() } }, TICK_MS, TICK_MS, TimeUnit.MILLISECONDS)
        }
    }

    /** The survey now open, whose changes go to the card within [TICK_MS]; null when none is. */
    fun watch(folder: File?) { watched = folder }

    /** Copies a survey's changes now, as when it is closed or the app leaves the screen. */
    fun syncNow(folder: File) = work { connect()?.let { record(it.backup(folder)) } }

    /** The person picked a folder (already granted to the app for good). */
    fun choose(treeUri: String) = work {
        val old = app.cardTree
        if (old != null && old != treeUri) release(old)
        app.cardTree = treeUri
        state = State.OFF
        lastCopy = null
        connect()?.let { catchUpAll(it) }
    }

    fun turnOff() = work {
        app.cardTree?.let { release(it) }
        app.cardTree = null
        tree = null
        backup = null
        state = State.OFF
        lastCopy = null
        post { status = Status(State.OFF); cardSurveys = null }
    }

    /** Reads the list of surveys on the card into [cardSurveys]. */
    fun loadCardSurveys(done: (String?) -> Unit) = work {
        val b = connect()
        if (b == null) { post { done("SD card backup is off.") }; return@work }
        try {
            val list = b.list(SurveyLibrary(root).list().map { it.folder })
            post { cardSurveys = list; done(null) }
        } catch (e: Exception) {
            post { done("Can't read the SD card: ${message(CardProblem.from(e))}") }
        }
    }

    /** Copies a survey from the card into a new folder on the tablet. */
    fun restore(dir: String, done: (File?, String?) -> Unit) = work {
        val b = connect()
        if (b == null) { post { done(null, "SD card backup is off.") }; return@work }
        try {
            val folder = b.restore(dir, root)
            val list = runCatching { b.list(SurveyLibrary(root).list().map { it.folder }) }.getOrNull()
            post { if (list != null) cardSurveys = list; done(folder, null) }
        } catch (e: Exception) {
            post { done(null, "Couldn't restore $dir: ${e.message ?: e.javaClass.simpleName}. Nothing on the tablet was changed.") }
        }
    }

    private fun tick() {
        val b = connect() ?: return
        if (state == State.OK) {
            val w = watched
            if (w != null) record(b.backup(w))
            else if (++troubleTicks >= TROUBLE_EVERY) {
                // Nothing open: still notice a card taken out, so the Surveys screen says so.
                troubleTicks = 0
                val problem = runCatching { cardFolder?.problem() }.getOrElse { CardProblem.from(it) }
                if (problem != null) { b.forget(); setState(stateOf(problem), problem) }
            }
        } else if (++troubleTicks >= TROUBLE_EVERY) {
            // Paused: look for the card now and then, and catch everything up once it is back.
            troubleTicks = 0
            catchUpAll(b)
        }
    }

    private fun catchUpAll(b: CardBackup) {
        val results = b.backupAll(root)
        val failed = results.lastOrNull() as? CardBackup.Result.Failed
        when {
            failed != null -> record(failed)
            results.isNotEmpty() -> results.forEach { record(it) }
            else -> {
                val problem = runCatching { cardFolder?.problem() }.getOrElse { CardProblem.from(it) }
                if (problem == null) setState(State.OK, null) else setState(stateOf(problem), problem)
            }
        }
    }

    private var cardFolder: CardFolder? = null

    /** The backup for the picked folder, or null when backups are off. */
    private fun connect(): CardBackup? {
        val t = app.cardTree ?: return null
        if (t != tree || backup == null) {
            val card = try {
                openCard(t)
            } catch (e: Exception) {
                setState(State.FAILED, CardProblem(CardTrouble.FAILED, e.message ?: "the picked folder can't be opened"))
                return null
            }
            tree = t
            cardFolder = card
            backup = CardBackup(card)
        }
        return backup
    }

    private fun record(r: CardBackup.Result) {
        when (r) {
            is CardBackup.Result.Done -> {
                if (r.files > 0) lastCopy = Instant.now()
                setState(State.OK, null)
            }
            is CardBackup.Result.Failed -> setState(stateOf(r.problem), r.problem)
        }
    }

    private fun setState(s: State, problem: CardProblem?) {
        val before = state
        state = s
        if (s != State.OK) troubleTicks = 0
        val t = app.cardTree
        val st = Status(s, t?.let { describe(it) }, t?.let { onCard(it) } ?: true, lastCopy, problem?.let { message(it) })
        post {
            status = st
            if (before == State.OK && s != State.OK && problem != null) onTrouble?.invoke(troubleText(s, problem))
        }
    }

    private fun stateOf(p: CardProblem) = when (p.trouble) {
        CardTrouble.MISSING -> State.MISSING
        CardTrouble.FULL -> State.FULL
        CardTrouble.READ_ONLY -> State.READ_ONLY
        CardTrouble.FAILED -> State.FAILED
    }

    private fun message(p: CardProblem) = when (p.trouble) {
        CardTrouble.MISSING -> "the SD card can't be found"
        CardTrouble.FULL -> "the SD card is full"
        CardTrouble.READ_ONLY -> "Android won't let the app write there"
        CardTrouble.FAILED -> p.detail
    }

    private fun troubleText(s: State, p: CardProblem) = when (s) {
        State.MISSING -> "The SD card can't be found, so the backup is paused. Your surveys are still saved on the tablet."
        State.FULL -> "The SD card is full, so the backup is paused. The last copy on the card is kept, and your surveys are still saved on the tablet."
        State.READ_ONLY -> "Android won't let the app write to the SD card, so the backup is paused. Pick the card again under SD card on the Surveys screen."
        else -> "The SD card backup couldn't copy (${p.detail}). It tries again shortly; your surveys are still saved on the tablet."
    }

    private fun release(t: String) {
        runCatching {
            app.contentResolver.releasePersistableUriPermission(Uri.parse(t),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
    }

    private fun describe(t: String) = runCatching { SafCardFolder.describe(app, Uri.parse(t)) }.getOrDefault("the picked folder")
    private fun onCard(t: String) = runCatching { SafCardFolder.isOnCard(Uri.parse(t)) }.getOrDefault(true)

    private fun work(block: () -> Unit) { worker.execute { guarded(block) } }

    /** Nothing the card does may stop the worker or reach the rest of the app. */
    private fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            setState(State.FAILED, CardProblem(CardTrouble.FAILED, e.message ?: e.javaClass.simpleName))
        }
    }

    private fun post(block: () -> Unit) { main.post(block) }

    companion object {
        /** How often the open survey is looked at for changes to copy. */
        const val TICK_MS = 5_000L
        /** While paused, look for the card every this many ticks. */
        const val TROUBLE_EVERY = 6
    }
}
