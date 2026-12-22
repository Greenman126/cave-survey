// Copied from docs/REUSE.md ("export: sketch PDF and SVG, and everything at once") by ReuseGuideTest. Edit the guide, not this file.
@file:Suppress("UNUSED_VARIABLE", "UNUSED_PARAMETER", "unused", "UnusedImport")

package cavesurvey.core.reuse.examples.example12

import cavesurvey.core.*
import cavesurvey.core.export.*
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.*
import cavesurvey.core.store.SurveyFolder
import java.io.File

fun example(dir: java.io.File) {
    val survey = SurveyFolder.create(File(dir, "upper"), SurveyInfo("Upper Passage", lengthUnit = Lengths.METRES))
    survey.record(ShotKind.MANUAL, 10.0, 90.0, 0.0, from = "1", to = "2")
    val store = SketchStore.open(survey.folder, SketchView.PLAN)
    store.commit(listOf(SketchOp.Add(LineItem(store.newId(), "wall", Ink(), listOf(Node(P2(0.0, -1.0)), Node(P2(10.0, -1.0)))))))

    // Every scrap of one view, on the survey's current station positions.
    val drawing = SketchDrawing.load(survey.folder, SketchView.PLAN, survey.info, survey.shots, survex = null) ?: return
    File(dir, "plan.pdf").writeBytes(SketchPdf.write(listOf(drawing), survey.info, appVersion = "1.0"))
    File(dir, "plan.svg").writeText(SketchSvgExport.write(drawing, survey.info, appVersion = "1.0"))

    // Or every format into the survey's exports/ folder.
    val files = SurveyExport.writeAll(survey.folder, ExportFormat.entries.filter { !it.sketch },
        survey.info, survey.shots, appVersion = "1.0")
    println(files.map { it.name })
}
