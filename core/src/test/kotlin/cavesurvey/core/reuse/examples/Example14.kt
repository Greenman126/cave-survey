// Copied from docs/REUSE.md ("backup: safe copies to a card or folder") by ReuseGuideTest. Edit the guide, not this file.
@file:Suppress("UNUSED_VARIABLE", "UNUSED_PARAMETER", "unused", "UnusedImport")

package cavesurvey.core.reuse.examples.example14

import cavesurvey.core.*
import cavesurvey.core.backup.*
import cavesurvey.core.store.SurveyLibrary
import java.io.File
import java.io.IOException

fun example(dir: java.io.File) {
    // A CardFolder on plain files.
    class FolderCard(private val root: File) : CardFolder {
        private fun f(path: String) = if (path.isEmpty()) root else File(root, path)
        override fun problem(): CardProblem? =
            if (root.isDirectory) null else CardProblem(CardTrouble.MISSING, "${root.path} is not there")
        override fun freeBytes(): Long? = root.usableSpace
        override fun dirs(path: String) = f(path).listFiles()?.filter { it.isDirectory }?.map { it.name }?.sorted() ?: emptyList()
        override fun files(path: String) = f(path).listFiles()?.filter { it.isFile }?.map { CardFile(it.name, it.length()) } ?: emptyList()
        override fun exists(path: String) = f(path).exists()
        override fun read(path: String) = f(path).readBytes()
        override fun create(path: String, bytes: ByteArray) {
            val file = f(path)
            if (file.exists()) throw IOException("$path already exists")
            java.io.FileOutputStream(file).use { it.write(bytes); it.fd.sync() }
        }
        override fun delete(path: String) { f(path).delete() }
        override fun rename(path: String, newName: String) {
            val from = f(path)
            if (!from.renameTo(File(from.parentFile, newName))) throw IOException("could not rename $path")
        }
        override fun mkdirs(path: String) { f(path).mkdirs() }
    }

    val library = SurveyLibrary(File(dir, "CaveSurvey"))
    val survey = library.create(SurveyInfo("Upper Passage"))
    survey.record(ShotKind.MANUAL, 4.31, 231.4, -12.6, from = "1", to = "2")

    val card = File(dir, "card").apply { mkdirs() }
    val backup = CardBackup(FolderCard(card))
    when (val r = backup.backup(survey.folder)) {
        is CardBackup.Result.Done -> println("copied ${r.files} files to ${r.dir}")
        is CardBackup.Result.Failed -> println("not copied: ${r.problem.detail}")
        else -> println(r)
    }
    backup.list().forEach { println("${it.dir}: ${it.name}") }
}
