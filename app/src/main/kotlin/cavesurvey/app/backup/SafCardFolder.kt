package cavesurvey.app.backup

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import cavesurvey.core.backup.CardException
import cavesurvey.core.backup.CardFile
import cavesurvey.core.backup.CardFolder
import cavesurvey.core.backup.CardProblem
import cavesurvey.core.backup.CardTrouble
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/**
 * The backup folder on the SD card, through Android's Storage Access Framework: a folder the
 * person picked once in the system file picker, which Android lets the app keep writing to.
 * That is the only way an app may write to a removable SD card on Android 9 and later.
 *
 * The copies go in a `CaveSurvey` folder inside the picked folder; path "" is that folder.
 */
class SafCardFolder(context: Context, val tree: Uri) : CardFolder {
    companion object {
        const val FOLDER = "CaveSurvey"
        const val EXTERNAL_STORAGE = "com.android.externalstorage.documents"
        private const val BINARY = "application/octet-stream"

        /** The volume part of a picked folder ("1A2B-3C4D" for a card, "primary" for the tablet). */
        fun volumeOf(tree: Uri): String? = runCatching {
            DocumentsContract.getTreeDocumentId(tree).substringBefore(':')
        }.getOrNull()

        /** True when the picked folder is on a removable card rather than the tablet's own storage. */
        fun isOnCard(tree: Uri): Boolean =
            tree.authority == EXTERNAL_STORAGE && volumeOf(tree).let { it != null && it != "primary" && it != "home" }

        /** The first removable SD card in the device, as its volume id, or null if none is in. */
        fun removableVolume(context: Context): String? {
            val sm = context.getSystemService(StorageManager::class.java) ?: return null
            return sm.storageVolumes.firstOrNull { it.isRemovable && it.state == Environment.MEDIA_MOUNTED && it.uuid != null }?.uuid
        }

        /** Where the picker should open: the SD card's top folder, when one is in. */
        fun cardStartUri(context: Context): Uri? =
            removableVolume(context)?.let { DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE, "$it:") }

