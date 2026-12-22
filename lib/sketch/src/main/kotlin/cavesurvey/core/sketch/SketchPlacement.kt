package cavesurvey.core.sketch

import cavesurvey.core.Shot
import cavesurvey.core.SurveyInfo
import cavesurvey.core.plot.ExtendedProfile
import cavesurvey.core.plot.Layout
import cavesurvey.core.plot.Profile
import cavesurvey.core.plot.ProjectedProfile
import cavesurvey.core.survex.CavernLayout
import cavesurvey.core.survex.SurvexResult
import cavesurvey.core.geom.P2

/**
 * Where the survey's legs, splays and stations sit on a sketch page, in page metres with y
 * down: Survex's positions once it has run on these shots, the quick traverse until then.
 * The sketch screen and the sketch export both use this, so they agree.
 */
object SketchPlacement {
    /** [layout] is the station positions the view was worked out from. */
    class Placed(val frames: LegFrames, val centreline: SketchSvg.Centreline, val layout: Layout = Layout.EMPTY)

    /**
     * [facing] is the bearing the projected profile looks along; when it is null the best
     * broadside bearing is used ([ProjectedProfile.bestFacing]). The other views ignore it.
     */
    fun place(view: SketchView, info: SurveyInfo, shots: List<Shot>, survex: SurvexResult?, facing: Double? = null): Placed {
        val layout = CavernLayout(survex).layout(info, shots)
        return if (view == SketchView.PLAN) {
            val legs = layout.legs.map { P2(it.start.x, -it.start.y) to P2(it.end.x, -it.end.y) }
            val splays = layout.splays.map { P2(it.start.x, -it.start.y) to P2(it.end.x, -it.end.y) }
            val stations = layout.stations.values.map { it.name to P2(it.at.x, -it.at.y) }
            Placed(LegFrames.plan(layout), SketchSvg.Centreline(legs, splays, stations), layout)
        } else {
            val p: Profile = if (view == SketchView.PROJECTED) ProjectedProfile.project(layout, facing ?: ProjectedProfile.bestFacing(layout))
                else ExtendedProfile.unfold(layout, shots)
            val legs = p.legs.map { P2(it.start.s, -it.start.z) to P2(it.end.s, -it.end.z) }
            val splays = p.splays.map { P2(it.start.s, -it.start.z) to P2(it.end.s, -it.end.z) }
            val stations = p.stations.map { (n, sz) -> n to P2(sz.s, -sz.z) }
            Placed(LegFrames.profile(p, mirror = view != SketchView.PROJECTED), SketchSvg.Centreline(legs, splays, stations), layout)
        }
    }
}
