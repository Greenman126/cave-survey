// Copied from docs/REUSE.md ("survey-sheet: printable notes sheet") by ReuseGuideTest. Edit the guide, not this file.
@file:Suppress("UNUSED_VARIABLE", "UNUSED_PARAMETER", "unused", "UnusedImport")

package cavesurvey.core.reuse.examples.example10

import cavesurvey.core.*
import cavesurvey.core.formats.ExportData
import cavesurvey.core.sheet.SurveySheet
import java.io.File

fun example(dir: java.io.File) {
    val t = java.time.Instant.now()
    val shots = listOf(Shot(1, t, ShotKind.MANUAL, "1", "2", 4.31, 231.4, -12.6, roll = null, source = null,
        index = null, comment = "start at the gate", flags = emptySet(), extend = null, deleted = false))
    val info = SurveyInfo("Upper Passage", team = "A. Caver, B. Caver", lengthUnit = Lengths.METRES)
    File(dir, "sheet.pdf").writeBytes(SurveySheet.write(ExportData(info, shots), appVersion = "1.0"))
}
