// Copied from docs/REUSE.md ("stats: survey statistics") by ReuseGuideTest. Edit the guide, not this file.
@file:Suppress("UNUSED_VARIABLE", "UNUSED_PARAMETER", "unused", "UnusedImport")

package cavesurvey.core.reuse.examples.example8

import cavesurvey.core.*
import cavesurvey.core.stats.*

fun example(dir: java.io.File) {
    val t = java.time.Instant.now()
    fun leg(id: Long, from: String, to: String, d: Double, az: Double, cl: Double) =
        Shot(id, t, ShotKind.MANUAL, from, to, d, az, cl, roll = null, source = null, index = null,
            comment = null, flags = emptySet(), extend = null, deleted = false)
    val info = SurveyInfo("Test", lengthUnit = Lengths.FEET)
    val shots = listOf(leg(1, "1", "2", 30.0, 0.0, -10.0), leg(2, "2", "3", 25.0, 80.0, -40.0))

    val s = SurveyStats.of(info, shots)          // pass a SurvexResult to use loop-closed positions
    println("length ${StatsFormat.length(s.length, info.lengthUnit)}, ${s.legs} legs, ${s.stations} stations")
    val total = StatsTotals.of(listOf(s, s))
}
