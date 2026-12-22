// Copied from docs/REUSE.md ("geometry: paths, transforms and bounds") by ReuseGuideTest. Edit the guide, not this file.
@file:Suppress("UNUSED_VARIABLE", "UNUSED_PARAMETER", "unused", "UnusedImport")

package cavesurvey.core.reuse.examples.example2

import cavesurvey.core.geom.*

fun example(dir: java.io.File) {
    val wall = Path2(listOf(Seg.MoveTo(P2(0.0, 0.0)), Seg.CubicTo(P2(1.0, 0.0), P2(1.0, 1.0), P2(2.0, 1.0))))
    val box = wall.transform(Affine.translate(10.0, 0.0)).bounds()!!     // Box(left, top, right, bottom)
    check(box.left == 10.0 && box.right == 12.0)

    // Curves to polylines, then walk along one by distance.
    val line = wall.flatten(tolerance = 0.001).single()
    val along = Measure(line.points)
    val (middle, direction) = along.posTan(along.length / 2)!!
    println("length ${along.length}, middle $middle, heading ${Math.toDegrees(angleOf(direction))}°")
}
