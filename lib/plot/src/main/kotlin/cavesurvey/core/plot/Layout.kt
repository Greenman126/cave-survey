package cavesurvey.core.plot

import cavesurvey.core.Shot
import cavesurvey.core.SurveyInfo

/** A point in metres: x east, y north, z up. */
data class Xyz(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: Xyz) = Xyz(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Xyz) = Xyz(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Double) = Xyz(x * k, y * k, z * k)
    val length: Double get() = kotlin.math.sqrt(x * x + y * y + z * z)
    val horizontal: Double get() = kotlin.math.hypot(x, y)

    companion object { val ZERO = Xyz(0.0, 0.0, 0.0) }
}

data class PlotStation(val name: String, val at: Xyz)

/** A leg between two placed stations. [shotIds] are the shots it was worked out from. */
data class PlotLeg(
    val from: String,
    val to: String,
    val start: Xyz,
    val end: Xyz,
    val shotIds: List<Long>,
    val surface: Boolean = false,
    val duplicate: Boolean = false,
)

data class PlotSplay(val from: String, val start: Xyz, val end: Xyz, val shotId: Long)

/** How far a loop misses when it comes back to a station that already has a place. */
data class Misclosure(val from: String, val to: String, val error: Xyz, val loopLength: Double) {
    /** The miss as a share of the loop's length, e.g. 0.01 for 1%. Zero for a loop with no length. */
    val relative: Double get() = if (loopLength > 0) error.length / loopLength else 0.0
}

/**
 * Station positions and the lines to draw, worked out from the shots. Read only: making one
 * never touches the survey's files.
 */
data class Layout(
    val stations: Map<String, PlotStation>,
    val legs: List<PlotLeg>,
    val splays: List<PlotSplay>,
    /** Where the walk started; positions are relative to it. */
    val origin: String?,
    val misclosures: List<Misclosure>,
    /** Things the person should know, in plain words, e.g. stations not joined to the rest. */
    val notes: List<String>,
    /** Which method placed the stations, shown on screen. */
    val method: String,
) {
    val totalLegLength: Double get() = legs.filter { !it.duplicate && !it.surface }.sumOf { (it.end - it.start).length }

    companion object {
        val EMPTY = Layout(emptyMap(), emptyList(), emptyList(), null, emptyList(), emptyList(), "none")
    }
}

/**
 * Works out where the stations are. [SimpleTraverse] does it on the phone today; Survex's
 * cavern, which adjusts loops properly, replaces it in a later phase behind this same interface.
 */
fun interface SurveyLayout {
    fun layout(info: SurveyInfo, shots: List<Shot>): Layout
}
