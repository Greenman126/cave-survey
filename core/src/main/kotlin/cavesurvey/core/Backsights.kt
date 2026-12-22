package cavesurvey.core

import kotlin.math.abs

/**
 * Shots that look like a backsight of an earlier leg: taken from that leg's to-station and
 * pointing back along it, so the length matches, the azimuth is turned round by half a circle
 * and the inclination has the other sign.
 *
 * Stations are not compared. With a BRIC4 a shot back to the last station is named as the next
 * leg forward (3 to 4 rather than 3 to 2), which is exactly the case to catch, so only the
 * from-station and the numbers count. The first reading of such a backsight is still a splay,
 * and is caught too, so the warning shows from the first shot.
 */
object Backsights {
    /** Lengths agree within 5% of the leg, or [MIN_LENGTH_SLACK_M] on a short leg. */
    const val LENGTH_FRACTION = 0.05
    const val MIN_LENGTH_SLACK_M = 0.1
    /** Azimuth (turned round) and inclination (sign flipped) agree within 5°. */
    const val ANGLE_DEGREES = 5.0
    /** When both shots are steeper than this, azimuth means little and only length and inclination count. */
    const val STEEP_DEGREES = 75.0

    /** Ids of shots that look like a backsight of an earlier leg, oldest first in [shots]. */
    fun find(shots: List<Shot>, info: SurveyInfo): Set<Long> {
        val toDeg = if (info.angleUnit == "grads") 0.9 else 1.0
        val slack = if (info.lengthUnit == "feet") MIN_LENGTH_SLACK_M / 0.3048 else MIN_LENGTH_SLACK_M
        // Earlier legs by their to-station: a backsight is taken from there.
        val legsEndingAt = HashMap<String, MutableList<Shot>>()
        val found = LinkedHashSet<Long>()
        for (s in shots) {
            if (!usable(s)) continue
            val from = s.from!!.trim()
            val match = legsEndingAt[from]?.any { leg ->
                reverses(s.distance, s.azimuth * toDeg, s.clino * toDeg,
                    leg.distance, leg.azimuth * toDeg, leg.clino * toDeg, slack)
            } == true
            if (match) found += s.id
            if (s.isLeg && ShotFlag.EXCLUDED !in s.flags) {
                legsEndingAt.getOrPut(s.to!!.trim()) { ArrayList() } += s
            }
        }
        return found
    }

    private fun usable(s: Shot) = !s.deleted && s.kind != ShotKind.SCAN && !s.from.isNullOrBlank() &&
        s.distance.isFinite() && s.azimuth.isFinite() && s.clino.isFinite() && s.distance > 0

    /** True when shot 1 points back along shot 2, within the tolerances above. Angles in degrees. */
    fun reverses(d1: Double, a1: Double, c1: Double, d2: Double, a2: Double, c2: Double,
                 minLengthSlack: Double = MIN_LENGTH_SLACK_M): Boolean {
        val lengthSlack = maxOf(LENGTH_FRACTION * (d1 + d2) / 2, minLengthSlack)
        if (abs(d1 - d2) > lengthSlack) return false
        if (abs(c1 + c2) > ANGLE_DEGREES) return false
        if (abs(c1) >= STEEP_DEGREES && abs(c2) >= STEEP_DEGREES) return true
        val turn = ((a1 - a2 - 180.0) % 360.0 + 540.0) % 360.0 - 180.0
        return abs(turn) <= ANGLE_DEGREES
    }
}
