package cavesurvey.core.plot

import cavesurvey.core.Shot

/** A point on the extended profile: [s] metres along the unrolled passage, [z] metres up. */
data class Sz(val s: Double, val z: Double)

data class ProfileLeg(
    val from: String,
    val to: String,
    val start: Sz,
    val end: Sz,
    val closesLoop: Boolean,
    /** The shots the leg was worked out from, as in [PlotLeg]; the sketch ties strokes to them. */
    val shotIds: List<Long> = emptyList(),
)

data class ProfileSplay(val from: String, val start: Sz, val end: Sz)

data class Profile(
    val stations: Map<String, Sz>,
    val legs: List<ProfileLeg>,
    val splays: List<ProfileSplay>,
)

/**
 * Unrolls the survey into an extended elevation: each leg keeps its true height change and is
 * laid flat by its horizontal length, running right unless a shot's extend says otherwise.
 * A leg that closes a loop is drawn from its first station only, dashed, since one station
 * can't sit in two places on the page.
 *
 * Survex's extend program replaces this along with cavern.
 */
object ExtendedProfile {
    fun unfold(layout: Layout, shots: List<Shot>): Profile {
        val extendOf = HashMap<Long, String>()
        for (s in shots) s.extend?.lowercase()?.let { extendOf[s.id] = it }

        val adjacent = HashMap<String, MutableList<PlotLeg>>()
        for (l in layout.legs) {
            adjacent.getOrPut(l.from) { ArrayList() } += l
            adjacent.getOrPut(l.to) { ArrayList() } += l
        }
        val place = LinkedHashMap<String, Sz>()
        val direction = HashMap<String, Double>() // +1 right, -1 left, as the walk arrived
        val heading = HashMap<String, Pair<Double, Double>>() // horizontal unit vector the walk arrived on
        val used = HashSet<PlotLeg>()
        val legs = ArrayList<ProfileLeg>()
        var nextStart = 0.0

        for (start in layout.stations.keys) {
            if (start in place) continue
            val z0 = layout.stations[start]!!.at.z
            place[start] = Sz(nextStart, z0)
            direction[start] = 1.0
            // Depth first, so a passage is unrolled to its end before its side branches.
            val stack = ArrayDeque<String>()
            stack.addLast(start)
            while (stack.isNotEmpty()) {
                val at = stack.removeLast()
                for (l in adjacent[at].orEmpty().asReversed()) {
                    if (!used.add(l)) continue
                    val forward = l.from == at
                    val next = if (forward) l.to else l.from
                    val v = if (forward) l.end - l.start else l.start - l.end
                    val h = v.horizontal
                    val dir = extendDirection(l, extendOf) ?: direction[at] ?: 1.0
                    val here = place[at]!!
                    val there = Sz(here.s + dir * h, here.z + v.z)
                    if (next in place) {
                        legs += ProfileLeg(at, next, here, there, closesLoop = true, shotIds = l.shotIds)
                    } else {
                        place[next] = there
                        direction[next] = if (dir == 0.0) (direction[at] ?: 1.0) else dir
                        if (h > 1e-9) heading[next] = v.x / h to v.y / h else heading[at]?.let { heading[next] = it }
                        if (heading[at] == null && h > 1e-9) heading[at] = v.x / h to v.y / h
                        legs += ProfileLeg(at, next, here, there, closesLoop = false, shotIds = l.shotIds)
                        stack.addLast(next)
                    }
                }
            }
            nextStart = place.values.maxOf { it.s } + 10.0
        }

        val splays = layout.splays.mapNotNull { sp ->
            val at = place[sp.from] ?: return@mapNotNull null
            val v = sp.end - sp.start
            val (hx, hy) = heading[sp.from] ?: (1.0 to 0.0)
            val along = (v.x * hx + v.y * hy) * (direction[sp.from] ?: 1.0)
            ProfileSplay(sp.from, at, Sz(at.s + along, at.z + v.z))
        }
        return Profile(place, legs, splays)
    }

    /** +1, -1 or 0 when a shot of this leg says right, left or vertical; null when none says. */
    private fun extendDirection(l: PlotLeg, extendOf: Map<Long, String>): Double? {
        for (id in l.shotIds) {
            when (extendOf[id]) {
                "right", "r", "eright" -> return 1.0
                "left", "l", "eleft" -> return -1.0
                "vertical", "v" -> return 0.0
            }
        }
        return null
    }
}
