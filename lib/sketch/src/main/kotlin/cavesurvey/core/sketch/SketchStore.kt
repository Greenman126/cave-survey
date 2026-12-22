package cavesurvey.core.sketch

import cavesurvey.core.durable.Durable
import cavesurvey.core.FormatException
import cavesurvey.core.LineCodec
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant

/** One change to a sketch. Undo, redo, the stroke log and replay all use the same list. */
sealed class SketchOp {
    data class Add(val item: SketchItem) : SketchOp()
    data class Remove(val id: Long) : SketchOp()
    data class Replace(val item: SketchItem) : SketchOp()
}

/**
 * One sketch's files and its undo list, kept safe the same way as the shots:
 *
 * - `sketches/plan-1.log`: every change, appended and synced before it counts (one line each,
 *   with a checksum; a damaged line is skipped, the rest read normally).
 * - `sketches/plan-1.svg`: the whole sketch, rewritten atomically every [SNAPSHOT_EVERY]
 *   changes and on close, with the last 20 copies in the survey's backups folder.
 *
 * Opening reads the SVG and replays the log entries made after it. If the SVG is damaged the
 * newest good backup is used instead; the log keeps the entries since the snapshot before the
 * newest, so nothing written since that backup is lost either.
 *
 * Not thread safe: the app calls it from its one storage thread.
 */
