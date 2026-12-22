package cavesurvey.core.sketch

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * The sketch screen's grid and scale bar, in the survey's own length unit.
 *
 * The page is in metres; a feet survey gets its grid every 1, 10, 100 ft and a metres survey
 * every 1, 10, 100 m (and tenths when zoomed in). Two levels show at once: fine lines that fade
 * in as they spread apart, and every tenth line stronger.
 */
object SketchScale {
    const val METRES_PER_FOOT = 0.3048

    /** Page metres in one of the survey's length units ("feet" or "metres"). */
    fun unitMetres(lengthUnit: String): Double = if (lengthUnit == "feet") METRES_PER_FOOT else 1.0

    /**
     * @param minor fine line spacing, page metres
     * @param major strong line spacing (ten fine lines), page metres
     * @param minorAlpha how strongly the fine lines show, 0 to 1
     */
    data class Grid(val minor: Double, val major: Double, val minorAlpha: Float)

    /**
     * The finest power-of-ten grid (in the survey's unit) whose lines are at least [minPx]
     * apart on screen. Fine lines fade in between [minPx] and [fullPx] apart, so zooming never
     * makes the grid jump.
     */
    fun grid(pxPerMetre: Double, unitMetres: Double, minPx: Double, fullPx: Double): Grid {
        val pxPerUnit = pxPerMetre * unitMetres
        var minorUnits = 10.0.pow(ceil(log10(minPx / pxPerUnit) - 1e-9))
        if (minorUnits * pxPerUnit < minPx * (1 - 1e-9)) minorUnits *= 10
        val spacing = minorUnits * pxPerUnit
        val alpha = ((spacing - minPx) / (fullPx - minPx)).coerceIn(0.0, 1.0)
        return Grid(minorUnits * unitMetres, minorUnits * 10 * unitMetres, alpha.toFloat())
    }

    /** The grid step worth naming: the fine one once it shows clearly, the strong one before. */
    fun gridLabel(g: Grid, lengthUnit: String): String =
        length(if (g.minorAlpha >= 0.35f) g.minor else g.major, lengthUnit)

    /** @param metres the bar's length in page metres */
    data class Bar(val metres: Double, val label: String)

    /** A round length (1, 2 or 5 times a power of ten of the survey's unit) about [targetPx] long. */
    fun bar(pxPerMetre: Double, lengthUnit: String, targetPx: Double): Bar {
        val unit = unitMetres(lengthUnit)
        val target = targetPx / (pxPerMetre * unit)
        val p = 10.0.pow(floor(log10(target)))
        val units = listOf(1.0, 2.0, 5.0, 10.0).map { it * p }.lastOrNull { it <= target * 1.3 } ?: p
        return Bar(units * unit, length(units * unit, lengthUnit))
    }

    /** "5 m", "20 cm", "2 km", "10 ft", "0.5 ft" for a length in page metres. */
    fun length(metres: Double, lengthUnit: String): String {
        if (lengthUnit == "feet") return "${plain(metres / METRES_PER_FOOT)} ft"
        return when {
            metres >= 1000 * (1 - 1e-9) -> "${plain(metres / 1000)} km"
            metres >= 1 * (1 - 1e-9) -> "${plain(metres)} m"
            metres >= 0.01 * (1 - 1e-9) -> "${plain(metres * 100)} cm"
            else -> "${plain(metres * 1000)} mm"
        }
    }

    /** A measured distance for messages: "29.8 ft", "9.07 m", "6 cm". */
    fun distance(metres: Double, lengthUnit: String): String = when {
        lengthUnit == "feet" -> String.format(java.util.Locale.ROOT, "%.1f ft", metres / METRES_PER_FOOT)
        metres >= 0.995 -> String.format(java.util.Locale.ROOT, "%.2f m", metres)
        else -> String.format(java.util.Locale.ROOT, "%.0f cm", maxOf(1.0, metres * 100))
    }

    private fun plain(v: Double): String =
        BigDecimal(v).round(MathContext(6)).stripTrailingZeros().toPlainString()
}
