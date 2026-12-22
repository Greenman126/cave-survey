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

    data class Entry(val folder: File, val name: String, val modified: Instant)

    fun list(): List<Entry> {
        val dirs = root.listFiles() ?: return emptyList()
        return dirs.filter { it.isDirectory && SurveyFolder.isSurvey(it) }
            .map { dir ->
                val name = SurveyInfoFile(dir).read().info?.name ?: dir.name
                val log = File(dir, SurveyFolder.LOG)
                Entry(dir, name, Instant.ofEpochMilli(maxOf(log.lastModified(), dir.lastModified())))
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
