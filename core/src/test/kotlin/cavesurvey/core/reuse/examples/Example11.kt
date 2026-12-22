// Copied from docs/REUSE.md ("sketch: draw, store and render sketches") by ReuseGuideTest. Edit the guide, not this file.
@file:Suppress("UNUSED_VARIABLE", "UNUSED_PARAMETER", "unused", "UnusedImport")

package cavesurvey.core.reuse.examples.example11

import cavesurvey.core.*
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.*
import cavesurvey.core.store.SurveyFolder
import java.io.File

fun example(dir: java.io.File) {
    val survey = SurveyFolder.create(File(dir, "upper"), SurveyInfo("Upper Passage"))
    val store = SketchStore.open(survey.folder, SketchView.PLAN)    // sketches/plan-1.log and .svg

    // A finger or pen stroke, in page metres (y down), turned into a smooth line.
    val stroke = (0..40).map { i -> P2(i * 0.05, Math.sin(i / 6.0) * 0.4) }
    val nodes = StrokeFilter.apply(stroke, LineStyle.SMOOTH) ?: return
    store.commit(listOf(SketchOp.Add(LineItem(store.newId(), "wall", Ink(), nodes))))
    store.commit(listOf(SketchOp.Add(PointItem(store.newId(), "stalactite", Ink(), Node(P2(1.0, 0.5))))))
    store.undo()                                                    // takes the stalactite away

    // Render to marks (filled and stroked paths, text) for any canvas.
    val renderer = SketchRenderer()
    for (item in store.all) for (mark in renderer.render(item)) when (mark) {
        is Mark.Stroke -> println("stroke ${mark.path.flatten().size} pieces, width ${mark.width}")
        is Mark.Fill -> println("fill")
        is Mark.Text -> println("text ${mark.text}")
    }
    store.snapshot(renderer)                                        // the SVG snapshot, viewable in a browser
}
