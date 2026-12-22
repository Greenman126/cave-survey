package cavesurvey.core.store

import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import cavesurvey.core.LogEntry
import cavesurvey.core.Lrud
import cavesurvey.core.ReplayWarning
import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotKind
import cavesurvey.core.ShotReducer
import cavesurvey.core.SurveyInfo
import cavesurvey.core.durable.Durable
import cavesurvey.core.formats.SvxWriter

/** What opening a survey found. Anything listed in [problems] sends the app to the recovery screen. */
data class SurveyCheck(
    val folder: File,
    val shotsRead: Int,
    val damagedLines: List<DamagedLine>,
    val endedMidLine: Boolean,
    val infoProblem: String?,
    val infoRestoredFrom: File?,
    val leftoverTempFiles: List<String>,
    val replayWarnings: List<ReplayWarning>,
) {
    val problems: List<String>
        get() = buildList {
            if (infoProblem != null) {
                add(if (infoRestoredFrom != null) "$infoProblem; restored from backup ${infoRestoredFrom.name}"
                    else "$infoProblem; no good backup, a new one was made from the folder name")
            }
            for (d in damagedLines) add("shots.log line ${d.lineNumber} is damaged (${d.reason}) and was skipped")
            if (endedMidLine) add("shots.log ended part-way through a line, as after a power cut")
        }

    val isClean: Boolean get() = problems.isEmpty()
}

sealed class RecordResult {
    /** Saved and synced: safe to tell the instrument it arrived. */
    data class Saved(val shot: Shot) : RecordResult()
    /** The instrument sent this reading before; it was not stored again. Safe to acknowledge. */
    data class Duplicate(val key: String) : RecordResult()
    /** Could not be saved; held in memory and retried. Do not acknowledge to the instrument. */
    data class Pending(val shot: Shot, val error: IOException) : RecordResult()
}

/**
 * One survey's folder, the real record of the survey:
 *
 *     survey.txt    name, date, team, units, declination (replaced whole on change)
 *     shots.log     every reading, edit and delete, appended and synced line by line
 *     survey.svx    the current shots as Survex data (replaced whole after changes; see [svxDelayMs])
 *     backups/      older copies of survey.txt and survey.svx, and zips of the folder
 *
 * All changes go through this class, which keeps the rules: save before acknowledging, never
 * change or erase in place, and write whole files by temporary copy and rename.
 */
