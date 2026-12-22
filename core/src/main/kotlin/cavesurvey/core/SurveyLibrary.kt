package cavesurvey.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The folder that holds every survey, one subfolder each (on the tablet, Documents/CaveSurvey). */
class SurveyLibrary(val root: File, private val clock: Clock = Clock.systemUTC(), private val appVersion: String = "dev") {

    /**
     * One survey folder. [problem] says why its files couldn't be read, e.g. when Android
     * won't let this install open files an earlier install made; such a folder is still listed.
     */
    data class Entry(val folder: File, val name: String, val modified: Instant, val problem: String? = null)

    /** Every survey folder. Never throws for one bad folder: that folder is listed with its problem. */
    fun list(): List<Entry> {
        val dirs = root.listFiles() ?: return emptyList()
        return dirs.filter { it.isDirectory && SurveyFolder.isSurvey(it) }
            .map { dir ->
                val log = File(dir, SurveyFolder.LOG)
                val modified = Instant.ofEpochMilli(maxOf(log.lastModified(), dir.lastModified()))
                try {
                    Entry(dir, SurveyInfoFile(dir).read().info?.name ?: dir.name, modified)
                } catch (e: Exception) {
                    Entry(dir, dir.name, modified, problem = describe(e))
                }
            }
            .sortedByDescending { it.modified }
    }

    fun create(info: SurveyInfo): SurveyFolder {
        root.mkdirs()
        val base = folderName(info.name)
        var dir = File(root, base)
        var n = 2
        while (dir.exists()) dir = File(root, "$base-${n++}")
        return SurveyFolder.create(dir, info, clock, appVersion)
    }

    fun open(folder: File) = SurveyFolder.open(folder, clock, appVersion)

    companion object {
        /** A plain reason for a folder that can't be read. */
        fun describe(e: Throwable): String {
            val m = e.message ?: e.javaClass.simpleName
            return if ("EACCES" in m || "Permission denied" in m || e is SecurityException) {
                "Android won't let this copy of the app read it (permission denied)"
            } else m
        }

        /** A safe folder name from a survey name: letters, digits, `-` and `_` only. */
        fun folderName(name: String): String {
            val s = name.trim().map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '-' }
                .joinToString("").replace(Regex("-+"), "-").trim('-')
            return s.take(60).ifEmpty { "survey" }
        }
    }
}

/** Zips a survey folder into its backups folder. The zip is written by temporary copy and rename. */
object SurveyBackup {
    fun zip(folder: File, keep: Int = 20, clock: Clock = Clock.systemUTC()): File {
        val backups = File(folder, SurveyFolder.BACKUPS).apply { mkdirs() }
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            folder.walkTopDown()
                .onEnter { it == folder || it.name != SurveyFolder.BACKUPS }
                .filter { it.isFile && Durable.TMP_MARK !in it.name }
                .forEach { f ->
                    zip.putNextEntry(ZipEntry(f.relativeTo(folder).invariantSeparatorsPath))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
        }
        val name = "${folder.name}-${Durable.STAMP.format(clock.instant())}.zip"
        val out = File(backups, name)
        if (out.exists()) throw IOException("backup $name already exists")
        Durable.replace(out, bytes.toByteArray())
        (backups.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.startsWith("${folder.name}-") && it.name.endsWith(".zip") }
            .sortedBy { it.name }
            .dropLast(keep)
            .forEach { it.delete() }
        return out
    }
}
