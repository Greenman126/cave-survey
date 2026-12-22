package cavesurvey.core.plot

import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.Extend
import cavesurvey.core.ShotExtend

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
    /** +1 when the walk from [from] to [to] runs right on the page, -1 left, 0 straight up or down. */
    val direction: Double = 1.0,
    /** True when one of the leg's shots has its extend set; false when it follows the passage. */
    val chosen: Boolean = false,
)

data class ProfileSplay(val from: String, val start: Sz, val end: Sz)

data class Profile(
    val stations: Map<String, Sz>,
    val legs: List<ProfileLeg>,
    val splays: List<ProfileSplay>,
)

/**
 * Unrolls the survey into an extended elevation: each leg keeps its true height change and is
 * laid flat by its horizontal length, starting from the first station the shots name. The
 * first leg runs right; a shot's extend ([Extend],
 * seen from the shot's from-station) turns its leg left, right or vertical, and legs with no
 * extend carry on the way the passage before them went. A leg that closes a loop is drawn
 * from its first station only, dashed, since one station can't sit in two places on the page.
 *
 * Survex's extend program replaces this along with cavern.
 */
object ExtendedProfile {
    fun unfold(layout: Layout, shots: List<Shot>): Profile {
        val byId = HashMap<Long, Shot>()
        for (s in shots) if (Extend.parse(s.extend) != null) byId[s.id] = s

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

        // Start where the survey starts: stations in the order the shots first name them, then
        // any others. Survex lists its stations in its own order, which could start mid-cave.
        val starts = LinkedHashSet<String>()
        for (s in shots) {
            if (s.deleted || ShotFlag.EXCLUDED in s.flags) continue
            s.from?.trim()?.takeIf { it in layout.stations }?.let { starts += it }
            if (s.isLeg) s.to!!.trim().takeIf { it in layout.stations }?.let { starts += it }
        }
        starts += layout.stations.keys

        for (start in starts) {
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
                    val chosen = extendDirection(l, at, byId)
                    val dir = chosen ?: direction[at] ?: 1.0
                    val here = place[at]!!
                    val there = Sz(here.s + dir * h, here.z + v.z)
                    if (next in place) {
                        legs += ProfileLeg(at, next, here, there, closesLoop = true, shotIds = l.shotIds,
                            direction = dir, chosen = chosen != null)
                    } else {
                        place[next] = there
                        direction[next] = if (dir == 0.0) (direction[at] ?: 1.0) else dir
                        if (h > 1e-9) heading[next] = v.x / h to v.y / h else heading[at]?.let { heading[next] = it }
                        if (heading[at] == null && h > 1e-9) heading[at] = v.x / h to v.y / h
                        legs += ProfileLeg(at, next, here, there, closesLoop = false, shotIds = l.shotIds,
                            direction = dir, chosen = chosen != null)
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

    /**
     * The direction of the leg walked from [at]: +1, -1 or 0 when one of its shots says right,
     * left or vertical (turned round when the shot was taken from the other end); null when
     * none says, so it follows the passage.
     */
    private fun extendDirection(l: PlotLeg, at: String, byId: Map<Long, Shot>): Double? {
        for (id in l.shotIds) {
            val s = byId[id] ?: continue
            val e = Extend.parse(s.extend) ?: continue
            return if (s.from?.trim() == at) e.sign else e.reversed().sign
        }
        return null
    }

    /**
     * Which way each leg shot runs on [profile], seen from the shot's own from-station, as the
     * shot list shows it. Shots that place no leg (splays, deleted or excluded shots) are left out.
     */
    fun shotDirections(profile: Profile, shots: List<Shot>): Map<Long, ShotExtend> {
        val byId = shots.associateBy { it.id }
        val out = HashMap<Long, ShotExtend>()
        for (l in profile.legs) for (id in l.shotIds) {
            val s = byId[id] ?: continue
            val walked = Extend.of(l.direction)
            out[id] = ShotExtend(if (s.from?.trim() == l.from) walked else walked.reversed(), l.chosen)
        }
        return out
    }
}
