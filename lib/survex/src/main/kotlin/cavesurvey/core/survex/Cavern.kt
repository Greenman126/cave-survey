package cavesurvey.core.survex

import cavesurvey.core.Shot
import cavesurvey.core.SurveyInfo
import cavesurvey.core.formats.SvxOutput
import cavesurvey.core.formats.SvxWriter
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Runs Survex's cavern on the shots, as a separate program, and reads back what it found.
 *
 * Cavern never sees the survey folder. Each run writes a fresh .svx, made from the shots in
 * memory, into its own empty folder under [workRoot], runs there, and the folder is deleted
 * afterwards. If cavern fails, hangs or crashes, only that run is lost: the app carries on and
 * shows what went wrong, and the survey's files are untouched.
 *
 * [executable] is the cavern program. [messageDir] holds Survex's en.msg.
 */
class Cavern(
    val executable: File,
    val messageDir: File,
    val workRoot: File,
    private val timeoutMillis: Long = 60_000,
    private val appVersion: String = "dev",
    /**
     * True: cavern gets legs only (see [SvxWriter.build]), so comment and splay edits need no
     * new run. False gives cavern the same text as survey.svx, as the first version did.
     */
    val legsOnly: Boolean = true,
) {
    companion object {
        const val SVX = "survey.svx"
        private const val MAX_OUTPUT = 256 * 1024
        private const val MAX_3D = 64L * 1024 * 1024
        private const val RUN_PREFIX = "run-"
        /** Makes each run folder name its own, even for runs started in the same nanosecond. */
        private val RUNS = java.util.concurrent.atomic.AtomicLong()
    }

    /** Why cavern can't run here, or null if it should. */
    fun unavailableReason(): String? = when {
        !executable.isFile -> "Survex's cavern is not included for this device's processor."
        !executable.canExecute() -> "Survex's cavern is here but Android won't let it run."
        !File(messageDir, "en.msg").isFile -> "Survex's message file is missing."
        else -> null
    }

    /** The .svx text cavern would be given for these shots; equal text means an equal answer. */
    fun input(info: SurveyInfo, shots: List<Shot>): String? =
        runCatching { SvxWriter.build(info, shots, appVersion, legsOnly).text }.getOrNull()

    fun process(info: SurveyInfo, shots: List<Shot>): SurvexResult {
        val svx = try {
            SvxWriter.build(info, shots, appVersion, legsOnly)
        } catch (e: Exception) {
            return SurvexResult.failed("", "The shots could not be written for Survex: ${e.message}")
        }
        unavailableReason()?.let { return SurvexResult.unavailable(svx.text, it) }
        val started = System.nanoTime()
        cleanLeftovers()
        val work = File(workRoot, RUN_PREFIX + System.nanoTime() + "-" + RUNS.incrementAndGet())
        try {
            if (!work.mkdirs()) throw IOException("can't make ${work.path}")
            File(work, SVX).writeText(svx.text)
            val pb = ProcessBuilder(executable.path, SVX).directory(work).redirectErrorStream(true)
            pb.environment().apply {
                // The rest of the app's environment is kept: Android's loader expects it.
                put("SURVEXLIB", messageDir.path)
                put("SURVEXLANG", "en")
                put("LANG", "C")
                put("LC_ALL", "C")
                put("HOME", work.path)
            }
            val proc = pb.start()
            proc.outputStream.close()
            val output = StringBuilder()
            val reader = Thread({
                try {
                    proc.inputStream.bufferedReader(Charsets.UTF_8).use { r ->
                        val buf = CharArray(4096)
                        while (true) {
                            val n = r.read(buf)
                            if (n < 0) break
                            synchronized(output) { if (output.length < MAX_OUTPUT) output.append(buf, 0, n) }
                        }
                    }
                } catch (_: IOException) {
                }
            }, "cavern-output")
            reader.isDaemon = true
            reader.start()
            val finished = proc.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                proc.waitFor(5, TimeUnit.SECONDS)
            }
            reader.join(2000)
            val log = synchronized(output) { output.toString() }
            val exit = if (finished) proc.exitValue() else null
            val file3d = File(work, "survey.3d")
            val errFile = File(work, "survey.err")
            val img = if (finished && file3d.isFile && file3d.length() in 1..MAX_3D) {
                try { Img3d.read(file3d.readBytes()) } catch (e: IOException) { null }
            } else null
            val traverses = if (img != null && errFile.isFile && errFile.length() < MAX_OUTPUT) {
                CavernReport.errFile(errFile.readText())
            } else emptyList()
            return SurvexResult.from(svx, log, exit, !finished, img, traverses,
                (System.nanoTime() - started) / 1_000_000, legsOnly)
        } catch (e: Exception) {
            return SurvexResult.failed(svx.text, "Survex could not be run: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            deleteRun(work)
        }
    }

    /**
     * Removes run folders left by a run that was cut short, such as by the app being closed.
     * Only old ones: another run may be going on in the same folder (a second thread, or a
     * second Cavern on the same work folder), and its files must not vanish under it.
     */
    private fun cleanLeftovers() {
        val before = System.currentTimeMillis() - maxOf(2 * timeoutMillis, 120_000L)
        workRoot.listFiles()?.filter { it.name.startsWith(RUN_PREFIX) && it.lastModified() < before }?.forEach { deleteRun(it) }
    }

    private fun deleteRun(dir: File) {
        // Only ever deletes run folders inside workRoot, and never follows links out of them.
        if (dir.parentFile?.canonicalFile != workRoot.canonicalFile || !dir.name.startsWith(RUN_PREFIX)) return
        dir.listFiles()?.forEach { it.delete() }
        dir.delete()
    }
}

