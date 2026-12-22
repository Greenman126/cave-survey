package cavesurvey.core.plot

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Where a point lands on the screen of a [Turn]: [x] right, [y] up, [depth] away from the viewer, all metres. */
data class Seen(val x: Double, val y: Double, val depth: Double)

/**
 * A view of the survey from any direction, as if the cave were turned in the hand. The view is
 * drawn without perspective, so lengths across the screen stay true at any turn.
 *
 * [facing] is the compass bearing the viewer looks along, in degrees. [tilt] is how far the
 * viewer looks down, in degrees: 0 looks level, which is the projected profile facing that
 * bearing, and 90 looks straight down, which is the plan with the facing bearing up the screen
 * (facing 0 and tilt 90 is the ordinary plan, north up).
 */
data class Turn(val facing: Double, val tilt: Double) {
    private val f = Math.toRadians(facing)
    private val t = Math.toRadians(tilt)
    private val sf = sin(f)
    private val cf = cos(f)
    private val st = sin(t)
    private val ct = cos(t)

    fun see(p: Xyz): Seen {
        val ahead = p.x * sf + p.y * cf // horizontal distance in the facing direction
        return Seen(
            x = p.x * cf - p.y * sf,
            y = ahead * st + p.z * ct,
            depth = ahead * ct - p.z * st,
        )
    }

    /** The compass bearing that points to the right of the screen. */
    val rightBearing: Double get() = normalizeBearing(facing + 90)
}

/**
 * A projected profile: the survey seen from the side, looking along one compass bearing, as
 * Survex and Therion draw an elevation. Unlike the extended profile nothing is unrolled, so
 * loops stay closed and every station has one place, but a passage running towards or away
 * from the viewer is drawn foreshortened.
 */
object ProjectedProfile {
    /**
     * The survey seen facing [facing] degrees: in each [Sz], s is metres to the right across the
     * screen (from the survey's first station) and z is metres up.
     */
    fun project(layout: Layout, facing: Double): Profile {
        val turn = Turn(facing, 0.0)
        fun sz(p: Xyz) = Sz(turn.see(p).x, p.z)
        val stations = LinkedHashMap<String, Sz>()
        for ((name, s) in layout.stations) stations[name] = sz(s.at)
        val legs = layout.legs.map { ProfileLeg(it.from, it.to, sz(it.start), sz(it.end), closesLoop = false, shotIds = it.shotIds) }
        val splays = layout.splays.map { ProfileSplay(it.from, sz(it.start), sz(it.end)) }
        return Profile(stations, legs, splays)
    }

    /**
     * The bearing to face so the cave is seen broadside: square to the line the stations
     * spread along most (their main axis in plan), so the profile is as long and as little
     * foreshortened as it can be. Of the two broadside bearings, the one that puts the first
     * station on the left. Whole degrees; 0 (facing north) when the stations have no spread.
     */
    fun bestFacing(layout: Layout): Double {
        val pts = layout.stations.values.map { it.at }
        if (pts.size < 2) return 0.0
        val mx = pts.sumOf { it.x } / pts.size
        val my = pts.sumOf { it.y } / pts.size
        var sxx = 0.0; var syy = 0.0; var sxy = 0.0
        for (p in pts) {
            val dx = p.x - mx; val dy = p.y - my
            sxx += dx * dx; syy += dy * dy; sxy += dx * dy
        }
        if (sxx + syy < 1e-9) return 0.0
        // Angle of the main axis from east, counter-clockwise; its compass bearing is 90 - that.
        val axis = 0.5 * atan2(2 * sxy, sxx - syy)
        val trend = normalizeBearing(90 - Math.toDegrees(axis))
        var facing = normalizeBearing(trend - 90)
        val start = layout.origin?.let { layout.stations[it]?.at } ?: pts.first()
        val turn = Turn(facing, 0.0)
        if (turn.see(start).x > turn.see(Xyz(mx, my, 0.0)).x) facing = normalizeBearing(facing + 180)
        return normalizeBearing(facing.roundToInt().toDouble())
    }
}

/** The middle of everything drawn and how far things reach from it, for keeping a turning view on screen. */
data class Reach(val centre: Xyz, val radius: Double, val horizontal: Double, val below: Double, val above: Double) {
    companion object {
        /** Taken over [points]; a radius of at least a metre so one station still draws. */
        fun of(points: List<Xyz>): Reach {
            val good = points.filter { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }
            if (good.isEmpty()) return Reach(Xyz.ZERO, 1.0, 1.0, 1.0, 1.0)
            val c = Xyz(
                (good.minOf { it.x } + good.maxOf { it.x }) / 2,
                (good.minOf { it.y } + good.maxOf { it.y }) / 2,
                (good.minOf { it.z } + good.maxOf { it.z }) / 2,
            )
            var r = 0.0; var h = 0.0
            for (p in good) {
                val d = p - c
                r = maxOf(r, sqrt(d.x * d.x + d.y * d.y + d.z * d.z))
                h = maxOf(h, hypot(d.x, d.y))
            }
            return Reach(c, maxOf(r, 1.0), maxOf(h, 1.0), c.z - good.minOf { it.z }, good.maxOf { it.z } - c.z)
        }

        /** Every station and splay end of [layout]. */
        fun of(layout: Layout): Reach = of(layout.stations.values.map { it.at } + layout.splays.map { it.end })
    }
}

/** A bearing in degrees put into 0 up to (not including) 360. */
fun normalizeBearing(b: Double): Double {
    var x = b % 360.0
    if (x < 0) x += 360.0
    if (x >= 360.0 - 1e-9) x = 0.0
    return x
}

/** "045°", a bearing as a surveyor writes it. */
fun bearingLabel(b: Double): String = String.format(java.util.Locale.ROOT, "%03d°", normalizeBearing(b).roundToInt() % 360)

/** The nearest of the sixteen compass points: "N", "NNE", "NE"... */
fun compassPoint(b: Double): String {
    val names = arrayOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
    return names[((normalizeBearing(b) / 22.5).roundToInt()) % 16]
}
