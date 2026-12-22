package cavesurvey.core.backup

import cavesurvey.core.durable.Durable
import cavesurvey.core.LineCodec
import cavesurvey.core.LogEntry
import cavesurvey.core.store.ShotLog
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyInfoFile
import cavesurvey.core.store.SurveyLibrary
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/**
 * Keeps a copy of each survey folder on the SD card, and brings one back.
 *
 * On the card each survey is a folder of the same plain files as on the tablet (survey.txt,
 * shots.log, survey.svx, sketches/), so a computer can read them straight off the card, plus
 * `card-backup.txt`, which says what was copied. The tablet's `backups/` folder is not copied.
 *
 * The rules:
 * - It only ever reads the survey folders on the tablet. Restoring writes a new folder and
 *   never replaces one that is there.
 * - A file on the card is replaced by writing `name.new` in full, then deleting `name`, then
 *   renaming. At every moment the card holds one whole copy: `name`, or `name.new` alone.
 * - Nothing on the card is deleted apart from its own old copies, so a backup of an earlier
 *   trip stays there even when the tablet no longer has that survey.
 * - A card folder is only written for the survey it was made for. shots.log is only ever added
 *   to, so a survey is the same one when its shots.log still starts with what was copied. A
 *   different survey with the same name gets a folder of its own (`Name-2`).
 *
 * Not thread safe: the app runs it on one thread of its own.
 */
class CardBackup(private val card: CardFolder, private val clock: Clock = Clock.systemUTC()) {
    companion object {
        const val MANIFEST = "card-backup.txt"
        const val NEW = ".new"
        /** Room kept free on the card beyond each file written. */
        const val SPARE_BYTES = 1L shl 20
        private const val STAGING = ".restoring"
    }

    sealed class Result {
        /** The card copy is up to date. [files] were written this time ([bytes] in all). */
        data class Done(val folder: File, val dir: String, val files: Int, val bytes: Long) : Result()
        data class Failed(val folder: File?, val problem: CardProblem) : Result()
    }

    /** A survey found on the card. [onTablet] is the tablet folder holding the same survey, if any. */
    data class CardSurvey(
        val dir: String,
        val name: String,
        val date: LocalDate?,
        val readings: Int,
        val copied: Instant?,
        val bytes: Long,
        val onTablet: File?,
    )

    /** Tablet folder path to the card folder its copies go to, for this connection. */
    private val claims = HashMap<String, String>()
    /** Card folder to what its card-backup.txt says (null when it has none), read once per connection. */
    private var manifests: MutableMap<String, Manifest?>? = null
    private val madeDirs = HashSet<String>()

    /** Starts again from what is on the card, as after the card was taken out or changed. */
    fun forget() {
        claims.clear()
        manifests = null
        madeDirs.clear()
    }

    /** Brings the card copy of one survey up to date. Copies only the files that changed. */
    fun backup(folder: File): Result {
        return try {
            card.problem()?.let { return Result.Failed(folder, it) }
            copy(folder)
        } catch (e: Exception) {
            // Check the card again: a card taken out mid-copy fails in all sorts of ways.
            val problem = runCatching { card.problem() }.getOrNull() ?: CardProblem.from(e)
            if (problem.trouble == CardTrouble.MISSING) forget()
            Result.Failed(folder, problem)
        }
    }

    /** Backs up every readable survey under [root]. Stops at the first card problem. */
    fun backupAll(root: File): List<Result> {
        val out = ArrayList<Result>()
        for (e in SurveyLibrary(root).list()) {
            if (e.problem != null) continue
            val r = backup(e.folder)
            out += r
            if (r is Result.Failed) break
        }
        return out
    }

