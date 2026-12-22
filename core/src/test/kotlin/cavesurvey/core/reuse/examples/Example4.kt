// Copied from docs/REUSE.md ("survey-store: a survey on disk") by ReuseGuideTest. Edit the guide, not this file.
@file:Suppress("UNUSED_VARIABLE", "UNUSED_PARAMETER", "unused", "UnusedImport")

package cavesurvey.core.reuse.examples.example4

import cavesurvey.core.*
import cavesurvey.core.store.*
import java.io.File

fun example(dir: java.io.File) {
    val library = SurveyLibrary(File(dir, "CaveSurvey"))
    val survey = library.create(SurveyInfo("Upper Passage", lengthUnit = Lengths.METRES))

    when (val r = survey.record(ShotKind.MANUAL, 4.31, 231.4, -12.6, from = "1", to = "2")) {
        is RecordResult.Saved -> println("saved shot ${r.shot.id}")        // on disk and synced
        is RecordResult.Pending -> println("held in memory: ${r.error.message}; call retryPending()")
        is RecordResult.Duplicate -> println("an instrument sent ${r.key} twice")
    }
    survey.record(ShotKind.SHOT, 1.2, 140.0, 0.0, from = "2")             // a splay
    survey.edit(survey.shots.first().id, mapOf("comment" to "tight crawl"))
    survey.setLrud("2", Lrud(0.5, 1.0, 2.0, 0.3))

    // Survey.svx is rewritten a moment after each change; flush before reading it yourself.
    survey.flushSvx()
    println(File(survey.folder, "survey.svx").readText())

    // Open it again later, as after a restart.
    val again = library.open(survey.folder)
    check(again.shots.size == 2 && again.info.name == "Upper Passage")
    check(library.list().single().name == "Upper Passage")
}
