package cavesurvey.core.stats

import cavesurvey.core.Backsights
import cavesurvey.core.Lengths
import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotKind
import cavesurvey.core.store.ShotLog
import cavesurvey.core.ShotReducer
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyInfoFile
import cavesurvey.core.plot.SimpleTraverse
import cavesurvey.core.plot.Xyz
import cavesurvey.core.survex.LoopClosure
import cavesurvey.core.survex.SurvexResult
import java.io.File
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Figures for one survey: how much was surveyed, how deep and wide it goes, and how well
 * its loops closed. Every length here is in metres; show it with [Lengths.fromMetres] in
 * the survey's own unit ([unit]).
 *
 * How the length is counted:
 * - Each leg counts once, however many times it was shot. A BRIC4 leg is three readings, and
 *   a backsight is a reading the other way: all the readings between two stations make one
 *   leg, and its length is the mean of their lengths. A BRIC4 backsight named as the next leg
 *   forward (see [Backsights]) counts with the leg it points back along.
 * - Splays don't count. Nor do legs marked duplicate or surface, which Survex leaves out of
 *   its total too; their lengths are given on their own. Deleted and excluded shots are left out.
 * - Length is along the tape (slope length). Plan length is the same legs laid flat.
 *
 * Positions (the vertical range, the extents) come from Survex when it has run on exactly
 * these shots, with loops adjusted, so they match Survex's own figures. Until then they come
 * from the app's lineplot, which doesn't adjust loops; [positionsFrom] says which.
 */
