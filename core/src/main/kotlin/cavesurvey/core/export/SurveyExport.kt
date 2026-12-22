package cavesurvey.core.export

import cavesurvey.core.Durable
import cavesurvey.core.Shot
import cavesurvey.core.SurveyInfo
import cavesurvey.core.SvxWriter
import java.io.File

/** The export formats, with the file each one makes. */
enum class ExportFormat(val label: String, val extension: String, val mimeType: String, val note: String) {
    CSV("Spreadsheet (CSV)", "csv", "text/csv", "Every shot as taken, splays included"),
    SURVEX("Survex", "svx", "text/plain", "Every shot, for Survex, Aven and TopoDroid"),
    WALLS("Walls", "srv", "text/plain", "Legs averaged with backsights; splays as wall shots"),
    COMPASS("Compass", "dat", "text/plain", "Legs averaged with backsights and LRUD; no splays"),
    SHEET("Survey sheet (PDF)", "pdf", "application/pdf", "Letter pages like a paper survey sheet; no splays"),
}

/** Makes export files from a survey's current shots. */
object SurveyExport {
    const val FOLDER = "export"

    fun bytes(format: ExportFormat, info: SurveyInfo, shots: List<Shot>, appVersion: String): ByteArray = when (format) {
        ExportFormat.CSV -> CsvExport.write(info, shots).toByteArray(Charsets.UTF_8)
        ExportFormat.SURVEX -> SvxWriter.write(info, shots, appVersion).toByteArray(Charsets.UTF_8)
        // Walls and Compass are Windows programs that read the Windows character set.
        ExportFormat.WALLS -> windows(WallsExport.write(ExportData(info, shots), appVersion))
        ExportFormat.COMPASS -> windows(CompassExport.write(ExportData(info, shots), appVersion))
        ExportFormat.SHEET -> SurveySheet.write(ExportData(info, shots), appVersion)
    }

    /** "Upper Passage 2026-12-21.csv": the survey's name made safe for any file system, and its date. */
    fun fileName(format: ExportFormat, info: SurveyInfo): String {
        val base = info.name.trim().map { if (it.isLetterOrDigit() || it in " -_.()") it else '_' }
            .joinToString("").trim(' ', '.').take(60).ifEmpty { "survey" }
        return "$base ${info.date}.${format.extension}"
    }

    /**
     * Writes the chosen formats into the survey folder's `export` folder, each safely (a full
     * new copy, then a rename), and returns the files.
     */
    fun writeAll(surveyFolder: File, formats: Collection<ExportFormat>, info: SurveyInfo, shots: List<Shot>,
                 appVersion: String): List<File> {
        val dir = File(surveyFolder, FOLDER)
        dir.mkdirs()
        return formats.map { f ->
            val file = File(dir, fileName(f, info))
            Durable.replace(file, bytes(f, info, shots, appVersion))
            file
        }
    }

    private fun windows(text: String): ByteArray {
        val cs = charset("windows-1252")
        val enc = cs.newEncoder()
        val sb = StringBuilder(text.length)
        for (c in text) sb.append(if (enc.canEncode(c)) c else '?')
        return sb.toString().toByteArray(cs)
    }
}