        /** A readable name for the picked folder, e.g. "SD card › Caving › CaveSurvey". */
        fun describe(context: Context, tree: Uri): String {
            val docId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return tree.toString()
            val volume = docId.substringBefore(':')
            val sub = docId.substringAfter(':', "").trim('/')
            val place = when {
                tree.authority != EXTERNAL_STORAGE -> tree.authority ?: "another app"
                volume == "primary" -> "Tablet storage"
                else -> context.getSystemService(StorageManager::class.java)?.storageVolumes
                    ?.firstOrNull { it.uuid == volume }?.getDescription(context) ?: "SD card"
            }
            return (listOf(place) + sub.split('/').filter { it.isNotEmpty() } + FOLDER).joinToString(" › ")
        }
    }

    private val cr: ContentResolver = context.contentResolver
    private val rootId: String = DocumentsContract.getTreeDocumentId(tree)
    private val volume = volumeOf(tree)

    private data class Child(val id: String, val name: String, val isDir: Boolean, val size: Long)

    /** Path to document id, for paths found so far. Cleared after any error. */
    private val ids = HashMap<String, String>()

    private fun docUri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    private fun children(parentId: String): List<Child> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val cols = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
        val out = ArrayList<Child>()
        (cr.query(uri, cols, null, null, null) ?: throw FileNotFoundException("the SD card folder can't be read"))
            .use { c ->
                while (c.moveToNext()) {
                    out += Child(c.getString(0), c.getString(1) ?: "", c.getString(2) == Document.MIME_TYPE_DIR,
                        if (c.isNull(3)) 0L else c.getLong(3))
                }
            }
        return out
    }

    /** The document id of [path], or null if it isn't there. Makes folders on the way when [make]. */
    private fun id(path: String, make: Boolean = false): String? {
        ids[path]?.let { return it }
        val parentId = if (path.isEmpty()) rootId else id(path.substringBeforeLast('/', ""), make) ?: return null
        val name = if (path.isEmpty()) FOLDER else path.substringAfterLast('/')
        val found = children(parentId).firstOrNull { it.name == name }
        val id = found?.id ?: if (make) {
            val made = DocumentsContract.createDocument(cr, docUri(parentId), Document.MIME_TYPE_DIR, name)
                ?: throw IOException("could not make the folder $name on the SD card")
            DocumentsContract.getDocumentId(made)
        } else return null
        ids[path] = id
        return id
    }

    private inline fun <T> guard(block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        ids.clear()
        problem()?.let { throw CardException(it) }
        if (e is IOException) throw e
        throw IOException(e.message ?: e.javaClass.simpleName, e)
    }

    override fun problem(): CardProblem? {
        val allowed = cr.persistedUriPermissions.any { it.uri == tree && it.isWritePermission }
        if (!allowed) return CardProblem(CardTrouble.READ_ONLY, "Android no longer lets the app write to the picked folder")
        return try {
            val cols = arrayOf(Document.COLUMN_FLAGS)
            val flags = cr.query(docUri(rootId), cols, null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getInt(0) else null
            } ?: return CardProblem(CardTrouble.MISSING, "the SD card can't be found")
            if (flags and Document.FLAG_DIR_SUPPORTS_CREATE == 0) {
                CardProblem(CardTrouble.READ_ONLY, "the SD card folder can't be written to")
            } else null
        } catch (e: SecurityException) {
            CardProblem(CardTrouble.READ_ONLY, e.message ?: "permission withdrawn")
        } catch (e: Exception) {
            // Android throws "not found" or "is not a child" errors once the card is out.
            CardProblem(CardTrouble.MISSING, e.message ?: "the SD card can't be found")
        }
    }

    override fun freeBytes(): Long? {
        val dir = when (volume) {
            null -> return null
            "primary" -> Environment.getExternalStorageDirectory()
            else -> File("/storage/$volume")
        }
        return dir.usableSpace.takeIf { it > 0 }
    }

    override fun dirs(path: String): List<String> = guard {
        val id = id(path) ?: return emptyList()
        children(id).filter { it.isDir }.map { it.name }
    }

    override fun files(path: String): List<CardFile> = guard {
        val id = id(path) ?: return emptyList()
        children(id).filter { !it.isDir }.map { CardFile(it.name, it.size) }
    }

    override fun exists(path: String): Boolean = guard {
        val parent = id(path.substringBeforeLast('/', "")) ?: return false
        val name = path.substringAfterLast('/')
        children(parent).any { it.name == name }
    }

    override fun read(path: String): ByteArray = guard {
        val id = fileId(path) ?: throw FileNotFoundException("$path is not on the SD card")
        cr.openInputStream(docUri(id))?.use { it.readBytes() } ?: throw IOException("could not read $path")
    }

    private fun fileId(path: String): String? {
        val parent = id(path.substringBeforeLast('/', "")) ?: return null
        val name = path.substringAfterLast('/')
        return children(parent).firstOrNull { it.name == name && !it.isDir }?.id
    }

    override fun create(path: String, bytes: ByteArray): Unit = guard {
        val parent = id(path.substringBeforeLast('/', ""), make = true)!!
        val name = path.substringAfterLast('/')
        if (children(parent).any { it.name == name }) throw IOException("$path is already on the SD card")
        val uri = DocumentsContract.createDocument(cr, docUri(parent), BINARY, name)
            ?: throw IOException("could not make $path on the SD card")
        // Some storage changes the name it was given (adding " (1)" or an extension). Never keep
        // a file under a name the backup doesn't expect.
        val madeName = cr.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
        if (madeName != name) {
            runCatching { DocumentsContract.deleteDocument(cr, uri) }
            throw IOException("the SD card named the new file $madeName, not $name")
        }
        val pfd = cr.openFileDescriptor(uri, "w") ?: throw IOException("could not write $path")
        ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
    }

    override fun delete(path: String): Unit = guard {
        val id = fileId(path) ?: return
        if (!DocumentsContract.deleteDocument(cr, docUri(id))) throw IOException("could not delete $path on the SD card")
    }

    override fun rename(path: String, newName: String): Unit = guard {
        val parent = id(path.substringBeforeLast('/', "")) ?: throw FileNotFoundException("$path is not on the SD card")
        val all = children(parent)
        val from = all.firstOrNull { it.name == path.substringAfterLast('/') && !it.isDir }
            ?: throw FileNotFoundException("$path is not on the SD card")
        if (all.any { it.name == newName }) throw IOException("$newName is already on the SD card")
        val renamed = DocumentsContract.renameDocument(cr, docUri(from.id), newName) ?: docUri(from.id)
        val madeName = cr.query(renamed, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
        if (madeName != newName) throw IOException("the SD card renamed ${from.name} to $madeName, not $newName")
    }

    override fun mkdirs(path: String) {
        guard { id(path, make = true) }
    }
}
