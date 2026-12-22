package cavesurvey.core.export

import cavesurvey.core.durable.Durable
import cavesurvey.core.Lrud
import cavesurvey.core.Shot
import cavesurvey.core.SurveyInfo
import cavesurvey.core.formats.SvxWriter
import java.io.File
import cavesurvey.core.formats.CompassExport
import cavesurvey.core.formats.CsvExport
import cavesurvey.core.formats.ExportData
import cavesurvey.core.formats.WallsExport
import cavesurvey.core.sheet.SurveySheet

/** The export formats, with the file each one makes. Sketch formats need a drawn sketch. */
enum class ExportFormat(val label: String, val extension: String, val mimeType: String, val note: String, val sketch: Boolean = false) {
    CSV("Spreadsheet (CSV)", "csv", "text/csv", "Every shot as taken, splays included"),
    SURVEX("Survex", "svx", "text/plain", "Every shot, for Survex, Aven and TopoDroid"),
    WALLS("Walls", "srv", "text/plain", "Legs averaged with backsights, LRUD, and splays as wall shots"),
    COMPASS("Compass", "dat", "text/plain", "Legs averaged with backsights and LRUD; no splays"),
    SHEET("Survey sheet (PDF)", "pdf", "application/pdf", "Letter pages like a paper survey sheet; no splays"),
    SKETCH_PDF("Sketches (PDF)", "pdf", "application/pdf", "Plan and profile on letter pages at the drawing scale, with grid and scale bar", sketch = true),
    SKETCH_SVG("Sketches (SVG)", "svg", "image/svg+xml", "Plan and profile at true scale, for finishing in Inkscape or Illustrator", sketch = true),
}

/** Makes export files from a survey's current shots. */
object SurveyExport {
    const val FOLDER = "export"

    /** [lruds] are the passage sizes typed in by station; the rest are estimated from the splays. */
    fun bytes(format: ExportFormat, info: SurveyInfo, shots: List<Shot>, appVersion: String,
              lruds: Map<String, Lrud> = emptyMap()): ByteArray = when (format) {
        ExportFormat.CSV -> CsvExport.write(info, shots).toByteArray(Charsets.UTF_8)
        ExportFormat.SURVEX -> SvxWriter.write(info, shots, appVersion).toByteArray(Charsets.UTF_8)
        // Walls and Compass are Windows programs that read the Windows character set.
        ExportFormat.WALLS -> windows(WallsExport.write(ExportData(info, shots, lruds), appVersion))
        ExportFormat.COMPASS -> windows(CompassExport.write(ExportData(info, shots, lruds), appVersion))
        ExportFormat.SHEET -> SurveySheet.write(ExportData(info, shots, lruds), appVersion)
        ExportFormat.SKETCH_PDF, ExportFormat.SKETCH_SVG -> throw IllegalArgumentException("sketch formats are made by sketchFiles")
    }

    /**
     * The sketch files: one PDF with every view's pages, or one SVG per view. Nothing when no
     * view has anything drawn.
     */
    fun sketchFiles(format: ExportFormat, info: SurveyInfo, sketches: List<SketchDrawing>, appVersion: String): List<Pair<String, ByteArray>> {
        if (sketches.isEmpty()) return emptyList()
        return when (format) {
            ExportFormat.SKETCH_PDF -> listOf(fileName(format, info, "sketches") to SketchPdf.write(sketches, info, appVersion))
            ExportFormat.SKETCH_SVG -> sketches.map {
                fileName(format, info, if (it.view == cavesurvey.core.sketch.SketchView.PROJECTED) "projected profile" else it.view.word) to SketchSvgExport.write(it, info, appVersion).toByteArray(Charsets.UTF_8)
            }
            else -> throw IllegalArgumentException("$format is not a sketch format")
        }
    }

    /**
     * "Upper Passage 2026-12-21.csv", "Upper Passage 2026-12-21 plan.svg": the survey's name
     * made safe for any file system, its date and what the file holds.
     */
    fun fileName(format: ExportFormat, info: SurveyInfo, what: String? = null): String {
        val base = info.name.trim().map { if (it.isLetterOrDigit() || it in " -_.()") it else '_' }
            .joinToString("").trim(' ', '.').take(60).ifEmpty { "survey" }
        return "$base ${info.date}${what?.let { " $it" } ?: ""}.${format.extension}"
    }

    /**
     * Writes the chosen formats into the survey folder's `export` folder, each safely (a full
     * new copy, then a rename), and returns the files.
     */
    fun writeAll(surveyFolder: File, formats: Collection<ExportFormat>, info: SurveyInfo, shots: List<Shot>,
                 appVersion: String, sketches: List<SketchDrawing> = emptyList(),
                 lruds: Map<String, Lrud> = emptyMap()): List<File> {
        val dir = File(surveyFolder, FOLDER)
        dir.mkdirs()
        return formats.flatMap { f ->
            val made = if (f.sketch) sketchFiles(f, info, sketches, appVersion)
            else listOf(fileName(f, info) to bytes(f, info, shots, appVersion, lruds))
            made.map { (name, bytes) -> File(dir, name).also { Durable.replace(it, bytes) } }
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