class SketchStore private constructor(
    val surveyFolder: File,
    val view: SketchView,
    private val clock: Clock,
    /** Which scrap of the view: 1, 2, 3... Scrap 1 is plan-1 (or profile-1). */
    val scrap: Int = 1,
) {
    companion object {
        /** The survey folder's backups folder name; the survey store (SurveyFolder.BACKUPS) uses the same one. */
        const val BACKUPS_DIR = "backups"
        const val DIR = "sketches"
        const val SNAPSHOT_EVERY = 50
        const val KEEP_BACKUPS = 20
        const val HEADER = "# cave-survey sketch log v1"
        private const val UNDO_LIMIT = 200

        fun open(surveyFolder: File, view: SketchView, clock: Clock = Clock.systemUTC(), scrap: Int = 1): SketchStore =
            SketchStore(surveyFolder, view, clock, scrap).also { it.load(readOnly = false) }

        private val REMOVE_ID = Regex("\\bid=(\\d+)")
        private val SCRAP_FILE = Regex("""^(plan|profile|projected)-(\d{1,6})\.(svg|log)$""")

        /**
         * The scraps of [view] that have files and are not deleted, in order (1, 2, 5...).
         * Empty when nothing has been drawn in the view. Reads only the folder listing and
         * the scrap list ([ScrapIndex]); creates nothing.
         */
        fun scraps(surveyFolder: File, view: SketchView, index: ScrapIndex = ScrapIndex.load(surveyFolder)): List<Int> =
            withFiles(surveyFolder, view).filterNot { index.isDeleted(view, it) }

        /** Every scrap of [view] that has files, deleted ones too. */
        fun withFiles(surveyFolder: File, view: SketchView): List<Int> =
            (File(surveyFolder, DIR).list() ?: emptyArray()).mapNotNull { name ->
                SCRAP_FILE.matchEntire(name)?.takeIf { it.groupValues[1] == view.word }?.groupValues?.get(2)?.toIntOrNull()
            }.filter { it >= 1 }.distinct().sorted()

        /** The number for a new scrap of [view]: never one that has files or is named or deleted. */
        fun nextScrap(surveyFolder: File, view: SketchView, alsoTaken: Collection<Int> = emptyList()): Int =
            Scraps.next(withFiles(surveyFolder, view) + ScrapIndex.load(surveyFolder).numbers(view) + alsoTaken)

        /**
         * The sketch's items as saved, for export: reads the SVG and replays the log without
         * changing, creating or tidying any file, so it is safe while the sketch screen is
         * still writing its last snapshot. Null when the view has never been drawn on.
         */
        fun read(surveyFolder: File, view: SketchView, scrap: Int = 1): List<SketchItem>? {
            val s = SketchStore(surveyFolder, view, Clock.systemUTC(), scrap)
            if (!s.svgFile.exists() && !s.logFile.exists()) return null
            s.load(readOnly = true)
            return s.all
        }
    }

    val dir = File(surveyFolder, DIR)
    val svgFile = File(dir, "${view.fileBase(scrap)}.svg")
    val logFile = File(dir, "${view.fileBase(scrap)}.log")
    // The survey folder's backups folder, the same one the survey store keeps (SurveyFolder.BACKUPS).
    private val backups = File(surveyFolder, BACKUPS_DIR)

    private val items = LinkedHashMap<Long, SketchItem>()
    /** Things the person should know about the files, in plain words. */
    val warnings = ArrayList<String>()
    private var nextSeq = 1L
    private var nextId = 1L
    private var snapshotSeq = 0L
    private var previousSnapshotSeq = 0L
    private var sinceSnapshot = 0
    /** Log lines not yet on disk because a write failed; retried before the next change. */
    private val pending = ArrayList<String>()
    private val undo = ArrayDeque<List<SketchOp>>()
    private val redo = ArrayDeque<List<SketchOp>>()

    val all: List<SketchItem> get() = items.values.toList()
    fun item(id: Long) = items[id]
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()
    val unsaved get() = pending.size
    fun newId(): Long = nextId++

    private fun load(readOnly: Boolean) {
        if (!readOnly) {
            dir.mkdirs()
            for (f in dir.listFiles() ?: emptyArray()) if (Durable.TMP_MARK in f.name) f.delete()
            // A backup copy cut short by a kill leaves its half-written file in the backups folder.
            for (f in backups.listFiles() ?: emptyArray()) {
                if (f.name.startsWith("${svgFile.name}.") && Durable.TMP_MARK in f.name) f.delete()
            }
        }
        var read: SketchSvg.Read? = null
        if (svgFile.exists()) {
            read = try {
                SketchSvg.read(svgFile.readText(Charsets.UTF_8))
            } catch (e: Exception) {
                warnings += "${svgFile.name} could not be read (${e.message}); the newest good backup was used."
                newestGoodBackup()
            }
        }
        if (read != null) {
            for (it in read.items) items[it.id] = it
            snapshotSeq = read.seq
            nextId = read.nextId
            nextSeq = read.seq + 1
        }
        if (logFile.exists()) {
            val lines = logFile.readBytes().let { splitLines(it) }
            for ((no, raw) in lines.withIndex()) {
                if (raw.isEmpty() || raw[0] == '#'.code.toByte()) continue
                val body = LineCodec.unseal(raw)
                if (body == null) {
                    // A line cut short by a crash at the very end is expected; anything else is reported.
                    if (no != lines.lastIndex) warnings += "${logFile.name} line ${no + 1} is damaged and was skipped."
                    continue
                }
                try {
                    val (seq, op) = parseLine(body)
                    if (seq >= nextSeq) nextSeq = seq + 1
                    if (seq <= snapshotSeq) continue
                    apply(op)
                    sinceSnapshot++
                } catch (e: FormatException) {
                    warnings += "${logFile.name} line ${no + 1} could not be read (${e.message}) and was skipped."
                }
            }
        }
        nextId = maxOf(nextId, (items.keys.maxOrNull() ?: 0) + 1)
    }

    private fun newestGoodBackup(): SketchSvg.Read? {
        for (f in Durable.backupsOf(svgFile.name, backups).asReversed()) {
            try { return SketchSvg.read(f.readText(Charsets.UTF_8)) } catch (_: Exception) {}
        }
        return null
    }

    private fun splitLines(bytes: ByteArray): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        var start = 0
        for (i in bytes.indices) if (bytes[i] == '\n'.code.toByte()) { out += bytes.copyOfRange(start, i); start = i + 1 }
        if (start < bytes.size) out += bytes.copyOfRange(start, bytes.size)
        return out
    }

    private fun parseLine(body: String): Pair<Long, SketchOp> {
        val sp1 = body.indexOf(' ')
        val sp2 = body.indexOf(' ', sp1 + 1)
        val sp3 = body.indexOf(' ', sp2 + 1).let { if (it < 0) body.length else it }
        if (sp1 <= 0 || sp2 <= 0) throw FormatException("bad line")
        val seq = body.substring(0, sp1).toLongOrNull() ?: throw FormatException("bad entry number")
        val word = body.substring(sp2 + 1, sp3)
        val rest = if (sp3 < body.length) body.substring(sp3 + 1) else ""
        val op = when (word) {
            "add" -> SketchOp.Add(ItemCodec.decode(rest))
            "replace" -> SketchOp.Replace(ItemCodec.decode(rest))
            "remove" -> SketchOp.Remove(REMOVE_ID.find(rest)?.groupValues?.get(1)?.toLong() ?: throw FormatException("no id"))
            else -> throw FormatException("unknown entry $word")
        }
        return seq to op
    }

    private fun lineFor(seq: Long, op: SketchOp): String {
        val t = Instant.now(clock).toString()
        val body = when (op) {
            is SketchOp.Add -> "$seq $t add ${ItemCodec.encode(op.item)}"
            is SketchOp.Replace -> "$seq $t replace ${ItemCodec.encode(op.item)}"
            is SketchOp.Remove -> "$seq $t remove id=${op.id}"
        }
        return LineCodec.seal(body) + "\n"
    }

    private fun apply(op: SketchOp) {
        when (op) {
            is SketchOp.Add -> { items[op.item.id] = op.item; if (op.item.id >= nextId) nextId = op.item.id + 1 }
            is SketchOp.Replace -> if (items.containsKey(op.item.id)) items[op.item.id] = op.item else items[op.item.id] = op.item
            is SketchOp.Remove -> items.remove(op.id)
        }
    }

    private fun inverse(op: SketchOp): SketchOp? = when (op) {
        is SketchOp.Add -> SketchOp.Remove(op.item.id)
        is SketchOp.Remove -> items[op.id]?.let { SketchOp.Add(it) }
        is SketchOp.Replace -> items[op.item.id]?.let { SketchOp.Replace(it) } ?: SketchOp.Remove(op.item.id)
    }

    /**
     * Makes one change (one undo step). Each op is written to the log and synced before it is
     * applied. If writing fails the change is still applied and kept in memory, the error is
     * returned, and the lines are retried before the next change. With [undoable] false the
     * change is saved the same way but Undo skips it (earlier steps still undo).
     */
    fun commit(ops: List<SketchOp>, undoable: Boolean = true): IOException? {
        if (ops.isEmpty()) return null
        val normal = ops.map {
            when (it) {
                is SketchOp.Add -> SketchOp.Add(ItemCodec.normalize(it.item))
                is SketchOp.Replace -> SketchOp.Replace(ItemCodec.normalize(it.item))
                is SketchOp.Remove -> it
            }
        }
        val inv = ArrayList<SketchOp>()
        val err = write(normal) { op -> inverse(op)?.let { inv.add(0, it) } }
        // Joining scraps is undone as a whole by the session, not step by step here.
        if (undoable) {
            undo.addLast(inv)
            while (undo.size > UNDO_LIMIT) undo.removeFirst()
        }
        redo.clear()
        return err
    }

    fun undo(): IOException? {
        val ops = undo.removeLastOrNull() ?: return null
        val inv = ArrayList<SketchOp>()
        val err = write(ops) { op -> inverse(op)?.let { inv.add(0, it) } }
        redo.addLast(inv)
        return err
    }

    fun redo(): IOException? {
        val ops = redo.removeLastOrNull() ?: return null
        val inv = ArrayList<SketchOp>()
        val err = write(ops) { op -> inverse(op)?.let { inv.add(0, it) } }
        undo.addLast(inv)
        return err
    }

    private fun write(ops: List<SketchOp>, beforeApply: (SketchOp) -> Unit): IOException? {
        val lines = StringBuilder()
        val seqs = ops.map { nextSeq++ }
        ops.forEachIndexed { i, op -> lines.append(lineFor(seqs[i], op)) }
        var err: IOException? = null
        try {
            flushPending()
            appendLog(lines.toString())
        } catch (e: IOException) {
            pending += lines.toString()
            err = e
        }
        for (op in ops) { beforeApply(op); apply(op) }
        sinceSnapshot += ops.size
        return err
    }

    /** Writes log lines that failed earlier. Returns how many are still waiting. */
    fun retryPending(): Int {
        try { flushPending() } catch (_: IOException) {}
        return pending.size
    }

    private fun flushPending() {
        if (pending.isEmpty()) return
        appendLog(pending.joinToString(""))
        pending.clear()
    }

    /**
     * Adds whole lines to the end of the log and syncs them. A power cut can leave the last
     * line cut short; the new lines then start on a line of their own, so they aren't glued
     * to the broken one and skipped with it the next time the sketch is opened.
     */
    private fun appendLog(text: String) {
        val prefix = when {
            !logFile.exists() -> HEADER + "\n"
            endsMidLine() -> "\n"
            else -> ""
        }
        Durable.append(logFile, (prefix + text).toByteArray(Charsets.UTF_8))
    }

    private fun endsMidLine(): Boolean {
        if (logFile.length() == 0L) return false
        java.io.RandomAccessFile(logFile, "r").use { raf ->
            raf.seek(raf.length() - 1)
            return raf.read() != '\n'.code
        }
    }

    val snapshotDue: Boolean get() = sinceSnapshot >= SNAPSHOT_EVERY

    /** Whether this scrap has anything on disk yet: a new scrap has nothing until its first change. */
    val hasFiles: Boolean get() = svgFile.exists() || logFile.exists() || pending.isNotEmpty()

    /** Changes made since the SVG was last written, saved in the log or still waiting. */
    val changedSinceSnapshot: Boolean get() = sinceSnapshot > 0 || pending.isNotEmpty()

    /**
     * Writes the whole sketch to its SVG file (temporary file, sync, rename; the old copy kept
     * in backups), reads it back to check it, then trims the log to the entries made since the
     * snapshot before this one. Nothing is trimmed if anything is still unsaved or the check fails.
     */
    fun snapshot(renderer: SketchRenderer, centreline: SketchSvg.Centreline? = null, title: String? = null) {
        if (pending.isNotEmpty()) flushPending()
        val seq = nextSeq - 1
        val text = SketchSvg.write(view, items.values, renderer, seq, nextId, centreline, title)
        Durable.replace(svgFile, text.toByteArray(Charsets.UTF_8), backups, KEEP_BACKUPS)
        val back = SketchSvg.read(svgFile.readText(Charsets.UTF_8))
        if (back.seq != seq || back.items.size != items.size) throw IOException("the new ${svgFile.name} did not read back the same")
        val keepAfter = snapshotSeq
        previousSnapshotSeq = snapshotSeq
        snapshotSeq = seq
        sinceSnapshot = 0
        trimLog(keepAfter)
    }

    private fun trimLog(keepAfter: Long) {
        if (!logFile.exists()) return
        val kept = StringBuilder(HEADER).append('\n')
        for (raw in splitLines(logFile.readBytes())) {
            if (raw.isEmpty() || raw[0] == '#'.code.toByte()) continue
            val body = LineCodec.unseal(raw) ?: continue
            val seq = body.substringBefore(' ').toLongOrNull() ?: continue
            if (seq > keepAfter) kept.append(String(raw, Charsets.UTF_8)).append('\n')
        }
        Durable.replace(logFile, kept.toString().toByteArray(Charsets.UTF_8))
    }
}