/** A loop's closure, with station names as typed in the app. */
data class LoopClosure(
    val stations: List<String>,
    val length: Double,
    val legs: Int,
    /** How far cavern had to move the end to close it, in metres. */
    val moved: Double,
    val percent: Double?,
    /** The miss compared with what the instruments' usual errors would explain; about 1 is normal. */
    val e: Double?,
)

/** A cavern message, tied back to the shot on its line when there is one. */
data class SurvexMessage(val level: CavernMessage.Level, val text: String, val line: Int?, val shotId: Long?)

/** What one cavern run found. Made only from that run's own copy; never from the survey folder. */
data class SurvexResult(
    /** The .svx text this run was made from, so a result is only used for the shots it matches. */
    val svxText: String,
    /** True when cavern produced positions. */
    val processed: Boolean,
    /** Set when cavern couldn't run at all, in plain words. */
    val problem: String?,
    val stations: Map<String, Img3d.Point>,
    /** The station cavern fixed at (0, 0, 0), as typed in the app. */
    val fixedStation: String?,
    val loops: List<LoopClosure>,
    val messages: List<SurvexMessage>,
    /** Cavern's closing figures, e.g. "Survey contains 5 survey stations, joined by 5 legs." */
    val summary: List<String>,
    val log: String,
    val exitCode: Int?,
    val timedOut: Boolean,
    val millis: Long,
    /** Whether cavern was given legs only; see [Cavern.legsOnly]. */
    val legsOnly: Boolean,
) {
    val errors get() = messages.filter { it.level == CavernMessage.Level.ERROR }
    val warnings get() = messages.filter { it.level == CavernMessage.Level.WARNING }
    val available get() = problem == null || processed

    /**
     * True if this run was made from exactly these shots and survey settings, so its
     * positions and messages still apply. The app version in the .svx header is ignored.
     */
    fun isFor(info: SurveyInfo, shots: List<Shot>): Boolean {
        val now = runCatching { SvxWriter.build(info, shots, legsOnly = legsOnly).text }.getOrNull() ?: return false
        return dataOf(now) == dataOf(svxText)
    }

    private fun dataOf(svx: String) = svx.lineSequence().filterNot { it.startsWith("; Written by Cave Survey") }.joinToString("\n")

    companion object {
        fun unavailable(svx: String, why: String) =
            SurvexResult(svx, false, why, emptyMap(), null, emptyList(), emptyList(), emptyList(), "", null, false, 0, true)

        fun failed(svx: String, why: String) = unavailable(svx, why)

        private val summaryStarts = listOf(
            "Survey contains", "There is", "There are", "Survey has", "Total length", "Total plan length",
            "Total vertical length", "Vertical range", "North-South range", "East-West range",
        )

        internal fun from(
            svx: SvxOutput, log: String, exit: Int?, timedOut: Boolean, img: Img3d?,
            traverses: List<ErrTraverse>, millis: Long, legsOnly: Boolean = false,
        ): SurvexResult {
            val prefix = svx.block + (img?.separator ?: '.')
            fun appName(label: String): String? {
                if (!label.startsWith(prefix)) return null
                return svx.stationNames[label.substring(prefix.length)]
            }
            // Cavern names stations as "Block.name"; show them as typed in the app.
            val labelPattern = Regex(Regex.escape(prefix) + "([A-Za-z0-9_\\-]+)")
            fun plain(text: String) = labelPattern.replace(text) { mr ->
                svx.stationNames[mr.groupValues[1]] ?: mr.groupValues[1]
            }
            val messages = CavernReport.messages(log, Cavern.SVX).map { m ->
                SurvexMessage(m.level, plain(m.text), m.line, m.line?.let { svx.shotLines[it] })
            }
            val stations = LinkedHashMap<String, Img3d.Point>()
            var fixed: String? = null
            for (st in img?.stations.orEmpty()) {
                if (st.isAnonymous) continue
                val name = appName(st.label) ?: continue
                stations[name] = st.at
                if (st.isFixed && fixed == null) fixed = name
            }
            // With no *fix, cavern fixes the first station at (0, 0, 0) and says which.
            Regex("""I've fixed (\S+) at""").find(log)?.groupValues?.get(1)?.let { appName(it) }?.let { fixed = it }
            val loops = traverses.map { t ->
                LoopClosure(t.stations.map { appName(it) ?: it.removePrefix(prefix) }, t.length, t.legs, t.moved, t.percent, t.e)
            }
            // Cavern gives each range twice, with and without splay ends; keep the stations-only one.
            val summary = log.lines().map { it.trim() }
                .filter { l -> summaryStarts.any { l.startsWith(it) } && "anonymous station" !in l }
                .map { plain(it) }
            val problem = when {
                timedOut -> "Survex took too long and was stopped."
                img == null && exit == 0 -> "Survex finished but its results could not be read."
                img == null && messages.none { it.level == CavernMessage.Level.ERROR } ->
                    "Survex stopped without results" + (exit?.let { " (exit code $it)" } ?: "") + "."
                else -> null
            }
            return SurvexResult(svx.text, img != null, problem, stations, fixed, loops, messages, summary,
                log, exit, timedOut, millis, legsOnly)
        }
    }
}
