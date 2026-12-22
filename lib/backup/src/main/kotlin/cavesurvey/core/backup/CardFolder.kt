package cavesurvey.core.backup

import java.io.IOException

/**
 * The folder on the SD card that holds the backup copies, seen through the few things the
 * backup needs. Paths are relative to that folder and use `/`. On Android this is a folder
 * the person picked with the system file picker (the Storage Access Framework); the tests use
 * plain files.
 *
 * Nothing here ever touches the survey folders on the tablet.
 */
interface CardFolder {
    /** Null when the folder can be written; otherwise why not (card taken out, read only...). */
    fun problem(): CardProblem?

    /** Free space on the card in bytes, or null when the card doesn't say. */
    fun freeBytes(): Long?

    /** The names of the folders in [path] ("" is the backup folder itself). */
    fun dirs(path: String): List<String>

    /** The files in [path], with their sizes. */
    fun files(path: String): List<CardFile>

    fun exists(path: String): Boolean

    fun read(path: String): ByteArray

    /** Writes a new file holding [bytes] and syncs it before returning. Fails if it exists. */
    fun create(path: String, bytes: ByteArray)

    /** Deletes a file. No error if it isn't there. */
    fun delete(path: String)

    /** Renames a file within its folder. Fails if [newName] already exists there. */
    fun rename(path: String, newName: String)

    /** Makes the folder [path] and any folders above it. No error if it is already there. */
    fun mkdirs(path: String)
}

data class CardFile(val name: String, val size: Long)

enum class CardTrouble {
    /** The card (or the picked folder on it) can't be found, as when it was taken out. */
    MISSING,
    /** No room left on the card. */
    FULL,
    /** Android won't let the app write there any more. */
    READ_ONLY,
    /** Anything else. */
    FAILED,
}

data class CardProblem(val trouble: CardTrouble, val detail: String) {
    companion object {
        /** Sorts an error from the card into one of the [CardTrouble] kinds. */
        fun from(e: Throwable): CardProblem {
            if (e is CardException) return e.problem
            val m = e.message ?: e.javaClass.simpleName
            return when {
                isFull(m) -> CardProblem(CardTrouble.FULL, m)
                e is SecurityException || "EACCES" in m || "EROFS" in m || "Read-only" in m ||
                    "Permission denied" in m -> CardProblem(CardTrouble.READ_ONLY, m)
                else -> CardProblem(CardTrouble.FAILED, m)
            }
        }

        fun isFull(message: String) =
            "ENOSPC" in message || "No space left" in message || "EDQUOT" in message
    }
}

class CardException(val problem: CardProblem) : IOException(problem.detail)