data class SurveyStats(
    val name: String,
    val date: LocalDate,
    val team: String,
    /** The survey's unit, "feet" or "metres". */
    val unit: String,
    /** Legs that count towards the length. */
    val legs: Int,
    val length: Double,
    val planLength: Double,
    /** The legs' rise and fall added up, ignoring direction. */
    val verticalLength: Double,
    val duplicateLegs: Int,
    val duplicateLength: Double,
    val surfaceLegs: Int,
    val surfaceLength: Double,
    /** Every reading taken along a leg, repeats and backsights included. */
    val legReadings: Int,
    val splays: Int,
    val stations: Int,
    val longestLeg: LegLength?,
    /** Where positions came from, or null when there are none yet (no legs). */
    val positionsFrom: Source?,
    /** The station everything is measured from: the one Survex fixed at 0, or the lineplot's start. */
    val start: String?,
    val highest: StationHeight?,
    val lowest: StationHeight?,
    /** The furthest apart two stations are on the plan, and which two. */
    val horizontalExtent: Pair2?,
    val northSouth: Double?,
    val eastWest: Double?,
    val loops: Int,
    /** The loop that closed worst, by its miss as a share of its length. */
    val worstLoop: Loop?,
    /** Plain-words notes, such as stations not joined to the rest. */
    val notes: List<String>,
) {
    enum class Source { SURVEX, LINEPLOT }

    data class LegLength(val from: String, val to: String, val length: Double)
    data class StationHeight(val station: String, val height: Double)
    data class Pair2(val a: String, val b: String, val distance: Double)
    data class Loop(val stations: List<String>, val length: Double, val miss: Double, val percent: Double)

    /** Top to bottom: highest station's height minus lowest's. */
    val verticalRange: Double? get() = if (highest != null && lowest != null) highest.height - lowest.height else null
    val averageLeg: Double? get() = if (legs > 0) length / legs else null

    companion object {
        /**
         * Works out the figures. [survex] is used when it was made from exactly these shots and
         * produced positions; otherwise the lineplot's positions are used.
         */
        fun of(info: SurveyInfo, shots: List<Shot>, survex: SurvexResult? = null): SurveyStats {
            val lengthFactor = if (Lengths.isFeet(info.lengthUnit)) Lengths.METRES_PER_FOOT else 1.0
            val angleFactor = if (info.angleUnit == "grads") 0.9 else 1.0
            val live = shots.filter {
                !it.deleted && ShotFlag.EXCLUDED !in it.flags && !it.from.isNullOrBlank() &&
                    it.distance.isFinite() && it.azimuth.isFinite() && it.clino.isFinite()
            }

            // Every reading between two stations, either way, makes one leg.
            class Group(val from: String, val to: String) {
                val readings = ArrayList<Shot>()
                val duplicate get() = readings.any { ShotFlag.DUPLICATE in it.flags }
                val surface get() = readings.any { ShotFlag.SURFACE in it.flags }
                val length get() = readings.map { it.distance * lengthFactor }.average()
                val plan get() = readings.map { it.distance * lengthFactor * cos(Math.toRadians(it.clino * angleFactor)) }.average()
                val vertical get() = readings.map { abs(it.distance * lengthFactor * sin(Math.toRadians(it.clino * angleFactor))) }.average()
            }
            val groups = LinkedHashMap<Pair<String, String>, Group>()
            // A BRIC4 backsight is named as the next leg forward (7 to 8 when it was shot back
            // along 6 to 7). The shot list marks it as a backsight, so it belongs to the leg it
            // points back along and doesn't add to the length.
            val backsights = Backsights.checks(shots, info)
            var readingCount = 0
            var splays = 0
            val stationNames = LinkedHashSet<String>()
            for (s in live) {
                if (s.isLeg && s.kind != ShotKind.SCAN) {
                    val a = s.from!!.trim()
                    val b = s.to!!.trim()
                    if (a == b) continue
                    readingCount++
                    val back = backsights[s.id]?.takeIf { setOf(it.foreFrom, it.foreTo) != setOf(a, b) }
                    val (x, y) = if (back != null) back.foreFrom to back.foreTo else a to b
                    stationNames += x
                    stationNames += y
                    val key = if (x < y) x to y else y to x
                    groups.getOrPut(key) { Group(x, y) }.readings += s
                } else if (s.isSplay || s.kind == ShotKind.SCAN) {
                    splays++
                }
            }
            val counted = groups.values.filter { !it.duplicate && !it.surface }
            val duplicates = groups.values.filter { it.duplicate }
            val surface = groups.values.filter { it.surface && !it.duplicate }
            val longest = counted.maxByOrNull { it.length }?.let { LegLength(it.from, it.to, it.length) }

            // Positions: Survex's when current, else the lineplot's.
            val notes = ArrayList<String>()
            val positions: Map<String, Xyz>
            val source: Source?
            val start: String?
            val worst: Loop?
            val r = survex
            if (groups.isEmpty()) {
                positions = emptyMap(); source = null; start = null; worst = null
            } else if (r != null && r.processed && r.stations.isNotEmpty() && r.isFor(info, shots)) {
                positions = r.stations.mapValues { (_, p) -> Xyz(p.x, p.y, p.z) }
                source = Source.SURVEX
                start = r.fixedStation
                // Survex is given each reading as its own leg, so a leg shot three times, or
                // shot back the other way, shows in its loop list as a tiny loop of its own.
                // Those are repeat readings that disagree a little, not loops in the cave.
                val repeated = groups.filterValues { it.readings.size > 1 }.keys
                worst = r.loops.filter { t ->
                    t.percent != null && !(t.stations.size == 2 && t.stations.distinct().size == 2 &&
                        (t.stations[0] to t.stations[1]).let { (a, b) -> (if (a < b) a to b else b to a) in repeated })
                }.maxByOrNull { it.percent!! }?.let { loop(it) }
            } else {
                val layout = SimpleTraverse.layout(info, shots)
                positions = layout.stations.mapValues { it.value.at }
                source = Source.LINEPLOT
                start = layout.origin
                worst = layout.misclosures.filter { it.loopLength > 0 }.maxByOrNull { it.relative }?.let {
                    Loop(listOf(it.from, it.to), it.loopLength, it.error.length, it.relative * 100)
                }
                notes += layout.notes
            }

            val high = positions.maxByOrNull { it.value.z }?.let { StationHeight(it.key, it.value.z) }
            val low = positions.minByOrNull { it.value.z }?.let { StationHeight(it.key, it.value.z) }
            val ns = if (positions.isEmpty()) null else positions.values.maxOf { it.y } - positions.values.minOf { it.y }
            val ew = if (positions.isEmpty()) null else positions.values.maxOf { it.x } - positions.values.minOf { it.x }

            return SurveyStats(
                name = info.name, date = info.date, team = info.team, unit = info.lengthUnit,
                legs = counted.size,
                length = counted.sumOf { it.length },
                planLength = counted.sumOf { it.plan },
                verticalLength = counted.sumOf { it.vertical },
                duplicateLegs = duplicates.size, duplicateLength = duplicates.sumOf { it.length },
                surfaceLegs = surface.size, surfaceLength = surface.sumOf { it.length },
                legReadings = readingCount, splays = splays, stations = stationNames.size,
                longestLeg = longest,
                positionsFrom = source, start = start,
                highest = high, lowest = low,
                horizontalExtent = widest(positions),
                northSouth = ns, eastWest = ew,
                loops = loopsIn(groups.keys), worstLoop = worst, notes = notes,
            )
        }

        private fun loop(c: LoopClosure) = Loop(c.stations, c.length, c.moved, c.percent ?: 0.0)

        /**
         * Loops in the cave: legs minus stations plus separate pieces. Repeat readings of a
         * leg are one leg here, so they make no loop (Survex, given each reading, counts them).
         */
        internal fun loopsIn(legs: Collection<Pair<String, String>>): Int {
            val parent = HashMap<String, String>()
            fun find(x: String): String {
                var r = x
                while (parent[r] != r) r = parent[r]!!
                parent[x] = r
                return r
            }
            for ((a, b) in legs) { parent.putIfAbsent(a, a); parent.putIfAbsent(b, b) }
            var pieces = parent.size
            for ((a, b) in legs) {
                val ra = find(a); val rb = find(b)
                if (ra != rb) { parent[ra] = rb; pieces-- }
            }
            return legs.size - parent.size + pieces
        }

        /** The two stations furthest apart on the plan, found on their convex hull. */
        internal fun widest(positions: Map<String, Xyz>): Pair2? {
            if (positions.size < 2) return null
            val pts = positions.entries.map { it.key to it.value }.sortedWith(compareBy({ it.second.x }, { it.second.y }))
            fun cross(o: Xyz, a: Xyz, b: Xyz) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
            val hull = ArrayList<Pair<String, Xyz>>()
            for (p in pts) {
                while (hull.size >= 2 && cross(hull[hull.size - 2].second, hull.last().second, p.second) <= 0) hull.removeAt(hull.size - 1)
                hull += p
            }
            val lowerSize = hull.size + 1
            for (p in pts.asReversed().drop(1)) {
                while (hull.size >= lowerSize && cross(hull[hull.size - 2].second, hull.last().second, p.second) <= 0) hull.removeAt(hull.size - 1)
                hull += p
            }
            // Few stations sit on the hull, so trying every pair of them is quick.
            val ring = if (hull.size > 1) hull.dropLast(1) else hull
            var best: Pair2? = null
            for (i in ring.indices) for (j in i + 1 until ring.size) {
                val d = hypot(ring[i].second.x - ring[j].second.x, ring[i].second.y - ring[j].second.y)
                if (best == null || d > best.distance) best = Pair2(ring[i].first, ring[j].first, d)
            }
            return best ?: Pair2(pts.first().first, pts.last().first, 0.0)
        }

        /**
         * Reads a survey folder for figures without changing anything in it: no repairs, no
         * temporary files removed. Null if neither its survey.txt nor any backup can be read.
         */
        fun readFolder(folder: File): Pair<SurveyInfo, List<Shot>>? {
            val info = SurveyInfoFile(folder).read().info ?: return null
            val log = ShotLog(File(folder, SurveyFolder.LOG)).read()
            return info to ShotReducer.reduce(log.entries).shots
        }
    }
}

