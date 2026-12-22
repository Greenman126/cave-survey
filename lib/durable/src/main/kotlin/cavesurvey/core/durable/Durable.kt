package cavesurvey.core.durable

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * The two ways this app writes a file, and nothing else:
 *
 * - [append]: add bytes to the end and sync them to the storage chip before returning.
 * - [replace]: write a whole new copy to a temporary file, sync it, then rename it over the
 *   old one, so a half-written file can never take the place of a good one.
 */
object Durable {
    const val TMP_MARK = ".tmp-"

    /** Appends [bytes] in one write and syncs the file. Returns only once they are on disk. */
    fun append(file: File, bytes: ByteArray) {
        val isNew = !file.exists()
        FileChannel.open(file.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE,
            StandardOpenOption.APPEND).use { ch ->
            writeFully(ch, bytes)
            ch.force(true)
        }
        if (isNew) syncDir(file.parentFile)
    }

    /** Replaces [file] whole with [bytes], atomically. Optionally keeps the old copy in [backupDir]. */
    fun replace(file: File, bytes: ByteArray, backupDir: File? = null, keepBackups: Int = 20) {
        val dir = file.absoluteFile.parentFile
        dir.mkdirs()
        val tmp = File(dir, file.name + TMP_MARK + System.nanoTime().toString(36))
        try {
            FileChannel.open(tmp.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { ch ->
                writeFully(ch, bytes)
                ch.force(true)
            }
            if (backupDir != null && file.exists()) keepBackup(file, backupDir, keepBackups)
            try {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: AtomicMoveNotSupportedException) {
                // Same folder, so this should not happen; a plain rename is still atomic on Linux.
                if (!tmp.renameTo(file)) throw IOException("could not rename ${tmp.name} over ${file.name}")
            }
            syncDir(dir)
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    /** Copies [file] into [backupDir] with a time stamp and keeps only the newest [keep] copies. */
    fun keepBackup(file: File, backupDir: File, keep: Int) {
        backupDir.mkdirs()
        val stamp = STAMP.format(Instant.now())
        var dest = File(backupDir, "${file.name}.$stamp")
        var n = 1
        while (dest.exists()) dest = File(backupDir, "${file.name}.$stamp-${n++}")
        replace(dest, file.readBytes())
        val old = backupsOf(file.name, backupDir)
        old.dropLast(keep).forEach { it.delete() }
    }

    /** Backups of a file, oldest first. */
    fun backupsOf(name: String, backupDir: File): List<File> =
        (backupDir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.startsWith("$name.") && TMP_MARK !in it.name }
            .sortedBy { it.name }

    /**
     * Syncs a folder so a new or renamed file's entry is on disk. Not every platform lets a
     * folder be opened this way; there the rename itself is still atomic.
     */
    fun syncDir(dir: File?) {
        if (dir == null) return
        try {
            FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } catch (_: Exception) {
        }
    }

    private fun writeFully(ch: FileChannel, bytes: ByteArray) {
        val buf = ByteBuffer.wrap(bytes)
        while (buf.hasRemaining()) ch.write(buf)
    }

    val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC)
}
