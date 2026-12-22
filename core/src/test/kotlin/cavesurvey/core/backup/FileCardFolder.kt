package cavesurvey.core.backup

import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/**
 * A card folder made of plain files, for the tests, that can be taken out, filled up, or made
 * to stop part-way through a write.
 */
class FileCardFolder(val root: File) : CardFolder {
    /** False as if the card were taken out. */
    var present = true
    /** Bytes the card holds in all, or null for no limit. */
    var capacity: Long? = null
    /** Whether [freeBytes] tells the truth (true) or says nothing (false), as some cards do. */
    var reportsSpace = true
    /** Fail the next operation whose name and path match, after that many bytes for a create. */
    var failNext: ((op: String, path: String) -> Boolean)? = null
    /** Every create, delete and rename, in order. */
    val ops = ArrayList<String>()

    private fun f(path: String) = if (path.isEmpty()) root else File(root, path)
    private fun used(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun gate(op: String, path: String) {
        if (!present) throw FileNotFoundException("card is not there")
        val fail = failNext
        if (fail != null && fail(op, path)) {
            failNext = null
            throw IOException("$op $path failed (test)")
        }
    }

    override fun problem(): CardProblem? = when {
        !present || !root.isDirectory -> CardProblem(CardTrouble.MISSING, "card is not there")
        else -> null
    }

    override fun freeBytes(): Long? = capacity?.takeIf { reportsSpace }?.let { it - used() }

    override fun dirs(path: String): List<String> {
        gate("dirs", path)
        return f(path).listFiles()?.filter { it.isDirectory }?.map { it.name }?.sorted() ?: emptyList()
    }

    override fun files(path: String): List<CardFile> {
        gate("files", path)
        return f(path).listFiles()?.filter { it.isFile }?.map { CardFile(it.name, it.length()) }?.sortedBy { it.name } ?: emptyList()
    }

    override fun exists(path: String): Boolean {
        gate("exists", path)
        return f(path).exists()
    }

    override fun read(path: String): ByteArray {
        gate("read", path)
        return f(path).readBytes()
    }

    override fun create(path: String, bytes: ByteArray) {
        gate("create", path)
        val file = f(path)
        if (file.exists()) throw IOException("$path already exists")
        val cap = capacity
        if (cap != null && used() + bytes.size > cap) {
            // Like a real card: part of the file lands, then the write fails.
            file.writeBytes(bytes.copyOf(maxOf(0, (cap - used()).toInt())))
            throw IOException("write failed: ENOSPC (No space left on device)")
        }
        file.writeBytes(bytes)
        ops += "create $path"
    }

    override fun delete(path: String) {
        gate("delete", path)
        if (f(path).delete()) ops += "delete $path"
    }

    override fun rename(path: String, newName: String) {
        gate("rename", path)
        val from = f(path)
        val to = File(from.parentFile, newName)
        if (to.exists()) throw IOException("$newName already exists")
        if (!from.renameTo(to)) throw IOException("could not rename $path")
        ops += "rename $path $newName"
    }

    override fun mkdirs(path: String) {
        gate("mkdirs", path)
        f(path).mkdirs()
    }
}
