package cavesurvey.core.sketch

import cavesurvey.core.Shot
import cavesurvey.core.SurveyInfo
import cavesurvey.core.plot.ExtendedProfile
import cavesurvey.core.survex.CavernLayout
import cavesurvey.core.survex.SurvexResult

/**
 * Where the survey's legs, splays and stations sit on a sketch page, in page metres with y
 * down: Survex's positions once it has run on these shots, the quick traverse until then.
 * The sketch screen and the sketch export both use this, so they agree.
 */
object SketchPlacement {
    class Placed(val frames: LegFrames, val centreline: SketchSvg.Centreline)

    fun place(view: SketchView, info: SurveyInfo, shots: List<Shot>, survex: SurvexResult?): Placed {
        val layout = CavernLayout(survex).layout(info, shots)
        return if (view == SketchView.PLAN) {
            val legs = layout.legs.map { P2(it.start.x, -it.start.y) to P2(it.end.x, -it.end.y) }
            val splays = layout.splays.map { P2(it.start.x, -it.start.y) to P2(it.end.x, -it.end.y) }
            val stations = layout.stations.values.map { it.name to P2(it.at.x, -it.at.y) }
            Placed(LegFrames.plan(layout), SketchSvg.Centreline(legs, splays, stations))
        } else {
            val p = ExtendedProfile.unfold(layout, shots)
            val legs = p.legs.map { P2(it.start.s, -it.start.z) to P2(it.end.s, -it.end.z) }
            val splays = p.splays.map { P2(it.start.s, -it.start.z) to P2(it.end.s, -it.end.z) }
            val stations = p.stations.map { (n, sz) -> n to P2(sz.s, -sz.z) }
            Placed(LegFrames.profile(p), SketchSvg.Centreline(legs, splays, stations))
        }
    }
}