    private fun copy(folder: File): Result.Done {
        val dir = dirFor(folder)
        val known = manifests()
        val old = known[dir]
        val entries = LinkedHashMap(old?.files ?: emptyMap())
        val date = runCatching { SurveyInfoFile(folder).read().info?.date }.getOrNull()
        var manifestDirty = old == null || old.source != folder.name || (date != null && old.date != date)
        var files = 0
        var bytes = 0L
        fun saveManifest() {
            val m = Manifest(folder.name, date, clock.instant(), LinkedHashMap(entries))
            writeSafely("$dir/$MANIFEST", m.text().toByteArray(Charsets.UTF_8))
            known[dir] = m
            manifestDirty = false
        }
        for ((rel, f) in localFiles(folder)) {
            val prev = entries[rel]
            val size = f.length()
            val mtime = f.lastModified()
            if (prev != null && prev.size == size && prev.mtime == mtime) continue
            val data = f.readBytes()
            val crc = LineCodec.crcHex(data)
            if (prev != null && prev.size == data.size.toLong() && prev.crc == crc) {
                entries[rel] = Manifest.Entry(data.size.toLong(), mtime, crc)
                manifestDirty = true
                continue
            }
            writeSafely("$dir/$rel", data)
            entries[rel] = Manifest.Entry(data.size.toLong(), mtime, crc)
            files++
            bytes += data.size
            manifestDirty = true
            // A new card folder says whose it is as soon as shots.log is on the card.
            if (old == null && rel == SurveyFolder.LOG) saveManifest()
        }
        if (manifestDirty) saveManifest()
        return Result.Done(folder, dir, files, bytes)
    }

    /** The card folder for a survey: the one it was copied to before, or a new free name. */
    private fun dirFor(folder: File): String {
        claims[folder.path]?.let { return it }
        val known = manifests()
        val claimed = claims.values.toSet()
        val base = folder.name
        val date = runCatching { SurveyInfoFile(folder).read().info?.date }.getOrNull()
        fun fits(d: String, m: Manifest?) = m != null && d !in claimed && sameSurvey(m, folder, date)
        val dir = known.entries.firstOrNull { (d, m) -> m?.source == base && fits(d, m) }?.key
            ?: known.entries.firstOrNull { (d, m) -> m != null && !m.trivial && fits(d, m) }?.key
            ?: freeName(base, known.keys + claimed)
        claims[folder.path] = dir
        return dir
    }

    private fun freeName(base: String, taken: Set<String>): String {
        val lower = taken.map { it.lowercase() }.toSet()
        if (base.lowercase() !in lower) return base
        var n = 2
        while ("$base-$n".lowercase() in lower) n++
        return "$base-$n"
    }

    /**
     * Whether a card folder holds an earlier copy of this survey: the tablet's shots.log still
     * starts with exactly what was copied. A copy taken before any shot only has the header,
     * which every survey shares, so then the survey's date must match too.
     */
    private fun sameSurvey(m: Manifest, folder: File, date: LocalDate?): Boolean {
        val e = m.files[SurveyFolder.LOG] ?: return false
        val log = File(folder, SurveyFolder.LOG)
        if (!log.isFile || log.length() < e.size) return false
        val prefix = ByteArray(e.size.toInt())
        RandomAccessFile(log, "r").use { it.readFully(prefix) }
        if (LineCodec.crcHex(prefix) != e.crc) return false
        return !m.trivial || (m.date != null && m.date == date)
    }

    /** Every survey folder on the card and its card-backup.txt, read once per connection. */
    private fun manifests(): MutableMap<String, Manifest?> {
        manifests?.let { return it }
        val map = LinkedHashMap<String, Manifest?>()
        for (d in card.dirs("")) {
            if (d.startsWith(".")) continue
            map[d] = runCatching { readResolved("$d/$MANIFEST")?.let { Manifest.parse(it) } }.getOrNull()
        }
        manifests = map
        return map
    }

    /** Replaces a card file so that one whole copy is there at every moment. */
    private fun writeSafely(path: String, bytes: ByteArray) {
        val name = path.substringAfterLast('/')
        val parent = path.substringBeforeLast('/', "")
        if (parent.isNotEmpty() && madeDirs.add(parent)) card.mkdirs(parent)
        val tmp = path + NEW
        if (card.exists(tmp)) {
            // Left from an earlier try. If it is the only copy, the swap was cut short after
            // the delete: finish it first, so the only copy is never thrown away.
            if (card.exists(path)) card.delete(tmp) else card.rename(tmp, name)
        }
        val free = card.freeBytes()
        if (free != null && free < bytes.size + SPARE_BYTES) {
            throw CardException(CardProblem(CardTrouble.FULL, "only $free bytes free, ${bytes.size} needed"))
        }
        try {
            card.create(tmp, bytes)
        } catch (e: Exception) {
            runCatching { card.delete(tmp) }
            throw e
        }
        card.delete(path)
        card.rename(tmp, name)
    }

