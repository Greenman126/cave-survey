package cavesurvey.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Backsights, and whether each agrees with its foresight.
 *
 * A leg shot is a backsight of an earlier leg when it is taken from that leg's to-station and
 * either names the leg's from-station (3 to 2 after 2 to 3), or points back along the leg
 * within a loose window ([FIND_DEGREES], [FIND_LENGTH_FRACTION]). The second case is there
 * because a BRIC4 backsight is named as the next leg forward (3 to 4 rather than 3 to 2).
 *
 * It agrees when its azimuth turned round and its inclination with the sign flipped are both
 * within [AGREE_DEGREES] of the foresight (the mean of that leg's earlier shots), as BCRA grade 5
 * asks. Length is only used to find backsights, not to judge them. When both are steeper than
 * [STEEP_DEGREES], azimuth means little and only inclination is judged.
 *
 * Splays are left alone: a wall shot back down the passage can look like a loose backsight.
 */
object Backsights {
    const val AGREE_DEGREES = 2.0
    const val FIND_DEGREES = 15.0
    const val FIND_LENGTH_FRACTION = 0.10
    const val FIND_MIN_LENGTH_M = 0.3
    const val STEEP_DEGREES = 75.0

    /** How far a backsight is off its foresight, in degrees; [azimuthOff] is null on a steep leg. */
    data class Check(val foreFrom: String, val foreTo: String, val azimuthOff: Double?, val inclinationOff: Double) {
        val agrees: Boolean
            get() = (azimuthOff == null || abs(azimuthOff) <= AGREE_DEGREES + 1e-9) &&
                abs(inclinationOff) <= AGREE_DEGREES + 1e-9
    }

    /** Every backsight in [shots] (oldest first), with how far it is off. */
    fun checks(shots: List<Shot>, info: SurveyInfo): Map<Long, Check> {
        val toDeg = if (info.angleUnit == "grads") 0.9 else 1.0
        val minLength = if (info.lengthUnit == "feet") FIND_MIN_LENGTH_M / 0.3048 else FIND_MIN_LENGTH_M
        // Earlier leg shots by (from, to), as written.
        val legs = LinkedHashMap<Pair<String, String>, MutableList<Shot>>()
        // The same (from, to) keys by to-station, in the order first seen, so finding the legs
        // that end where a shot starts doesn't look through every leg (which made this slow on big surveys).
        val endingAt = HashMap<String, MutableList<Pair<String, String>>>()
        val out = LinkedHashMap<Long, Check>()
        for (s in shots) {
            if (!usable(s)) continue
            val a = s.from!!.trim()
            val b = s.to!!.trim()
            if (a == b) continue
            val d = s.distance; val az = s.azimuth * toDeg; val inc = s.clino * toDeg
            val named = legs[b to a]
            val check = if (named != null) {
                offBy(az, inc, mean(named, toDeg), b, a)
            } else {
                endingAt[a].orEmpty().mapNotNull { key ->
                    val fore = mean(legs.getValue(key), toDeg)
                    if (!looselyReverses(d, az, inc, fore, minLength)) null else offBy(az, inc, fore, key.first, key.second)
                }.minByOrNull { abs(it.azimuthOff ?: 0.0) + abs(it.inclinationOff) }
            }
            if (check != null) out[s.id] = check
            legs.getOrPut(a to b) { endingAt.getOrPut(b) { ArrayList() } += (a to b); ArrayList() } += s
        }
        return out
    }

    /**
     * For a leg shown as one row: null when none of its shots is a backsight, else whether the
     * average of how far they are off is within [AGREE_DEGREES].
     */
    fun agree(checks: List<Check>): Boolean? {
        if (checks.isEmpty()) return null
        val az = checks.mapNotNull { it.azimuthOff }
        return Check(checks[0].foreFrom, checks[0].foreTo, if (az.isEmpty()) null else az.average(),
            checks.map { it.inclinationOff }.average()).agrees
    }

    /** Ids of backsights that don't agree with their foresight: these get a red row. */
    fun disagreeing(shots: List<Shot>, info: SurveyInfo): Set<Long> =
        checks(shots, info).filterValues { !it.agrees }.keys

    private fun usable(s: Shot) = !s.deleted && s.isLeg && s.kind != ShotKind.SCAN && ShotFlag.EXCLUDED !in s.flags &&
        s.distance.isFinite() && s.azimuth.isFinite() && s.clino.isFinite() && s.distance > 0

    private class Fore(val distance: Double, val azimuth: Double, val inclination: Double)

    private fun mean(list: List<Shot>, toDeg: Double): Fore {
        var x = 0.0; var y = 0.0
        for (s in list) { val r = Math.toRadians(s.azimuth * toDeg); x += sin(r); y += cos(r) }
        val az = if (hypot(x, y) < 1e-9) list.first().azimuth * toDeg else Math.toDegrees(atan2(x, y))
        return Fore(list.map { it.distance }.average(), az, list.map { it.clino * toDeg }.average())
    }

    private fun turn(az: Double, foreAz: Double) = ((az - foreAz - 180.0) % 360.0 + 540.0) % 360.0 - 180.0

    private fun steep(inc: Double, fore: Fore) = abs(inc) >= STEEP_DEGREES && abs(fore.inclination) >= STEEP_DEGREES

    private fun offBy(az: Double, inc: Double, fore: Fore, from: String, to: String) =
        Check(from, to, if (steep(inc, fore)) null else turn(az, fore.azimuth), inc + fore.inclination)

    private fun looselyReverses(d: Double, az: Double, inc: Double, fore: Fore, minLength: Double): Boolean {
        if (abs(d - fore.distance) > maxOf(FIND_LENGTH_FRACTION * (d + fore.distance) / 2, minLength)) return false
        if (abs(inc + fore.inclination) > FIND_DEGREES) return false
        return steep(inc, fore) || abs(turn(az, fore.azimuth)) <= FIND_DEGREES
    }
}