/** Figures across many surveys. Each survey is its own piece, so heights aren't compared between them. */
data class StatsTotals(
    val surveys: Int,
    /** Metres. */
    val length: Double,
    val planLength: Double,
    val legs: Int,
    val splays: Int,
    val stations: Int,
    val feetLength: Double,
    val metresLength: Double,
    val deepest: SurveyStats?,
    val longest: SurveyStats?,
    val firstDate: LocalDate?,
    val lastDate: LocalDate?,
) {
    /** The unit most of the length was surveyed in; ties go to feet. */
    val mainUnit: String get() = if (feetLength >= metresLength) Lengths.FEET else Lengths.METRES

    companion object {
        fun of(all: List<SurveyStats>) = StatsTotals(
            surveys = all.size,
            length = all.sumOf { it.length },
            planLength = all.sumOf { it.planLength },
            legs = all.sumOf { it.legs },
            splays = all.sumOf { it.splays },
            stations = all.sumOf { it.stations },
            feetLength = all.filter { Lengths.isFeet(it.unit) }.sumOf { it.length },
            metresLength = all.filter { !Lengths.isFeet(it.unit) }.sumOf { it.length },
            deepest = all.filter { it.verticalRange != null }.maxByOrNull { it.verticalRange!! },
            longest = all.filter { it.legs > 0 }.maxByOrNull { it.length },
            firstDate = all.minOfOrNull { it.date },
            lastDate = all.maxOfOrNull { it.date },
        )
    }
}

/** Numbers as the statistics page shows them. */
object StatsFormat {
    /** A length in [unit]: "1,234 ft", "56.7 m", "3.2 ft". Whole numbers from 100 up. */
    fun length(metres: Double, unit: String): String {
        val v = Lengths.fromMetres(metres, unit)
        val text = if (abs(v) >= 100) String.format(java.util.Locale.US, "%,d", Math.round(v))
        else String.format(java.util.Locale.US, "%.1f", v)
        return "$text ${Lengths.short(unit)}"
    }

    /** A height relative to the start station, with its sign: "+12.3 ft", "-410 ft". */
    fun height(metres: Double, unit: String): String {
        val s = length(abs(metres), unit)
        return when {
            Math.round(Lengths.fromMetres(metres, unit) * 10) == 0L -> s
            metres > 0 -> "+$s"
            else -> "−$s"
        }
    }

    fun percent(p: Double) = String.format(java.util.Locale.US, if (p < 10) "%.1f%%" else "%.0f%%", p)
}
