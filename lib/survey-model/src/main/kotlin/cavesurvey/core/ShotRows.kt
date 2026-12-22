package cavesurvey.core

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * How the shot list shows shots. A leg taken as several shots in a row between the same two
 * stations (a BRIC4 leg is three) is one row with the shots' average; the shots behind it are
 * kept in the row and can be shown under it. Nothing stored changes: this is display only.
 */
sealed class ShotRow {
    abstract val key: Long

    data class Single(val shot: Shot) : ShotRow() {
        override val key get() = shot.id
    }

    data class Leg(val shots: List<Shot>) : ShotRow() {
        override val key get() = shots.first().id
        val from: String get() = shots.first().from!!
        val to: String get() = shots.first().to!!
        val distance: Double get() = shots.map { it.distance }.average()
        val azimuth: Double get() = meanAngle(shots.map { it.azimuth })
        val clino: Double get() = shots.map { it.clino }.average()
        /** The largest difference between any shot and the average, for a quick check. */
        val spread: Triple<Double, Double, Double> get() = Triple(
            shots.maxOf { kotlin.math.abs(it.distance - distance) },
            shots.maxOf { angleDiff(it.azimuth, azimuth) },
            shots.maxOf { kotlin.math.abs(it.clino - clino) },
        )
        val unsaved: Boolean get() = shots.any { it.unsaved }
    }

    companion object {
        /** Groups runs of live legs between the same two stations; everything else stays a row of its own. */
        fun of(shots: List<Shot>): List<ShotRow> {
            val out = ArrayList<ShotRow>()
            var run = ArrayList<Shot>()
            fun close() {
                when (run.size) {
                    0 -> Unit
                    1 -> out += Single(run[0])
                    else -> out += Leg(run)
                }
                run = ArrayList()
            }
            for (s in shots) {
                val groupable = s.isLeg && !s.deleted && ShotFlag.EXCLUDED !in s.flags
                if (groupable && run.isNotEmpty() && sameLeg(run.last(), s)) {
                    run += s
                } else {
                    close()
                    if (groupable) run += s else out += Single(s)
                }
            }
            close()
            return out
        }

        private fun sameLeg(a: Shot, b: Shot) =
            a.from?.trim() == b.from?.trim() && a.to?.trim() == b.to?.trim() && a.flags == b.flags

        /** Average of compass bearings, so 359° and 1° give 0°, not 180°. */
        fun meanAngle(deg: List<Double>): Double {
            val s = deg.sumOf { sin(Math.toRadians(it)) }
            val c = deg.sumOf { cos(Math.toRadians(it)) }
            val m = Math.toDegrees(atan2(s, c))
            return (m + 360.0) % 360.0
        }

        private fun angleDiff(a: Double, b: Double): Double {
            val d = kotlin.math.abs(a - b) % 360.0
            return if (d > 180) 360 - d else d
        }
    }
}
