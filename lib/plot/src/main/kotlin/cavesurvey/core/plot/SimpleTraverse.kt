package cavesurvey.core.plot

import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.SurveyInfo
import kotlin.math.cos
import kotlin.math.sin

/**
 * Places stations by walking the legs out from the first station, the way a hand-drawn
 * lineplot is made. Loops are not adjusted: when a walk comes back to a station that already
 * has a place, the miss is reported and the closing leg is drawn to where the station already is.
 *
 * This stands in for Survex's cavern, which comes to the phone in a later phase.
 *
 * - Deleted and excluded shots are left out. Duplicate and surface legs are used for positions.
 * - Several shots between the same two stations (a BRIC4 leg is three) are averaged.
 * - Units, grads and magnetic declination follow the survey's settings, as in survey.svx.
 * - Stations not joined to the first one are drawn as a separate piece 10 m east of the rest.
 */
object SimpleTraverse : SurveyLayout {
    const val METHOD = "simple traverse (loops not adjusted)"
    private const val PIECE_GAP = 10.0

    private class Group(val a: String, val b: String) {
        var sum = Xyz.ZERO
        var count = 0
        val ids = ArrayList<Long>()
        var surface = false
        var duplicate = false
        val vec: Xyz get() = sum * (1.0 / count)
        fun other(s: String) = if (s == a) b else a
        /** The leg's vector walked from [s] to the other end. */
        fun from(s: String) = if (s == a) vec else vec * -1.0
    }

    override fun layout(info: SurveyInfo, shots: List<Shot>): Layout {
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
        val notes = ArrayList<String>()

        // Legs, grouped by the pair of stations they join.
        val groups = LinkedHashMap<Pair<String, String>, Group>()
        var selfLegs = 0
        for (s in live.filter { it.isLeg }) {
            val from = s.from!!.trim()
            val to = s.to!!.trim()
            if (from == to) { selfLegs++; continue }
            val key = if (from < to) from to to else to to from
            val g = groups.getOrPut(key) { Group(key.first, key.second) }
            val v = vector(s)
            g.sum += if (from == g.a) v else v * -1.0
            g.count++
            g.ids += s.id
            if (ShotFlag.SURFACE in s.flags) g.surface = true
            if (ShotFlag.DUPLICATE in s.flags) g.duplicate = true
        }
        if (selfLegs > 0) notes += "${count(selfLegs, "leg")} from a station to itself left out."

        val adjacent = HashMap<String, MutableList<Group>>()
        for (g in groups.values) {
            adjacent.getOrPut(g.a) { ArrayList() } += g
            adjacent.getOrPut(g.b) { ArrayList() } += g
        }

        // Every station in the order the shots first name it.
        val order = LinkedHashSet<String>()
        for (s in live) {
            order += s.from!!.trim()
            if (s.isLeg) order += s.to!!.trim()
        }

        val pos = LinkedHashMap<String, Xyz>()
        val parent = HashMap<String, String>()
        val depth = HashMap<String, Double>() // distance walked from the piece's start
        val used = HashSet<Group>()
        val misclosures = ArrayList<Misclosure>()
        val separate = ArrayList<String>()
        var origin: String? = null

        for (start in order) {
            if (start in pos) continue
            val piece = ArrayList<String>()
            val local = HashMap<String, Xyz>()
            local[start] = Xyz.ZERO
            depth[start] = 0.0
            piece += start
            val queue = ArrayDeque<String>()
            queue += start
            val pieceMisses = ArrayList<Triple<Group, String, Xyz>>()
            while (queue.isNotEmpty()) {
                val at = queue.removeFirst()
                for (g in adjacent[at].orEmpty()) {
                    if (!used.add(g)) continue
                    val next = g.other(at)
                    val expected = local[at]!! + g.from(at)
                    val placed = local[next]
                    if (placed == null) {
                        local[next] = expected
                        parent[next] = at
                        depth[next] = depth[at]!! + g.vec.length
                        piece += next
                        queue += next
                    } else {
                        pieceMisses += Triple(g, at, expected - placed)
                    }
                }
            }
            // Shift a second or later piece clear of what is already drawn.
            val shift = if (origin == null) {
                origin = start
                Xyz.ZERO
            } else {
                separate += piece
                val maxX = pos.values.maxOf { it.x }
                val minX = local.values.minOf { it.x }
                Xyz(maxX - minX + PIECE_GAP, 0.0, 0.0)
            }
            for (name in piece) pos[name] = local[name]!! + shift
            for ((g, at, error) in pieceMisses) {
                misclosures += Misclosure(at, g.other(at), error, loopLength(at, g.other(at), parent, depth) + g.vec.length)
            }
        }
        if (separate.isNotEmpty()) {
            val shown = separate.take(6).joinToString(", ") + if (separate.size > 6) " and ${separate.size - 6} more" else ""
            notes += "${count(separate.size, "station")} not joined to station $origin by any leg ($shown), " +
                "drawn ${PIECE_GAP.toInt()} m to the east."
        }

        val legs = groups.values.map { g ->
            PlotLeg(g.a, g.b, pos[g.a]!!, pos[g.b]!!, g.ids, g.surface, g.duplicate)
        }
        val splays = live.filter { it.isSplay }.map { s ->
            val at = pos[s.from!!.trim()]!!
            PlotSplay(s.from!!.trim(), at, at + vector(s), s.id)
        }
        return Layout(
            stations = pos.mapValues { (name, at) -> PlotStation(name, at) },
            legs = legs,
            splays = splays,
            origin = origin,
            misclosures = misclosures,
            notes = notes,
            method = METHOD,
        )
    }

    /** Length of the walked path between two stations of one piece, through their common start. */
    private fun loopLength(a: String, b: String, parent: Map<String, String>, depth: Map<String, Double>): Double {
        val ancestors = HashSet<String>()
        var x: String? = a
        while (x != null) { ancestors += x; x = parent[x] }
        var y: String? = b
        while (y != null && y !in ancestors) y = parent[y]
        val common = depth[y] ?: 0.0
        return (depth[a] ?: 0.0) + (depth[b] ?: 0.0) - 2 * common
    }

    private fun count(n: Int, one: String) = "$n ${if (n == 1) one else one + "s"}"
}