class SurveyFolder private constructor(
    val folder: File,
    private val clock: Clock,
    private val appVersion: String,
) {
    companion object {
        const val LOG = "shots.log"
        const val SVX = "survey.svx"
        const val BACKUPS = "backups"

        /** Creates a new survey folder. Fails if the folder already holds a survey. */
        fun create(folder: File, info: SurveyInfo, clock: Clock = Clock.systemUTC(), appVersion: String = "dev"): SurveyFolder {
            if (File(folder, LOG).exists() || File(folder, SurveyInfoFile.NAME).exists()) {
                throw IOException("${folder.name} already holds a survey")
            }
            folder.mkdirs()
            File(folder, BACKUPS).mkdirs()
            SurveyInfoFile(folder).write(info)
            ShotLog(File(folder, LOG)).create()
            return open(folder, clock, appVersion)
        }

        /**
         * Opens a survey, checking and repairing what it safely can: leftover temporary files
         * are removed, a damaged survey.txt is restored from its newest good backup, and
         * damaged log lines are skipped (never deleted). Read [check] to see what was found.
         */
        fun open(folder: File, clock: Clock = Clock.systemUTC(), appVersion: String = "dev"): SurveyFolder {
            val s = SurveyFolder(folder, clock, appVersion)
            s.load()
            return s
        }

        /** One background thread rewrites survey.svx for every open survey when its pause runs out. */
        private val svxScheduler: ScheduledExecutorService by lazy {
            Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "survey-svx").apply { isDaemon = true } }
        }

        /** However often shots keep coming, survey.svx is never more than this far behind. */
        const val SVX_LONGEST_WAIT_MS = 10_000L

        fun isSurvey(folder: File) = File(folder, LOG).exists() || File(folder, SurveyInfoFile.NAME).exists()
    }

    private val log = ShotLog(File(folder, LOG))
    private val infoFile = SurveyInfoFile(folder)
    private val entries = ArrayList<LogEntry>()
    private val pending = ArrayList<LogEntry>()
    private var nextSeq = 1L
    private var dedupe = HashSet<String>()
    private var reduced: ShotReducer.Result = ShotReducer.Result(emptyList(), emptyList(), emptySet())

    /**
     * How long to wait after a change before rewriting survey.svx. 0 (the default) rewrites it
     * on every change. shots.log is synced on every change either way: only the readable copy
     * waits, so a burst of instrument readings (a BRIC4 leg is three readings and two edits)
     * gives one rewrite instead of five. It is never more than [SVX_LONGEST_WAIT_MS] behind,
     * [flushSvx] writes it at once, and [refreshSvxIfStale] catches up a copy left behind when
     * the app was stopped during a pause.
     */
    @Volatile var svxDelayMs: Long = 0
    private var svxDirtySince: Long? = null
    private var svxTimer: ScheduledFuture<*>? = null

    lateinit var info: SurveyInfo
        private set
    lateinit var check: SurveyCheck
        private set

    val shots: List<Shot> @Synchronized get() = reduced.shots
    /** Passage sizes typed in, by station; sides not typed are null. */
    val typedLruds: Map<String, Lrud> @Synchronized get() = reduced.lruds
    val pendingCount: Int @Synchronized get() = pending.size

    private fun load() {
        val leftovers = removeLeftoverTempFiles()
        val loaded = infoFile.read()
        info = loaded.info ?: SurveyInfo(name = folder.name)
        if (loaded.problem != null) {
            // Put a good survey.txt back. The damaged one, if any, goes to backups first.
            infoFile.write(info)
        }
        if (!log.exists()) log.create()
        val read = log.read()
        entries.clear()
        entries.addAll(read.entries)
        // Never reuse a number, even one that may belong to a damaged line.
        nextSeq = maxOf(read.maxSeq, read.lineCount.toLong()) + 1
        recompute()
        check = SurveyCheck(
            folder = folder,
            shotsRead = read.entries.count { it is LogEntry.Reading },
            damagedLines = read.damaged,
            endedMidLine = read.endsMidLine,
            infoProblem = loaded.problem,
            infoRestoredFrom = loaded.fromBackup,
            leftoverTempFiles = leftovers,
            replayWarnings = reduced.warnings,
        )
    }

    private fun removeLeftoverTempFiles(): List<String> {
        val removed = ArrayList<String>()
        for (dir in listOf(folder, File(folder, BACKUPS))) {
            for (f in dir.listFiles() ?: emptyArray()) {
                if (f.isFile && Durable.TMP_MARK in f.name) {
                    if (f.delete()) removed += f.name
                }
            }
        }
        return removed
    }

    private fun recompute() {
        val pendingSeqs = pending.map { it.seq }.toSet()
        reduced = ShotReducer.reduce(entries + pending, pendingSeqs)
        dedupe = HashSet(reduced.dedupeKeys)
    }

    /**
     * Stores a reading. Returns only once it is synced to disk, so the caller can then tell
     * the instrument it arrived. A reading the instrument already sent is not stored twice.
     */
    @Synchronized
    fun record(
        kind: ShotKind, distance: Double, azimuth: Double, clino: Double,
        from: String? = null, to: String? = null,
        source: String? = null, index: Long? = null,
        roll: Double? = null, dip: Double? = null, comment: String? = null, raw: String? = null,
    ): RecordResult {
        val key = if (source != null && index != null) "$source#$index" else null
        if (key != null && key in dedupe) return RecordResult.Duplicate(key)
        val e = LogEntry.Reading(nextSeq++, now(), kind, distance, azimuth, clino,
            from = from?.trim()?.ifEmpty { null }, to = to?.trim()?.ifEmpty { null },
            source = source, index = index, roll = roll, dip = dip,
            comment = comment?.ifBlank { null }, raw = raw)
        val err = appendOrHold(e)
        val shot = reduced.shots.last { it.id == e.seq }
        return if (err == null) RecordResult.Saved(shot) else RecordResult.Pending(shot, err)
    }

    @Synchronized
    fun edit(shotId: Long, changes: Map<String, String?>): IOException? {
        require(reduced.shots.any { it.id == shotId }) { "no shot $shotId" }
        return appendOrHold(LogEntry.Edit(nextSeq++, now(), shotId, changes))
    }

    @Synchronized
    fun delete(shotId: Long): IOException? = appendOrHold(LogEntry.Delete(nextSeq++, now(), shotId))

    /**
     * Stores the passage size typed for [station]. Sides left null are worked out from the
     * splays; all four null puts the station back to splays alone.
     */
    @Synchronized
    fun setLrud(station: String, lrud: Lrud): IOException? {
        val st = station.trim()
        require(st.isNotEmpty()) { "no station" }
        require(lrud.sides.all { it == null || (it.isFinite() && it >= 0) }) { "bad LRUD" }
        // Compare as it would be saved (to 4 places), so typing the same size again adds nothing.
        val asSaved = (asSaved(LogEntry.StationLrud(nextSeq, now(), st, lrud)) as LogEntry.StationLrud).lrud
        if ((reduced.lruds[st] ?: Lrud.NONE) == asSaved) return null
        return appendOrHold(LogEntry.StationLrud(nextSeq++, now(), st, lrud))
    }

    @Synchronized
    fun restore(shotId: Long): IOException? = appendOrHold(LogEntry.Restore(nextSeq++, now(), shotId))

    /**
     * Adds a whole imported survey's shots at once: a reading for each, and an edit after it
     * for flags or extend, with one sync at the end. Only for a new folder that nobody else is
     * using yet, which [SurveyLibrary.importSurvey] makes and renames into place afterwards.
     */
    @Synchronized
    fun appendImported(shots: List<cavesurvey.core.importer.ImportedShot>, source: String) {
        check(pending.isEmpty() && reduced.shots.isEmpty()) { "imports go into a new, empty survey" }
        val made = ArrayList<LogEntry>()
        val time = now()
        for (s in shots) {
            val r = asSaved(LogEntry.Reading(nextSeq++, time, ShotKind.MANUAL, s.distance, s.azimuth, s.clino,
                from = s.from?.trim()?.ifEmpty { null }, to = s.to?.trim()?.ifEmpty { null },
                source = source, comment = s.comment?.ifBlank { null })) as LogEntry.Reading
            made += r
            val changes = LinkedHashMap<String, String?>()
            if (s.flags.isNotEmpty()) changes["flags"] = ShotFlag.format(s.flags)
            s.extend?.let { changes["extend"] = it }
            if (changes.isNotEmpty()) made += LogEntry.Edit(nextSeq++, time, r.seq, changes)
        }
        log.appendAll(made)
        entries += made
        recompute()
        writeSvx()
    }

    /** Tries again to save entries that could not be saved. Returns how many are still waiting. */
    @Synchronized
    fun retryPending(): Int {
        while (pending.isNotEmpty()) {
            val e = pending.first()
            try {
                log.append(e)
            } catch (_: IOException) {
                break
            }
            pending.removeAt(0)
            entries += e
        }
        recompute()
        if (pending.isEmpty()) svxChanged()
        return pending.size
    }

    @Synchronized
    fun updateInfo(newInfo: SurveyInfo) {
        infoFile.write(newInfo)
        // Hold what the file now says (the declination to the places it keeps), as a reopen would.
        info = SurveyInfo.parse(newInfo.toText().toByteArray(Charsets.UTF_8)) ?: newInfo
        writeSvxQuietly()
    }

    /** Writes survey.svx now. Failures never touch the log. */
    @Synchronized
    fun writeSvx() {
        cancelSvxTimer()
        val text = SvxWriter.write(info, reduced.shots, appVersion)
        // The .svx is worked out from shots.log, so it needs no backups of its own.
        Durable.replace(File(folder, SVX), text.toByteArray(Charsets.UTF_8))
    }

    private fun writeSvxQuietly() {
        try { writeSvx() } catch (_: IOException) { }
    }

    /** A change reached shots.log: rewrite survey.svx now, or once the pause runs out. */
    private fun svxChanged() {
        val delay = svxDelayMs
        if (delay <= 0) { writeSvxQuietly(); return }
        val now = System.nanoTime()
        val since = svxDirtySince ?: now.also { svxDirtySince = it }
        val leftOfLongest = SVX_LONGEST_WAIT_MS - (now - since) / 1_000_000
        svxTimer?.cancel(false)
        svxTimer = svxScheduler.schedule({ flushSvx() }, minOf(delay, maxOf(0, leftOfLongest)), TimeUnit.MILLISECONDS)
    }

    private fun cancelSvxTimer() {
        svxTimer?.cancel(false)
        svxTimer = null
        svxDirtySince = null
    }

    /** Writes survey.svx now if a change is waiting for it. Returns true if it wrote. */
    @Synchronized
    fun flushSvx(): Boolean {
        if (svxDirtySince == null) return false
        writeSvxQuietly()
        return true
    }

    /**
     * Rewrites survey.svx if it doesn't match shots.log, as when the app was stopped during
     * the pause before a rewrite. Reads only, unless the copy is out of date.
     */
    @Synchronized
    fun refreshSvxIfStale(): Boolean {
        if (pending.isNotEmpty()) return false
        val want = SvxWriter.write(info, reduced.shots, appVersion)
        val file = File(folder, SVX)
        val have = try { if (file.exists()) file.readText(Charsets.UTF_8) else null } catch (_: IOException) { null }
        if (have == want) return false
        writeSvxQuietly()
        return true
    }

    /**
     * The entry exactly as reading its line back gives it: numbers to the places the log keeps.
     * What the app holds in memory is always what a reopen would give, so nothing (the shot
     * list, survey.svx, Survex, stats) changes by a rounding step when the survey is reopened.
     */
    private fun asSaved(e: LogEntry): LogEntry = LogEntry.parse(e.body())

    private fun appendOrHold(entry: LogEntry): IOException? {
        val e = asSaved(entry)
        // Entries must reach the log in order, so a new one waits behind any that failed.
        if (pending.isNotEmpty()) retryPending()
        val err: IOException? = if (pending.isEmpty()) {
            try { log.append(e); entries += e; null } catch (ex: IOException) { pending += e; ex }
        } else {
            pending += e
            IOException("earlier entries are still waiting to be saved")
        }
        recompute()
        if (err == null) svxChanged()
        return err
    }

    private fun now(): Instant = clock.instant()
}
