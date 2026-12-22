package cavesurvey.core.survex

import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.SurveyInfo
import cavesurvey.core.SvxWriter
import cavesurvey.core.plot.Layout
import cavesurvey.core.plot.Misclosure
import cavesurvey.core.plot.PlotLeg
import cavesurvey.core.plot.PlotSplay
import cavesurvey.core.plot.PlotStation
import cavesurvey.core.plot.SimpleTraverse
import cavesurvey.core.plot.SurveyLayout
import cavesurvey.core.plot.Xyz
import kotlin.math.cos
import kotlin.math.sin

/**
 * Station positions from Survex's cavern, for the lineplot. Uses [result] only while it was
 * made from exactly the shots being drawn; otherwise (cavern not run yet, still running, or
 * unable to run) it falls back to [SimpleTraverse], and says so in the method label.
 *
 * Stations cavern couldn't place, such as a piece not joined to the rest, keep the simple
 * traverse's position and are listed in the notes.
 */
class CavernLayout(private val result: SurvexResult?, private val appVersion: String = "dev") : SurveyLayout {
    companion object {
        const val METHOD = "Survex cavern (loops adjusted)"
    }

    override fun layout(info: SurveyInfo, shots: List<Shot>): Layout {
        val traverse = SimpleTraverse.layout(info, shots)
        val r = result
        val current = r != null && r.svxText == runCatching { SvxWriter.build(info, shots, appVersion).text }.getOrNull()
        if (r == null || !current || !r.processed) {
            val why = when {
                r == null || !current -> "Survex is working it out"
                else -> r.problem ?: "Survex found errors"
            }
            return traverse.copy(method = "${SimpleTraverse.METHOD}; $why")
        }

        val pos = LinkedHashMap<String, Xyz>()
        for ((name, p) in r.stations) pos[name] = Xyz(p.x, p.y, p.z)
        val missing = traverse.stations.keys.filter { it !in pos }
        for (name in missing) pos[name] = traverse.stations[name]!!.at

        val lengthFactor = if (info.lengthUnit == "feet") 0.3048 else 1.0
        val angleFactor = if (info.angleUnit == "grads") 0.9 else 1.0
        val declination = info.declination ?: 0.0
        fun vector(s: Shot): Xyz {
            val d = s.distance * lengthFactor
            val az = Math.toRadians(s.azimuth * angleFactor + declination)
            val inc = Math.toRadians(s.clino * angleFactor)
            val h = d * cos(inc)
            return Xyz(h * sin(az), h * cos(az), d * sin(inc))
        }

        val live = shots.filter {
            !it.deleted && ShotFlag.EXCLUDED !in it.flags && !it.from.isNullOrBlank() &&
                it.distance.isFinite() && it.azimuth.isFinite() && it.clino.isFinite()
        }
        class Group(val a: String, val b: String) {
            val ids = ArrayList<Long>()
            var surface = false
            var duplicate = false
        }
        val groups = LinkedHashMap<Pair<String, String>, Group>()
        for (s in live.filter { it.isLeg }) {
            val from = s.from!!.trim()
            val to = s.to!!.trim()
            if (from == to) continue
            val key = if (from < to) from to to else to to from
            val g = groups.getOrPut(key) { Group(key.first, key.second) }
            g.ids += s.id
            if (ShotFlag.SURFACE in s.flags) g.surface = true
            if (ShotFlag.DUPLICATE in s.flags) g.duplicate = true
        }
        val legs = groups.values.mapNotNull { g ->
            val a = pos[g.a] ?: return@mapNotNull null
            val b = pos[g.b] ?: return@mapNotNull null
            PlotLeg(g.a, g.b, a, b, g.ids, g.surface, g.duplicate)
        }
        val splays = live.filter { it.isSplay }.mapNotNull { s ->
            val at = pos[s.from!!.trim()] ?: return@mapNotNull null
            PlotSplay(s.from.trim(), at, at + vector(s), s.id)
        }

        val misclosures = r.loops.map { loop ->
            val first = loop.stations.firstOrNull() ?: "?"
            val last = loop.stations.lastOrNull() ?: "?"
            // A simple loop starts and ends at the same station: name the leg that closed it.
            val other = if (last == first && loop.stations.size > 2) loop.stations[loop.stations.size - 2] else last
            Misclosure(first, other, Xyz(loop.moved, 0.0, 0.0), loop.length)
        }

        val notes = ArrayList<String>()
        if (missing.isNotEmpty()) {
            val shown = missing.take(6).joinToString(", ") + if (missing.size > 6) " and ${missing.size - 6} more" else ""
            notes += "Survex couldn't place ${missing.size} station${if (missing.size == 1) "" else "s"} ($shown); " +
                "they are drawn from the simple traverse, unadjusted."
        }
        val warnings = r.warnings.size
        if (warnings > 0) notes += "Survex gave $warnings warning${if (warnings == 1) "" else "s"}; see Survex on the shot list."

        return Layout(
            stations = pos.mapValues { (name, at) -> PlotStation(name, at) },
            legs = legs,
            splays = splays,
            origin = r.fixedStation ?: traverse.origin,
            misclosures = misclosures,
            notes = notes,
            method = METHOD,
        )
    }
}
