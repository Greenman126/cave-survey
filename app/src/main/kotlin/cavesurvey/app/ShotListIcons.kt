package cavesurvey.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * The shot list's toolbar icons. They are drawn like the instrument button's handheld: 2 unit
 * outlines with rounded corners on a 24 unit square, with small solid parts (station dots, a
 * clip) where a shape needs weight. Tinted when drawn, so the colour here is a placeholder.
 */
object ShotListIcons {
    private fun icon(name: String, strokes: PathBuilder.() -> Unit, fills: (PathBuilder.() -> Unit)? = null): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        b.path(stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round, pathBuilder = strokes)
        if (fills != null) b.path(fill = SolidColor(Color.White), pathBuilder = fills)
        return b.build()
    }

    private fun PathBuilder.dot(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcToRelative(r, r, 0f, true, true, 2 * r, 0f)
        arcToRelative(r, r, 0f, true, true, -2 * r, 0f)
        close()
    }

    /** A bar open at the bottom, standing on the baseline, with rounded top corners. */
    private fun PathBuilder.bar(left: Float, right: Float, top: Float, bottom: Float) {
        moveTo(left, bottom); lineTo(left, top + 1f); quadTo(left, top, left + 1f, top)
        lineTo(right - 1f, top); quadTo(right, top, right, top + 1f); lineTo(right, bottom)
    }

    /** Survey details (cave, team, sketcher): a clipboard with lines of writing. */
    val details = icon("details", {
        moveTo(6.5f, 4.5f); lineTo(17.5f, 4.5f); quadTo(19f, 4.5f, 19f, 6f); lineTo(19f, 20f)
        quadTo(19f, 21.5f, 17.5f, 21.5f); lineTo(6.5f, 21.5f); quadTo(5f, 21.5f, 5f, 20f); lineTo(5f, 6f)
        quadTo(5f, 4.5f, 6.5f, 4.5f); close()
        moveTo(9f, 11f); lineTo(15f, 11f); moveTo(9f, 14.5f); lineTo(15f, 14.5f); moveTo(9f, 18f); lineTo(12.5f, 18f)
    }, { moveTo(8.5f, 2.5f); lineTo(15.5f, 2.5f); lineTo(15.5f, 7f); lineTo(8.5f, 7f); close() })

    /** Survey statistics: a bar chart. */
    val stats = icon("stats", {
        moveTo(3f, 21f); lineTo(21f, 21f)
        bar(4.5f, 7.5f, 13f, 18f); bar(10.5f, 13.5f, 4f, 18f); bar(16.5f, 19.5f, 9f, 18f)
    })

    /** Type in a shot: a plus. */
    val addShot = icon("addShot", { moveTo(12f, 4f); lineTo(12f, 20f); moveTo(4f, 12f); lineTo(20f, 12f) })

    /** Lineplot: legs joining stations. */
    val lineplot = icon("lineplot", {
        moveTo(4.5f, 18.5f); lineTo(9f, 9.5f); lineTo(15f, 14.5f); lineTo(19.5f, 5f)
    }, { dot(4.5f, 18.5f, 2.2f); dot(9f, 9.5f, 2.2f); dot(15f, 14.5f, 2.2f); dot(19.5f, 5f, 2.2f) })

    /** Sketch: a squiggle on a board, with a pencil at its corner. */
    val sketch = icon("sketch", {
        moveTo(13f, 19f); lineTo(5f, 19f); quadTo(3f, 19f, 3f, 17f); lineTo(3f, 6f); quadTo(3f, 4f, 5f, 4f)
        lineTo(18f, 4f); quadTo(20f, 4f, 20f, 6f); lineTo(20f, 10f)
        moveTo(5.5f, 15f); curveTo(6.5f, 8f, 8.5f, 7f, 10f, 11f); reflectiveCurveTo(13f, 14f, 15f, 7.5f)
        moveTo(13.5f, 20.5f); lineTo(13.5f, 17.5f); lineTo(19.5f, 11.5f); lineTo(22.5f, 14.5f); lineTo(16.5f, 20.5f); close()
    })

    /** Export: an arrow up out of a tray. */
    val export = icon("export", {
        moveTo(4f, 14f); lineTo(4f, 19f); quadTo(4f, 20.5f, 5.5f, 20.5f); lineTo(18.5f, 20.5f)
        quadTo(20f, 20.5f, 20f, 19f); lineTo(20f, 14f)
        moveTo(12f, 15f); lineTo(12f, 3.5f); moveTo(7.5f, 8f); lineTo(12f, 3.5f); lineTo(16.5f, 8f)
    })

    /** A line from [r0] to [r1] units out from (cx, cy), at [deg] degrees clockwise from up. */
    private fun PathBuilder.ray(cx: Float, cy: Float, deg: Float, r0: Float, r1: Float) {
        val a = Math.toRadians(deg.toDouble())
        val dx = sin(a).toFloat(); val dy = -cos(a).toFloat()
        moveTo(cx + dx * r0, cy + dy * r0); lineTo(cx + dx * r1, cy + dy * r1)
    }

    // Splays fan out from one station at odd angles and lengths, as they do in a passage.
    private val splayRays = listOf(20f to 8.5f, 80f to 9f, 135f to 7.5f, 205f to 9f, 255f to 7f, 310f to 8.5f)
    private const val SPLAY_X = 12f
    private const val SPLAY_Y = 12.5f

    /** Splays shown: a station with its splays fanned out around it. */
    val splays = icon("splays", {
        for ((deg, len) in splayRays) ray(SPLAY_X, SPLAY_Y, deg, 4f, len + 1f)
    }, { dot(SPLAY_X, SPLAY_Y, 2.4f) })

    /** Splays hidden: the same station and splays, struck through between the splays. */
    val splaysHidden = icon("splaysHidden", {
        for ((deg, len) in splayRays) ray(SPLAY_X, SPLAY_Y, deg, 4f, len + 1f)
        moveTo(20.5f, 3.5f); lineTo(3.5f, 20.5f)
    }, { dot(SPLAY_X, SPLAY_Y, 2.4f) })
}
