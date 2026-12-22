package cavesurvey.core.store

import java.io.File
import cavesurvey.core.SurveyInfo
import cavesurvey.core.durable.Durable

/** Reads and writes `survey.txt`, falling back to the newest good backup if it is damaged. */
class SurveyInfoFile(private val folder: File) {
    companion object {
        const val NAME = "survey.txt"
        const val HEADER = SurveyInfo.HEADER
    }

    val file get() = File(folder, NAME)
    private val backups get() = File(folder, SurveyFolder.BACKUPS)

    fun write(info: SurveyInfo) =
        Durable.replace(file, info.toText().toByteArray(Charsets.UTF_8), backupDir = backups)

    data class Loaded(val info: SurveyInfo?, val fromBackup: File?, val problem: String?)

    fun read(): Loaded {
        val main = file
        val problem = when {
            !main.exists() -> "survey.txt is missing"
            else -> SurveyInfo.parse(main.readBytes())?.let { return Loaded(it, null, null) }
                ?: "survey.txt is damaged"
        }
        for (b in Durable.backupsOf(NAME, backups).asReversed()) {
            val info = SurveyInfo.parse(b.readBytes())
            if (info != null) return Loaded(info, b, problem)
        }
        return Loaded(null, null, problem)
    }
}