    /** A card file, or its `.new` copy when a swap was cut short; null when neither is there. */
    private fun readResolved(path: String): ByteArray? = when {
        card.exists(path) -> card.read(path)
        card.exists(path + NEW) -> card.read(path + NEW)
        else -> null
    }

    /** The surveys on the card, newest copy first, each matched with the tablet folder holding it. */
    fun list(tabletFolders: List<File> = emptyList()): List<CardSurvey> {
        card.problem()?.let { throw CardException(it) }
        val out = ArrayList<CardSurvey>()
        for (d in card.dirs("")) {
            if (d.startsWith(".")) continue
            val names = resolvedFiles(d)
            if (SurveyFolder.LOG !in names && SurveyInfoFile.NAME !in names) continue
            val info = runCatching { readResolved("$d/${SurveyInfoFile.NAME}")?.let { SurveyInfo.parse(it) } }.getOrNull()
            val m = runCatching { readResolved("$d/$MANIFEST")?.let { Manifest.parse(it) } }.getOrNull()
            val readings = runCatching { readResolved("$d/${SurveyFolder.LOG}")?.let { countReadings(it) } }.getOrNull() ?: 0
            val onTablet = m?.let { man ->
                tabletFolders.firstOrNull { f ->
                    runCatching {
                        val date = SurveyInfoFile(f).read().info?.date
                        (man.source == f.name || !man.trivial) && sameSurvey(man, f, date)
                    }.getOrDefault(false)
                }
            }
            out += CardSurvey(d, info?.name ?: d, info?.date, readings, m?.copied,
                names.values.sum(), onTablet)
        }
        return out.sortedByDescending { it.copied ?: Instant.EPOCH }
    }

    /** File names in a card folder (and its subfolders) with sizes, `.new` copies resolved. */
    private fun resolvedFiles(dir: String): Map<String, Long> {
        val out = LinkedHashMap<String, Long>()
        fun walk(rel: String) {
            val path = if (rel.isEmpty()) dir else "$dir/$rel"
            val files = card.files(path)
            val plain = files.filter { !it.name.endsWith(NEW) }.map { it.name }.toSet()
            for (f in files) {
                val name = if (f.name.endsWith(NEW)) f.name.removeSuffix(NEW) else f.name
                if (f.name.endsWith(NEW) && name in plain) continue
                if (rel.isEmpty() && name == MANIFEST) continue
                out[if (rel.isEmpty()) name else "$rel/$name"] = f.size
            }
            for (sub in card.dirs(path)) walk(if (rel.isEmpty()) sub else "$rel/$sub")
        }
        walk("")
        return out
    }

    private fun countReadings(bytes: ByteArray): Int =
        String(bytes, Charsets.UTF_8).lineSequence().count { line ->
            if (line.isEmpty() || line.startsWith("#")) return@count false
            val body = LineCodec.unseal(line.trimEnd('\r').toByteArray(Charsets.UTF_8)) ?: return@count false
            runCatching { LogEntry.parse(body) is LogEntry.Reading }.getOrDefault(false)
        }

    /**
     * Copies a survey from the card into a new folder under [root] and returns it. The copy is
     * built in a hidden folder first and moved into place in one step, so a cut-short restore
     * never leaves half a survey in the list. An existing folder is never replaced: if the
     * name is taken the copy gets `-2` and so on.
     */
    fun restore(dir: String, root: File): File {
        card.problem()?.let { throw CardException(it) }
        val files = resolvedFiles(dir).keys
        if (SurveyFolder.LOG !in files && SurveyInfoFile.NAME !in files) throw IOException("$dir on the card holds no survey")
        root.mkdirs()
        val staging = File(root, STAGING)
        staging.listFiles()?.forEach { it.deleteRecursively() }   // only ever half-made copies
        val work = File(staging, "$dir-${System.nanoTime().toString(36)}")
        work.mkdirs()
        for (rel in files) {
            val bytes = readResolved("$dir/$rel") ?: throw IOException("$rel vanished from the card")
            val target = File(work, rel)
            Durable.replace(target, bytes)
            if (!target.readBytes().contentEquals(bytes)) throw IOException("$rel did not copy correctly")
        }
        File(work, SurveyFolder.BACKUPS).mkdirs()
        var dest = File(root, dir)
        var n = 2
        while (dest.exists()) dest = File(root, "$dir-${n++}")
        Files.move(work.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE)
        Durable.syncDir(root)
        staging.delete()
        return dest
    }

