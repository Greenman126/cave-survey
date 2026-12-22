package cavesurvey.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cavesurvey.core.plot.Layout
import cavesurvey.core.plot.Reach
import cavesurvey.core.plot.Turn
import cavesurvey.core.plot.Xyz
import cavesurvey.core.plot.bearingLabel
import cavesurvey.core.plot.compassPoint
import cavesurvey.core.plot.normalizeBearing
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * How far the line plot tips forward while a projected profile's bearing is being picked, so
 * the cave is seen turning in three dimensions; it settles back to level (the true projected
 * profile) a moment after the last touch.
 */
const val SWIVEL_TILT = 18f

/** How long after the last touch of the bearing picker the plot settles back to level, ms. */
const val SWIVEL_SETTLE_MS = 900L

/** The full name of a compass point, for "looking northeast". */
fun compassWords(b: Double): String = when (compassPoint(b)) {
    "N" -> "north"; "NNE" -> "north-northeast"; "NE" -> "northeast"; "ENE" -> "east-northeast"
    "E" -> "east"; "ESE" -> "east-southeast"; "SE" -> "southeast"; "SSE" -> "south-southeast"
    "S" -> "south"; "SSW" -> "south-southwest"; "SW" -> "southwest"; "WSW" -> "west-southwest"
    "W" -> "west"; "WNW" -> "west-northwest"; "NW" -> "northwest"; else -> "north-northwest"
}

/** "Facing 045° (NE)". */
fun facingLabel(b: Double) = "Facing ${bearingLabel(b)} (${compassPoint(b)})"

/**
 * Picks the bearing a projected profile looks along: a compass dial to drag round (or tap),
 * steps of 5° and 15° either way, and Best (broadside to the cave). [onTouch] is called on
 * every touch, so the plot can swivel while the bearing is being picked.
 */
@Composable
fun FacingPicker(facing: Double, best: Double, onFacing: (Double) -> Unit, onTouch: () -> Unit, modifier: Modifier = Modifier) {
    fun set(b: Double) { onTouch(); onFacing(normalizeBearing(b.roundToInt().toDouble())) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        FacingDial(facing, { set(it) }, Modifier.size(84.dp))
        Spacer(Modifier.size(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${facingLabel(facing)} · ${bearingLabel(facing + 90)} is to the right",
                style = MaterialTheme.typography.bodyMedium, color = Field.text, maxLines = 2)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ToolButton("−15°", { set(facing - 15) })
                ToolButton("−5°", { set(facing - 5) })
                ToolButton("+5°", { set(facing + 5) })
                ToolButton("+15°", { set(facing + 15) })
                ToolButton("Best", { set(best) }, on = facing.roundToInt() == best.roundToInt(), solid = false)
            }
        }
    }
}

/**
 * A compass card, north up, with an amber arrow pointing the way the view looks and an eye
 * where the viewer stands. Drag round it, or tap it, to set the bearing.
 */
@Composable
fun FacingDial(facing: Double, onBearing: (Double) -> Unit, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val set by rememberUpdatedState(onBearing)
    val letter = TextStyle(color = Field.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    val north = TextStyle(color = Field.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    fun bearingAt(p: Offset, w: Float, h: Float): Double {
        val dx = p.x - w / 2
        val dy = p.y - h / 2
        return normalizeBearing(Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble())))
    }
    Canvas(
        modifier
            .pointerInput(Unit) {
                detectTapGestures { set(bearingAt(it, size.width.toFloat(), size.height.toFloat())) }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { set(bearingAt(it, size.width.toFloat(), size.height.toFloat())) },
                ) { change, _ ->
                    change.consume()
                    set(bearingAt(change.position, size.width.toFloat(), size.height.toFloat()))
                }
            },
    ) {
        val px = density
        val c = center
        val r = min(size.width, size.height) / 2f - 2f * px
        drawCircle(Field.raised, r, c)
        drawCircle(Field.line, r, c, style = Stroke(1.5f * px))
        for (i in 0 until 16) {
            val a = Math.toRadians(i * 22.5)
            val inner = if (i % 4 == 0) r - 7f * px else if (i % 2 == 0) r - 5f * px else r - 3f * px
            drawLine(Field.muted.copy(alpha = 0.7f), c + polar(a, inner), c + polar(a, r), strokeWidth = 1.2f * px)
        }
        for ((i, name) in listOf("N", "E", "S", "W").withIndex()) {
            val t = measurer.measure(name, if (i == 0) north else letter)
            val p = c + polar(Math.toRadians(i * 90.0), r - 16f * px)
            drawText(t, topLeft = Offset(p.x - t.size.width / 2f, p.y - t.size.height / 2f))
        }
        val a = Math.toRadians(facing)
        // The viewer stands on the far side of the dial from where they look.
        val eye = c + polar(a + Math.PI, r - 9f * px)
        drawCircle(Field.text, 4.5f * px, eye, style = Stroke(1.8f * px))
        drawCircle(Field.text, 1.8f * px, eye)
        val tip = c + polar(a, r - 6f * px)
        val tail = c + polar(a + Math.PI, r - 18f * px)
        drawLine(Field.accent, tail, tip, strokeWidth = 3f * px, cap = StrokeCap.Round)
        val head = Path().apply {
            moveTo(tip.x, tip.y)
            val back = tip - polar(a, 11f * px)
            val side = polar(a + Math.PI / 2, 6f * px)
            lineTo(back.x + side.x, back.y + side.y)
            lineTo(back.x - side.x, back.y - side.y)
            close()
        }
        drawPath(head, Field.accent)
    }
}

