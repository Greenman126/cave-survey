// Copied from docs/REUSE.md ("plot: station positions and profiles") by ReuseGuideTest. Edit the guide, not this file.
@file:Suppress("UNUSED_VARIABLE", "UNUSED_PARAMETER", "unused", "UnusedImport")

package cavesurvey.core.reuse.examples.example6

import cavesurvey.core.*
import cavesurvey.core.plot.*

fun example(dir: java.io.File) {
    val t = java.time.Instant.now()
    fun leg(id: Long, from: String, to: String, d: Double, az: Double, cl: Double) =
        Shot(id, t, ShotKind.MANUAL, from, to, d, az, cl, roll = null, source = null, index = null,
            comment = null, flags = emptySet(), extend = null, deleted = false)
    val shots = listOf(leg(1, "1", "2", 10.0, 0.0, 0.0), leg(2, "2", "3", 10.0, 90.0, -30.0))
    val info = SurveyInfo("Test", lengthUnit = Lengths.METRES)

    val layout = SimpleTraverse.layout(info, shots)          // positions in metres: east, north, up
    val p3 = layout.stations.getValue("3").at
    check(Math.abs(p3.x - 8.66) < 0.01 && Math.abs(p3.y - 10.0) < 0.01 && Math.abs(p3.z + 5.0) < 0.01)

    val extended = ExtendedProfile.unfold(layout, shots)     // unrolled profile
    val facing = ProjectedProfile.bestFacing(layout)
    val projected = ProjectedProfile.project(layout, facing) // seen from a bearing
    println("extended ${extended.legs.size} legs, projected facing ${bearingLabel(facing)}")
}
