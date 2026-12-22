// Copied from docs/REUSE.md ("survey-formats: import and export") by ReuseGuideTest. Edit the guide, not this file.
@file:Suppress("UNUSED_VARIABLE", "UNUSED_PARAMETER", "unused", "UnusedImport")

package cavesurvey.core.reuse.examples.example5

import cavesurvey.core.*
import cavesurvey.core.formats.*
import cavesurvey.core.importer.*

fun example(dir: java.io.File) {
    val svx = """
        *begin entrance
        *data normal from to tape compass clino
        1 2 4.31 231.4 -12.6
        2 3 6.02 198.0 -3.5
        *end entrance
    """.trimIndent()

    // Import: the format is found from the name and the contents.
    val result = SurveyImport.read("cave.svx", svx.toByteArray())
    val imported = result.surveys.single()
    println("${result.format.label}: ${imported.legCount} legs; notes: ${imported.notes}")

    // Exports work on shots, so make shots from the imported readings.
    val t = java.time.Instant.now()
    val shots = imported.shots.mapIndexed { i, s ->
        Shot(i.toLong() + 1, t, ShotKind.MANUAL, s.from, s.to, s.distance, s.azimuth, s.clino,
            roll = null, source = null, index = null, comment = s.comment, flags = s.flags,
            extend = s.extend, deleted = false)
    }
    val info = imported.info
    val survex: String = SvxWriter.write(info, shots)
    val csv: String = CsvExport.write(info, shots)
    val data = ExportData(info, shots)                      // legs merged, LRUD from splays
    val compass: String = CompassExport.write(data, appVersion = "1.0")
    val walls: String = WallsExport.write(data, appVersion = "1.0")
    check(data.legs.size == 2 && survex.contains("4.31"))
}
