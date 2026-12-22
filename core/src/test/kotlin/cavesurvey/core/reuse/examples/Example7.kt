// Copied from docs/REUSE.md ("survex: loop closure with Survex cavern") by ReuseGuideTest. Edit the guide, not this file.
@file:Suppress("UNUSED_VARIABLE", "UNUSED_PARAMETER", "unused", "UnusedImport")

package cavesurvey.core.reuse.examples.example7

import cavesurvey.core.*
import cavesurvey.core.survex.*
import java.io.File

fun example(dir: java.io.File) {
    // You need a cavern program and Survex's message files. This repository builds one for
    // your computer with ./gradlew :lib:survex:buildHostCavern (lib/survex/build/cavern-host/cavern);
    // the message files are in survex/assets/survex.
    // (The guide's own test passes the built one in as the system property cavern.exe.)
    val cavern = Cavern(File(System.getProperty("cavern.exe", "/usr/bin/cavern")),
        File(System.getProperty("survex.lib", "/usr/share/survex")), File(dir, "cavern-runs"))
    val problem = cavern.unavailableReason()
    if (problem != null) { println(problem); return }

    val t = java.time.Instant.now()
    fun leg(id: Long, from: String, to: String, d: Double, az: Double, cl: Double) =
        Shot(id, t, ShotKind.MANUAL, from, to, d, az, cl, roll = null, source = null, index = null,
            comment = null, flags = emptySet(), extend = null, deleted = false)
    val shots = listOf(leg(1, "1", "2", 10.0, 0.0, 0.0), leg(2, "2", "3", 10.0, 90.0, 0.0),
        leg(3, "3", "1", 14.3, 225.0, 0.0))
    val result = cavern.process(SurveyInfo("Loop", lengthUnit = Lengths.METRES), shots)
    if (result.processed) result.loops.forEach { println("${it.stations}: ${it.percent}% misclosure") }
    else println(result.problem ?: result.messages.joinToString())

    // Positions with the loop closed, in the same form as plot's SimpleTraverse.
    val layout = CavernLayout(result).layout(SurveyInfo("Loop"), shots)
}
