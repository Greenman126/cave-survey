package cavesurvey.core.formats

import cavesurvey.core.Shot
import cavesurvey.core.Lrud
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * A survey made ready for export: legs merged the way a surveyor writes them in a notebook,
 * splays grouped by station, and passage sizes (left, right, up, down) at each station: typed
 * in where the surveyor typed them, otherwise estimated from the splays.
 *
 * Lengths stay in the survey's own unit and angles in its own angle unit; each writer converts
 * what its format needs.
 */
class ExportData(
    val info: SurveyInfo,
    shots: List<Shot>,
    /** Passage sizes typed in, by station; they win over the splays side by side. */
    val typed: Map<String, Lrud> = emptyMap(),
) {
    /** One leg between two stations: every shot taken between them, merged. */
    data class Leg(
        val from: String,
        val to: String,
        /** Mean of every shot's length, forward and back. */
        val distance: Double,
        /** Shots taken from [from] to [to], averaged. */
        val fore: Reading,
        /** Shots taken back the other way, from [to] to [from], averaged as read; null if none. */
        val back: Reading?,
        val shotCount: Int,
        val flags: Set<ShotFlag>,
        val comment: String?,
    )

    data class Reading(val azimuth: Double, val clino: Double, val count: Int)

    /** Shots that count: not deleted, with a station, and finite numbers. */
    val live: List<Shot> = shots.filter {
        !it.deleted && !it.from.isNullOrBlank() &&
            it.distance.isFinite() && it.azimuth.isFinite() && it.clino.isFinite()
    }

    private val fullCircle = if (info.angleUnit == "grads") 400.0 else 360.0
    private fun rad(a: Double) = a / fullCircle * 2 * Math.PI
    private fun fromRad(r: Double) = (r / (2 * Math.PI) * fullCircle).let { ((it % fullCircle) + fullCircle) % fullCircle }

    /** Legs in the order their first shot was taken. Excluded shots and legs from a station to itself are left out. */
    val legs: List<Leg>

    /** The legs at each station, in [legs] order, so per-station work doesn't look through every leg. */
    private val legsAt: Map<String, List<Leg>>

    /** Splays (and BRIC4 scan shots) by station, excluded ones left out. */
    val splays: Map<String, List<Shot>>

    /** LRUD per station estimated from its splays alone. */
    val estimated: Map<String, Lrud>

    /** LRUD per station: each side as typed, or else as estimated. Stations with neither are left out. */
    val lrud: Map<String, Lrud>

    /** Which way the passage runs at each station, in the survey's angle unit; the way left and right face from. */
    val facing: Map<String, Double>

    init {
        val groups = LinkedHashMap<Pair<String, String>, MutableList<Shot>>()
        for (s in live) {
            if (ShotFlag.EXCLUDED in s.flags || !s.isLeg || s.kind == ShotKind.SCAN) continue
            val a = s.from!!.trim()
            val b = s.to!!.trim()
            if (a == b) continue
            val key = if (a < b) a to b else b to a
            groups.getOrPut(key) { ArrayList() } += s
        }
        legs = groups.values.map { list ->
            val from = list.first().from!!.trim()
            val to = list.first().to!!.trim()
            val fore = list.filter { it.from!!.trim() == from }
            val back = list.filter { it.from!!.trim() == to }
            Leg(
                from, to,
                distance = list.map { it.distance }.average(),
                fore = average(fore)!!,
                back = average(back),
                shotCount = list.size,
                flags = list.flatMap { it.flags }.toSet(),
                comment = list.mapNotNull { it.comment?.trim()?.takeIf { c -> c.isNotEmpty() } }.distinct()
                    .joinToString("; ").ifEmpty { null },
            )
        }
        legsAt = HashMap<String, MutableList<Leg>>().also { m ->
            for (leg in legs) { m.getOrPut(leg.from) { ArrayList() } += leg; m.getOrPut(leg.to) { ArrayList() } += leg }
        }
        splays = live.filter { (it.isSplay || it.kind == ShotKind.SCAN) && ShotFlag.EXCLUDED !in it.flags }
            .groupBy { it.from!!.trim() }
        val all = stations()
        val order = all.withIndex().associate { it.value to it.index }
        val faces = all.associateWith { facingAt(it, order) }
        facing = faces.mapNotNull { (k, v) -> v?.let { k to fromRad(it) } }.toMap()
        estimated = all.associateWith { estimateAt(it, faces[it]) }.filterValues { !it.isEmpty }
        lrud = all.associateWith { (typed[it] ?: Lrud.NONE).or(estimated[it]) }.filterValues { !it.isEmpty }
    }

    /** Every station, in the order the shots first name it. */
    fun stations(): List<String> {
        val order = LinkedHashSet<String>()
        for (s in live) {
            order += s.from!!.trim()
            if (s.isLeg) order += s.to!!.trim()
        }
        return order.toList()
    }

    private fun average(shots: List<Shot>): Reading? {
        if (shots.isEmpty()) return null
        var x = 0.0; var y = 0.0
        for (s in shots) { x += sin(rad(s.azimuth)); y += cos(rad(s.azimuth)) }
        val az = if (hypot(x, y) < 1e-9) shots.first().azimuth
        else (Math.toDegrees(atan2(x, y)) / 360.0 * fullCircle).let { if (it < 0) it + fullCircle else it }
        // 359.99 can round up to 360.0 when written; keep it under a full turn.
        val clean = if (az >= fullCircle - 1e-9) 0.0 else az
        return Reading(clean, shots.map { it.clino }.average(), shots.size)
    }

    /**
     * The way a surveyor walking the survey faces at [station], as an angle in radians
     * clockwise from north, or null when no leg shows it.
     *
     * The leg in is the one from the station reached earliest; the leg out is the one that goes
     * on most nearly straight. The passage runs along the bisector of the two, so at a bend the
     * walls are measured square to the bend, not to one leg. A station with one leg uses that leg.
     * Legs steeper than 75° say little about which way the passage runs, so they count only when
     * there is nothing else.
     */
    private fun facingAt(station: String, order: Map<String, Int>): Double? {
        class Arm(val other: String, val x: Double, val y: Double)
        fun arms(steepOk: Boolean) = legsAt[station].orEmpty().mapNotNull { leg ->
            val out = leg.from == station
            if (!out && leg.to != station) return@mapNotNull null
            if (!steepOk && abs(degrees(leg.fore.clino)) > 75.0) return@mapNotNull null
            // Pointing away from the station.
            val a = rad(leg.fore.azimuth) + if (out) 0.0 else Math.PI
            Arm(if (out) leg.to else leg.from, sin(a), cos(a))
        }
        val arms = arms(false).ifEmpty { arms(true) }
        if (arms.isEmpty()) return null
        val here = order[station] ?: Int.MAX_VALUE
        val inArm = arms.filter { (order[it.other] ?: Int.MAX_VALUE) < here }.minByOrNull { order[it.other]!! }
        val outArm = if (inArm == null) arms.first()
            else arms.filter { it !== inArm }.maxByOrNull { -(it.x * inArm.x + it.y * inArm.y) }
        var tx: Double; var ty: Double
        when {
            inArm != null && outArm != null -> {
                tx = outArm.x - inArm.x; ty = outArm.y - inArm.y
                // A hairpin: in and out the same way. The walls lie across that way.
                if (hypot(tx, ty) < 0.1) { tx = -inArm.y; ty = inArm.x }
            }
            inArm != null -> { tx = -inArm.x; ty = -inArm.y }
            else -> { tx = outArm!!.x; ty = outArm.y }
        }
        return atan2(tx, ty)
    }

    /**
     * The passage size at [station] worked out from its splays.
     *
     * Each side has a direction: left and right are level and square to the way the passage
     * runs (see [facingAt]), up and down are straight up and down. A splay counts for a side when
     * it points within 45° of that direction, and gives the distance along it (a splay to a flat
     * wall gives the same answer whatever its angle). The splay nearest the direction decides;
     * when three or more point within 20° of it, their middle value does, so one splay into a
     * hole or onto a boulder doesn't throw it off. Splays pointing along the passage, or within
     * 15° of any leg (down a side branch or a pitch), count for no side. A side with no splay
     * that fits stays blank. Without legs there is no left or right, only up and down.
     */
    private fun estimateAt(station: String, facing: Double?): Lrud {
        val sp = splays[station].orEmpty()
        if (sp.isEmpty()) return Lrud.NONE
        fun unit(az: Double, inc: Double) = rad(az).let { a -> rad(inc).let { c -> doubleArrayOf(sin(a) * cos(c), cos(a) * cos(c), sin(c)) } }
        // Each leg at the station, pointing away from it.
        val legDirs = legsAt[station].orEmpty().mapNotNull { leg ->
            when (station) {
                leg.from -> unit(leg.fore.azimuth, leg.fore.clino)
                leg.to -> unit(leg.fore.azimuth, leg.fore.clino).map { -it }.toDoubleArray()
                else -> null
            }
        }
        val alongLeg = cos(Math.toRadians(15.0))
        // East, north, up and length for each splay. A splay within 15° of a leg points down a
        // passage (a side branch, the pitch below) rather than at a wall, so it counts for no side.
        val vecs = sp.filter { it.distance > 0 }.map { s -> unit(s.azimuth, s.clino) + s.distance }
            .filter { v -> legDirs.none { d -> v[0] * d[0] + v[1] * d[1] + v[2] * d[2] >= alongLeg } }
        fun side(ax: Double, ay: Double, az: Double): Double? {
            val cone = cos(Math.toRadians(45.0))
            val near = cos(Math.toRadians(20.0))
            val fits = vecs.map { v -> (v[0] * ax + v[1] * ay + v[2] * az) to v[3] }.filter { it.first >= cone }
            if (fits.isEmpty()) return null
            val close = fits.filter { it.first >= near }
            if (close.size >= 3) {
                val along = close.map { it.first * it.second }.sorted()
                val m = along.size / 2
                return if (along.size % 2 == 1) along[m] else (along[m - 1] + along[m]) / 2
            }
            val best = fits.maxBy { it.first }
            return best.first * best.second
        }
        val right = facing?.let { side(cos(it), -sin(it), 0.0) }
        val left = facing?.let { side(-cos(it), sin(it), 0.0) }
        return Lrud(left, right, side(0.0, 0.0, 1.0), side(0.0, 0.0, -1.0))
    }

    /** Degrees from the survey's angle unit. */
    fun degrees(a: Double) = if (info.angleUnit == "grads") a * 0.9 else a
}

/**
 * Gives stations names a format accepts: allowed characters only, at most [maxLength] long,
 * and two app names never become the same name.
 */
internal class StationNamer(private val maxLength: Int, private val allowed: (Char) -> Boolean) {
    private val names = HashMap<String, String>()
    private val used = HashSet<String>()
    /** App name to the name written, for every name that had to change. */
    val renamed = LinkedHashMap<String, String>()

    fun name(app: String): String = names.getOrPut(app) {
        var base = app.trim().map { if (allowed(it)) it else '_' }.joinToString("").ifEmpty { "_" }
        if (base.length > maxLength) base = base.take(maxLength)
        var candidate = base
        var n = 2
        while (candidate in used) {
            val suffix = "_$n"
            candidate = base.take(maxLength - suffix.length) + suffix
            n++
        }
        used += candidate
        if (candidate != app) renamed[app] = candidate
        candidate
    }
}

/** [value] with [decimals] places, always with a dot, and never "-0.0". */
fun fmt(value: Double, decimals: Int): String =
    cavesurvey.core.Decimals.fixed(value, decimals).let { if (it.startsWith("-") && it.trim('-', '0', '.').isEmpty()) it.substring(1) else it }