/** A screen offset [r] long at compass bearing [a] (radians), north up. */
private fun polar(a: Double, r: Float) = Offset((sin(a) * r).toFloat(), (-cos(a) * r).toFloat())

/**
 * The line plot turned to [turn], filling the box: legs, splays faint, stations. Used where the
 * projected profile's bearing is picked away from the lineplot (the sketch's Facing button).
 * Its scale stays the same at every bearing, so the cave turns in place instead of jumping.
 */
@Composable
fun SwivelPreview(layout: Layout, turn: Turn, modifier: Modifier = Modifier) {
    val reach = androidx.compose.runtime.remember(layout) { Reach.of(layout) }
    val measurer = rememberTextMeasurer()
    val small = TextStyle(color = Field.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    val density = LocalDensity.current.density
    Canvas(modifier) {
        val px = density
        val w = size.width - 24f * px
        val h = size.height - 24f * px
        // Fit the level view's reach: across, the horizontal reach; up and down, the depth range.
        val k = min(w / (2 * reach.horizontal).toFloat(), h / (reach.above + reach.below).toFloat()).coerceAtLeast(1e-3f)
        val mid = (reach.above - reach.below) / 2
        fun screen(p: Xyz): Pair<Offset, Double> {
            val s = turn.see(p - reach.centre)
            return Offset(center.x + (s.x * k).toFloat(), center.y - ((s.y - mid) * k).toFloat()) to s.depth
        }
        val splays = ArrayList<Offset>()
        for (sp in layout.splays) { splays += screen(sp.start).first; splays += screen(sp.end).first }
        if (splays.isNotEmpty()) drawPoints(splays, PointMode.Lines, Field.muted.copy(alpha = 0.45f), 1f * px, StrokeCap.Round)
        val near = ArrayList<Offset>()
        val far = ArrayList<Offset>()
        for (l in layout.legs) {
            val (a, da) = screen(l.start)
            val (b, db) = screen(l.end)
            val target = if (turn.tilt > 0.5 && (da + db) / 2 > 0) far else near
            target += a; target += b
        }
        if (far.isNotEmpty()) drawPoints(far, PointMode.Lines, Field.text.copy(alpha = 0.45f), 2f * px, StrokeCap.Round)
        drawPoints(near, PointMode.Lines, Field.text, 2.5f * px, StrokeCap.Round)
        drawPoints(layout.stations.values.map { screen(it.at).first }, PointMode.Points, Field.accent, 7f * px, StrokeCap.Round)
        turnGizmo(turn, px, measurer, small, Offset(size.width - 44f * px, size.height - 40f * px))
    }
}

/**
 * Small compass axes showing which way the view is turned: north (amber), east and up, as
 * the turn draws them. At level they lie flat and show which bearing runs to the right.
 */
fun DrawScope.turnGizmo(turn: Turn, px: Float, measurer: TextMeasurer, style: TextStyle, at: Offset) {
    val len = 26f * px
    val axes = listOf(Triple("N", Xyz(0.0, 1.0, 0.0), Field.accent), Triple("E", Xyz(1.0, 0.0, 0.0), Field.text),
        Triple("Up", Xyz(0.0, 0.0, 1.0), Field.info))
    // Farthest first, so the nearest axis is drawn on top.
    for ((name, v, colour) in axes.sortedByDescending { turn.see(it.second).depth }) {
        val s = turn.see(v)
        val tip = at + Offset((s.x * len).toFloat(), (-s.y * len).toFloat())
        val flat = (tip - at).getDistance() < 3f * px
        val c: Color = if (s.depth > 0.2) colour.copy(alpha = 0.55f) else colour
        if (!flat) drawLine(c, at, tip, strokeWidth = 2.2f * px, cap = StrokeCap.Round)
        else drawCircle(c, 2.5f * px, at)
        val t = measurer.measure(name, style.copy(color = c))
        val dir = if (flat) Offset(0f, 0f) else (tip - at) / (tip - at).getDistance()
        val p = tip + dir * (7f * px)
        if (!flat) drawText(t, topLeft = Offset(p.x - t.size.width / 2f, p.y - t.size.height / 2f))
    }
}