    /** The files of a survey folder that go to the card, most precious first. */
    internal fun localFiles(folder: File): List<Pair<String, File>> =
        folder.walkTopDown()
            .onEnter { it == folder || (it.name != SurveyFolder.BACKUPS && !it.name.startsWith(".")) }
            .filter { it.isFile && Durable.TMP_MARK !in it.name && !it.name.startsWith(".") }
            .map { it.relativeTo(folder).invariantSeparatorsPath to it }
            .sortedWith(compareBy({ rank(it.first) }, { it.first }))
            .toList()

    private fun rank(rel: String) = when {
        rel == SurveyFolder.LOG -> 0
        rel == SurveyInfoFile.NAME -> 1
        rel.endsWith(".log") -> 2
        rel.endsWith(".svg") -> 3
        else -> 4
    }
}

/** What `card-backup.txt` in a card folder says: whose copy it is and what was copied. */
internal data class Manifest(
    /** The survey's folder name on the tablet it was copied from. */
    val source: String,
    /** The survey's date from its survey.txt. */
    val date: LocalDate?,
    val copied: Instant?,
    val files: Map<String, Entry>,
) {
    data class Entry(val size: Long, val mtime: Long, val crc: String)

    /** True when the copied shots.log held no more than its header line. */
    val trivial: Boolean get() = (files[SurveyFolder.LOG]?.size ?: 0) <= ShotLog.HEADER.length + 2

    fun text(): String {
        val sb = StringBuilder()
        sb.append(HEADER).append('\n')
        sb.append("source=").append(LineCodec.encodeValue(source)).append('\n')
        sb.append("date=").append(date?.toString() ?: "").append('\n')
        sb.append("copied=").append(copied?.toString() ?: "").append('\n')
        for ((path, e) in files) {
            sb.append("file=").append(LineCodec.encodeValue(path))
                .append(" size=").append(e.size).append(" mtime=").append(e.mtime).append(" crc=").append(e.crc).append('\n')
        }
        val body = sb.toString()
        return body + "check=" + LineCodec.crcHex(body.toByteArray(Charsets.UTF_8)) + "\n"
    }

    companion object {
        const val HEADER = "# cave-survey card backup v1"

        /** Reads card-backup.txt, or null if it is damaged. */
        fun parse(bytes: ByteArray): Manifest? {
            val text = String(bytes, Charsets.UTF_8)
            val at = text.lastIndexOf("check=")
            if (at < 0) return null
            val body = text.substring(0, at)
            if (LineCodec.crcHex(body.toByteArray(Charsets.UTF_8)) != text.substring(at + 6).trim()) return null
            return try {
                var source: String? = null
                var date: LocalDate? = null
                var copied: Instant? = null
                val files = LinkedHashMap<String, Entry>()
                for (line in body.lines()) {
                    if (line.isBlank() || line.startsWith("#")) continue
                    when {
                        line.startsWith("source=") -> source = LineCodec.decodeValue(line.substring(7))
                        line.startsWith("date=") -> date = line.substring(5).takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) }
                        line.startsWith("copied=") -> copied = line.substring(7).takeIf { it.isNotEmpty() }?.let { Instant.parse(it) }
                        line.startsWith("file=") -> {
                            val parts = line.split(' ')
                            val kv = parts.drop(1).associate { it.substringBefore('=') to it.substringAfter('=') }
                            files[LineCodec.decodeValue(parts[0].substring(5))] =
                                Entry(kv.getValue("size").toLong(), kv.getValue("mtime").toLong(), kv.getValue("crc"))
                        }
                    }
                }
                Manifest(source ?: return null, date, copied, files)
            } catch (_: Exception) {
                null
            }
        }
    }
}
