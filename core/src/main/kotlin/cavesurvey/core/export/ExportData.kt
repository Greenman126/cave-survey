package cavesurvey.core.export

import cavesurvey.core.Shot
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
 * splays grouped by station, and passage sizes (left, right, up, down) worked out from the
 * splays, since the app records splays rather than LRUD.
 *
 * Lengths stay in the survey's own unit and angles in its own angle unit; each writer converts
 * what its format needs.
 */
class ExportData(val info: SurveyInfo, shots: List<Shot>) {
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

    /** Left, right, up and down at a station, in the survey's unit; null where no splay shows it. */
    data class Lrud(val left: Double?, val right: Double?, val up: Double?, val down: Double?) {
        val isEmpty get() = left == null && right == null && up == null && down == null
    }

    /** Shots that count: not deleted, with a station, and finite numbers. */
    val live: List<Shot> = shots.filter {
        !it.deleted && !it.from.isNullOrBlank() &&
            it.distance.isFinite() && it.azimuth.isFinite() && it.clino.isFinite()
    }

    private val fullCircle = if (info.angleUnit == "grads") 400.0 else 360.0
    private fun rad(a: Double) = a / fullCircle * 2 * Math.PI

    /** Legs in the order their first shot was taken. Excluded shots and legs from a station to itself are left out. */
    val legs: List<Leg>

    /** Splays (and BRIC4 scan shots) by station, excluded ones left out. */
    val splays: Map<String, List<Shot>>

    /** LRUD per station, from its splays. */
    val lrud: Map<String, Lrud>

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
        splays = live.filter { (it.isSplay || it.kind == ShotKind.SCAN) && ShotFlag.EXCLUDED !in it.flags }
            .groupBy { it.from!!.trim() }
        lrud = stations().associateWith { lrudAt(it) }.filterValues { !it.isEmpty }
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
     * The way the passage runs at [station]: the legs into and out of it, as walked.
     * A splay counts as left or right when it points within 45° of square to that, and is
     * nearer level than 45°; as up or down when it is steeper than 45°. The widest of each wins.
     */
    private fun lrudAt(station: String): Lrud {
        val sp = splays[station].orEmpty()
        if (sp.isEmpty()) return Lrud(null, null, null, null)
        var dx = 0.0; var dy = 0.0
        for (leg in legs) {
            if (leg.from != station && leg.to != station) continue
            val a = rad(leg.fore.azimuth)
            val h = cos(rad(leg.fore.clino))
            dx += sin(a) * h; dy += cos(a) * h
        }
        val passage = if (hypot(dx, dy) < 1e-9) 0.0 else atan2(dx, dy)
        var left: Double? = null; var right: Double? = null; var up: Double? = null; var down: Double? = null
        val steep = Math.toRadians(45.0)
        for (s in sp) {
            val c = rad(s.clino)
            val h = s.distance * cos(c)
            val v = s.distance * sin(c)
            if (abs(c) >= steep) {
                if (v > 0) up = maxOf(up ?: 0.0, v) else down = maxOf(down ?: 0.0, -v)
                continue
            }
            val side = sin(rad(s.azimuth) - passage)
            if (abs(side) < sin(steep)) continue
            val across = h * abs(side)
            if (side > 0) right = maxOf(right ?: 0.0, across) else left = maxOf(left ?: 0.0, across)
        }
        return Lrud(left, right, up, down)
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

internal fun fmt(value: Double, decimals: Int): String =
    "%.${decimals}f".format(java.util.Locale.ROOT, value).let { if (it.startsWith("-") && it.trim('-', '0', '.').isEmpty()) it.substring(1) else it }
