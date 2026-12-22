package cavesurvey.core.store

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import cavesurvey.core.SurveyInfo
import cavesurvey.core.durable.Durable

/** The folder that holds every survey, one subfolder each (on the tablet, Documents/CaveSurvey). */
class SurveyLibrary(val root: File, private val clock: Clock = Clock.systemUTC(), private val appVersion: String = "dev") {

    /**
     * One survey folder. [problem] says why its files couldn't be read, e.g. when Android
     * won't let this install open files an earlier install made; such a folder is still listed.
     */
    data class Entry(
        val folder: File,
        val name: String,
        val modified: Instant,
        val problem: String? = null,
        /** True when the problem is that Android refused to let the app open the files. */
        val denied: Boolean = false,
        /** Hidden from the survey list until unarchived. Still checked at start-up and backed up. */
        val archived: Boolean = false,
    )

    /** Every survey folder. Never throws for one bad folder: that folder is listed with its problem. */
    fun list(): List<Entry> {
        val dirs = root.listFiles() ?: return emptyList()
        // Folders starting with a dot are not surveys yet, such as an import being written.
        return dirs.filter { it.isDirectory && !it.name.startsWith(".") && SurveyFolder.isSurvey(it) }
            .map { dir ->
                val log = File(dir, SurveyFolder.LOG)
                val modified = Instant.ofEpochMilli(maxOf(log.lastModified(), dir.lastModified()))
                try {
                    val info = SurveyInfoFile(dir).read().info
                    Entry(dir, info?.name ?: dir.name, modified, archived = info?.archived == true)
                } catch (e: Exception) {
                    Entry(dir, dir.name, modified, problem = describe(e), denied = isDenied(e))
                }
            }
            .sortedByDescending { it.modified }
    }

    /**
     * Folders here that hold no survey files the app can see. On Android 11 and later the
     * files an earlier install made can be hidden, so such a folder may be an old survey.
     */
    fun otherFolders(): List<File> =
        (root.listFiles() ?: emptyArray()).filter { it.isDirectory && !it.name.startsWith(".") && !SurveyFolder.isSurvey(it) }

    fun create(info: SurveyInfo): SurveyFolder {
        root.mkdirs()
        val base = folderName(info.name)
        var dir = File(root, base)
        var n = 2
        while (dir.exists()) dir = File(root, "$base-${n++}")
        return SurveyFolder.create(dir, info, clock, appVersion)
    }

    fun open(folder: File) = SurveyFolder.open(folder, clock, appVersion)

    /**
     * Archives or unarchives a survey: only `survey.txt` changes, and its old copy goes to
     * `backups/` as with any change. Shots and sketches are not touched. Don't call it on the
     * survey that is open.
     */
    fun setArchived(folder: File, archived: Boolean) {
        val file = SurveyInfoFile(folder)
        val info = file.read().info ?: throw IOException("survey.txt can't be read, so it was left as it is")
        if (info.archived != archived) file.write(info.copy(archived = archived))
    }

    /**
     * Deletes an archived survey's folder for good. The folder is first renamed to a hidden
     * name in one step, so the list never shows half a survey, then its files are removed.
     * Refuses a survey that isn't archived.
     */
    fun deleteArchived(folder: File) {
        val info = SurveyInfoFile(folder).read().info
        if (info?.archived != true) throw IOException("only an archived survey can be deleted")
        val gone = File(root, ".deleting-${folder.name}-${System.nanoTime() % 100000}")
        if (!folder.renameTo(gone)) throw IOException("the folder couldn't be moved aside, so nothing was deleted")
        Durable.syncDir(root)
        gone.deleteRecursively()
        // A delete cut short last time left its hidden folder behind; finish it now.
        (root.listFiles() ?: emptyArray()).filter { it.isDirectory && it.name.startsWith(".deleting-") }
            .forEach { it.deleteRecursively() }
    }

    /**
     * Makes a new survey from an imported one and returns its folder. Never touches an existing
     * survey: the survey is written whole into a hidden folder first, then renamed to a folder
     * name nobody uses, so a crash part-way leaves no half survey in the list.
     */
    fun importSurvey(survey: cavesurvey.core.importer.ImportedSurvey, source: String): File {
        root.mkdirs()
        val temp = File(root, ".import-${Durable.STAMP.format(clock.instant())}-${System.nanoTime() % 100000}")
        val s = SurveyFolder.create(temp, survey.info, clock, appVersion)
        s.appendImported(survey.shots, source)
        val base = folderName(survey.info.name)
        var dir = File(root, base)
        var n = 2
        while (n < 1000) {
            if (!dir.exists()) {
                val moved = try {
                    // Fails rather than replace a survey folder that appeared meanwhile.
                    java.nio.file.Files.move(temp.toPath(), dir.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                    true
                } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                    !dir.exists() && temp.renameTo(dir)
                } catch (_: java.nio.file.FileAlreadyExistsException) {
                    false
                } catch (_: java.nio.file.DirectoryNotEmptyException) {
                    false
                }
                if (moved) { Durable.syncDir(root); return dir }
            }
            dir = File(root, "$base-${n++}")
        }
        throw IOException("couldn't find a free folder name for ${survey.info.name}; the import is in ${temp.name}")
    }

    companion object {
        /** A plain reason for a folder that can't be read. */
        fun isDenied(e: Throwable): Boolean {
            val m = e.message ?: ""
            return e is SecurityException || e is java.nio.file.AccessDeniedException ||
                "EACCES" in m || "Permission denied" in m
        }

        fun describe(e: Throwable): String {
            val m = e.message ?: e.javaClass.simpleName
            return if (isDenied(e)) {
                "Android won't let this copy of the app read it (permission denied)"
            } else m
        }

        /** A safe folder name from a survey name: letters, digits, `-` and `_` only. */
        fun folderName(name: String): String {
            // Android names files in UTF-8; a desktop computer set to another character set can't
            // name a folder with letters outside it, so those become '-' there too.
            val names = try { java.nio.charset.Charset.forName(System.getProperty("sun.jnu.encoding") ?: "UTF-8").newEncoder() }
                catch (_: Exception) { Charsets.UTF_8.newEncoder() }
            val s = name.trim().map { if ((it.isLetterOrDigit() && names.canEncode(it)) || it == '-' || it == '_') it else '-' }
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
