package cavesurvey.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cavesurvey.core.plot.ExtendedProfile
import cavesurvey.core.plot.Layout
import cavesurvey.core.Lengths
import cavesurvey.core.plot.Profile
import cavesurvey.core.plot.SimpleTraverse
import cavesurvey.core.plot.SurveyLayout
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

enum class PlotView { PLAN, PROFILE }

/**
 * Everything the plot draws, in metres with y up: east and north for the plan, distance
 * along the passage and height for the profile. Built once per survey change and view.
 */
private class Drawing(
    val names: List<String>,
    val stations: List<Offset>,
    /** Pairs of points, one pair per line. */
    val legs: List<Offset>,
    val surface: List<Offset>,
    val closers: List<Offset>,
    val splays: List<Offset>,
    val bounds: Rect?,
    val origin: String?,
)

private class PlotData(val layout: Layout, val profile: Profile)

/**
 * The lineplot: plan and extended profile of the survey's legs and splays. It only reads the
 * shots already in memory; nothing here can write to the survey folder.
 *
 * [method] places the stations. Today that is a simple traverse; Survex's cavern takes its
 * place in a later phase.
 */
@Composable
fun PlotScreen(model: AppModel, method: SurveyLayout = SimpleTraverse, initialView: PlotView = PlotView.PLAN) {
    val survey = model.survey ?: return
    val data = remember(model.revision, method) {
        runCatching {
            val shots = survey.shots
            val layout = method.layout(survey.info, shots)
            PlotData(layout, ExtendedProfile.unfold(layout, shots))
        }
    }
    var view by remember { mutableStateOf(initialView) }
    var showSplays by remember { mutableStateOf(true) }
    var showLabels by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<String?>(null) }
    val plot = data.getOrNull()
    // Positions are in metres; lengths are shown in the survey's own unit.
    val unit = survey.info.lengthUnit
    val drawing = remember(plot, view) { plot?.let { if (view == PlotView.PLAN) planDrawing(it.layout) else profileDrawing(it) } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BigButton("‹ Shots", { model.closePlot() })
                Spacer(Modifier.size(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(survey.info.name, style = MaterialTheme.typography.titleLarge, color = Field.text, maxLines = 1)
                    Text(summary(plot?.layout, unit), style = MaterialTheme.typography.bodySmall, color = Field.muted, maxLines = 2)
                }
                if (wide) {
                    Spacer(Modifier.size(12.dp))
                    ViewToggles(view, { view = it; selected = null }, showSplays, { showSplays = it },
                        showLabels, { showLabels = it }, Modifier.widthIn(max = 520.dp))
                }
            }
            if (!wide) {
                ViewToggles(view, { view = it; selected = null }, showSplays, { showSplays = it },
                    showLabels, { showLabels = it }, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
            }
            HorizontalDivider(color = Field.line)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val failure = data.exceptionOrNull()
                when {
                    failure != null -> Message("The plot could not be drawn (${failure.message}). Your shots are not affected.")
                    drawing == null || drawing.names.isEmpty() ->
                        Message("No shots to draw yet. Add a leg on the shot list and it shows here.")
                    else -> PlotCanvas(drawing, view, showSplays, showLabels, selected, { selected = it }, unit,
                        info = { InfoPanel(plot!!, view, selected, unit) })
                }
            }
        }
    }
}

@Composable
private fun ViewToggles(
    view: PlotView, onView: (PlotView) -> Unit,
    splays: Boolean, onSplays: (Boolean) -> Unit,
    labels: Boolean, onLabels: (Boolean) -> Unit,
    modifier: Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Toggle("Plan", view == PlotView.PLAN, solid = true, Modifier.weight(1f)) { onView(PlotView.PLAN) }
        Toggle("Profile", view == PlotView.PROFILE, solid = true, Modifier.weight(1f)) { onView(PlotView.PROFILE) }
        Toggle("Splays", splays, solid = false, Modifier.weight(1f)) { onSplays(!splays) }
        Toggle("Labels", labels, solid = false, Modifier.weight(1f)) { onLabels(!labels) }
    }
}

/**
 * A glove-sized toggle. [solid] ones (Plan, Profile) fill amber when chosen; the others
 * show an amber edge and text when on, and go grey when off.
 */
@Composable
private fun Toggle(label: String, on: Boolean, solid: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val container = when { solid && on -> Field.accent; else -> Field.surface }
    val content = when { solid && on -> Field.onAccent; on -> Field.accent; else -> Field.muted }
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = Field.touch),
        shape = RoundedCornerShape(16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 10.dp),
        border = if (!solid && on) BorderStroke(2.dp, Field.accent) else null,
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = 17.sp), maxLines = 1)
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = Field.muted)
    }
}

@Composable
private fun PlotCanvas(
    drawing: Drawing,
    view: PlotView,
    showSplays: Boolean,
    showLabels: Boolean,
    selected: String?,
    onSelect: (String?) -> Unit,
    unit: String,
    info: @Composable () -> Unit,
) {
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember { mutableFloatStateOf(1f) } // screen pixels per metre
    var fitScale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) } // where the world's 0,0 sits on screen
    var infoHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current.density
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(color = Field.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    val smallStyle = TextStyle(color = Field.muted, fontSize = 14.sp)
    val labels = remember(drawing) { HashMap<String, TextLayoutResult>() }
    val current by rememberUpdatedState(drawing)
    val select by rememberUpdatedState(onSelect)

    /** Shows the whole survey in the part of the screen the buttons and notes leave clear. */
    fun fit() {
        val b = drawing.bounds ?: return
        if (canvasSize.width == 0 || canvasSize.height == 0) return
        val left = 24f * density
        val top = 64f * density
        val right = canvasSize.width - 104f * density
        val bottom = max(canvasSize.height - infoHeight - 24f * density, top + canvasSize.height * 0.4f)
        val area = Rect(left, top, max(right, left + canvasSize.width * 0.5f), min(bottom, canvasSize.height.toFloat()))
        val w = max(b.width, 2f)
        val h = max(b.height, 2f)
        val s = min(area.width * 0.92f / w, area.height * 0.92f / h).coerceIn(0.05f, 2000f)
        scale = s
        fitScale = s
        pan = Offset(area.center.x - b.center.x * s, area.center.y + b.center.y * s)
    }

    fun zoomBy(factor: Float, around: Offset) {
        val next = (scale * factor).coerceIn(fitScale / 20f, max(fitScale * 400f, 3000f))
        val k = next / scale
        pan = around - (around - pan) * k
        scale = next
    }

    LaunchedEffect(drawing, canvasSize, infoHeight > 0) { fit() }

    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier.fillMaxSize()
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, move, zoom, _ ->
                        if (zoom != 1f) zoomBy(zoom, centroid)
                        pan += move
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { zoomBy(2f, it) },
                        onTap = { tap ->
                            val d = current
                            var best: String? = null
                            var bestDist = 36.dp.toPx()
                            for (i in d.names.indices) {
                                val p = d.stations[i]
                                val dist = (Offset(pan.x + p.x * scale, pan.y - p.y * scale) - tap).getDistance()
                                if (dist < bestDist) { bestDist = dist; best = d.names[i] }
                            }
                            select(best)
                        },
                    )
                },
        ) {
            val px = density
            withTransform({
                translate(pan.x, pan.y)
                scale(scale, -scale, pivot = Offset.Zero)
            }) {
                if (showSplays && drawing.splays.isNotEmpty()) {
                    drawPoints(drawing.splays, PointMode.Lines, Field.muted.copy(alpha = 0.6f),
                        strokeWidth = 1.2f * px / scale, cap = StrokeCap.Round)
                }
                drawPoints(drawing.legs, PointMode.Lines, Field.text, strokeWidth = 2.5f * px / scale, cap = StrokeCap.Round)
                if (drawing.surface.isNotEmpty()) {
                    drawPoints(drawing.surface, PointMode.Lines, Field.info, strokeWidth = 2.5f * px / scale, cap = StrokeCap.Round)
                }
                if (drawing.closers.isNotEmpty()) {
                    val dash = 8f * px / scale
                    drawPoints(drawing.closers, PointMode.Lines, Field.accent, strokeWidth = 2f * px / scale,
                        cap = StrokeCap.Butt, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)))
                }
                drawPoints(drawing.stations, PointMode.Points, Field.accent, strokeWidth = 9f * px / scale, cap = StrokeCap.Round)
            }

            fun toScreen(p: Offset) = Offset(pan.x + p.x * scale, pan.y - p.y * scale)

            // The start station gets a ring, the chosen one a bigger ring.
            drawing.origin?.let { o ->
                val i = drawing.names.indexOf(o)
                if (i >= 0) drawCircle(Field.good, 9f * px, toScreen(drawing.stations[i]), style = Stroke(2.5f * px))
            }
            selected?.let { sname ->
                val i = drawing.names.indexOf(sname)
                if (i >= 0) drawCircle(Field.accent, 16f * px, toScreen(drawing.stations[i]), style = Stroke(3f * px))
            }

            if (showLabels) {
                // Labels that would overlap one already drawn are skipped, so a crowded plot
                // stays readable; zoom in to see them. The chosen station's label goes first.
                val placed = LabelSpace(64f * px)
                var drawn = 0
                val chosen = selected?.let { drawing.names.indexOf(it) } ?: -1
                val order = if (chosen >= 0) sequenceOf(chosen) + drawing.names.indices.asSequence().filter { it != chosen }
                    else drawing.names.indices.asSequence()
                for (i in order) {
                    if (drawn >= 400) break
                    val at = toScreen(drawing.stations[i])
                    if (at.x < -40 || at.y < -40 || at.x > canvasSize.width + 40 || at.y > canvasSize.height + 40) continue
                    val name = drawing.names[i]
                    val text = labels.getOrPut(name) { measurer.measure(name, labelStyle) }
                    val topLeft = Offset(at.x + 7f * px, at.y - text.size.height - 3f * px)
                    val box = Rect(topLeft, androidx.compose.ui.geometry.Size(text.size.width.toFloat(), text.size.height.toFloat()))
                    if (!placed.tryPlace(box)) continue
                    drawText(text, topLeft = topLeft)
                    drawn++
                }
            }

            scaleBar(scale, px, unit, measurer.measure(barLabel(scale, px, unit), smallStyle))
            if (view == PlotView.PLAN) northArrow(px, measurer.measure("N", labelStyle))
        }

        Box(Modifier.align(Alignment.BottomStart).padding(12.dp).padding(end = 96.dp).onSizeChanged { infoHeight = it.height }) { info() }

        Column(
            Modifier.align(Alignment.BottomEnd).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val centre = Offset(canvasSize.width / 2f, canvasSize.height / 2f)
            BigButton("+", { zoomBy(1.6f, centre) }, Modifier.width(76.dp))
            BigButton("−", { zoomBy(1 / 1.6f, centre) }, Modifier.width(76.dp))
            BigButton("Fit", { fit() }, Modifier.width(76.dp))
        }
    }
}

@Composable
private fun InfoPanel(plot: PlotData, view: PlotView, selected: String?, unit: String) {
    val layout = plot.layout
    val u = Lengths.short(unit)
    fun len(metres: Double, decimals: Int) = fmt(Lengths.fromMetres(metres, unit), decimals)
    val lines = buildList {
        val s = selected?.let { layout.stations[it] }
        if (s != null) {
            val o = layout.origin ?: ""
            add("Station ${s.name}: ${len(abs(s.at.x), 1)} $u ${if (s.at.x >= 0) "east" else "west"}, " +
                "${len(abs(s.at.y), 1)} $u ${if (s.at.y >= 0) "north" else "south"}, " +
                "${len(abs(s.at.z), 1)} $u ${if (s.at.z >= 0) "above" else "below"} station $o")
        }
        val worst = layout.misclosures.maxByOrNull { it.relative }
        if (worst != null) {
            val others = layout.misclosures.size - 1
            add("Loop ${worst.from}–${worst.to} misses by ${len(worst.error.length, 2)} $u " +
                "(${fmt(worst.relative * 100, 1)}%)" + if (others > 0) ", and ${plural(others, "other loop")}" else "")
        }
        addAll(layout.notes)
        if (s == null) add(if (view == PlotView.PLAN) "Tap a station to see where it is." else "Extended profile, unrolled left to right.")
        add(if (layout.method == SimpleTraverse.METHOD) "Simple traverse for now, loops not adjusted. Survex comes later."
            else "Positions: ${layout.method}.")
    }
    Column(
        Modifier.background(Field.panel.copy(alpha = 0.92f), RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        lines.forEachIndexed { i, line ->
            Text(line, style = MaterialTheme.typography.bodySmall,
                color = if (i == 0 && selected != null) Field.text else Field.muted)
        }
    }
}

/** Remembers where labels went, in buckets of screen, to find overlaps quickly. */
private class LabelSpace(private val cell: Float) {
    private val buckets = HashMap<Long, MutableList<Rect>>()
    private fun keys(r: Rect) = sequence {
        for (cx in floor(r.left / cell).toInt()..floor(r.right / cell).toInt())
            for (cy in floor(r.top / cell).toInt()..floor(r.bottom / cell).toInt())
                yield((cx.toLong() shl 32) xor (cy.toLong() and 0xffffffffL))
    }

    fun tryPlace(r: Rect): Boolean {
        val padded = r.inflate(2f)
        if (keys(padded).any { k -> buckets[k]?.any { it.overlaps(padded) } == true }) return false
        for (k in keys(r)) buckets.getOrPut(k) { ArrayList() } += r
        return true
    }
}

private fun summary(layout: Layout?, unit: String): String {
    if (layout == null) return ""
    val stations = layout.stations.size
    val zs = layout.stations.values.map { it.at.z }
    val depth = if (zs.isEmpty()) 0.0 else zs.max() - zs.min()
    val u = Lengths.short(unit)
    return "${plural(stations, "station")} · ${fmt(Lengths.fromMetres(layout.totalLegLength, unit), 1)} $u surveyed · " +
        "${fmt(Lengths.fromMetres(depth, unit), 1)} $u deep"
}

private fun planDrawing(l: Layout): Drawing {
    val names = l.stations.keys.toList()
    val stations = names.map { l.stations[it]!!.at.let { p -> Offset(p.x.toFloat(), p.y.toFloat()) } }
    val legs = ArrayList<Offset>()
    val surface = ArrayList<Offset>()
    for (leg in l.legs) {
        val target = if (leg.surface) surface else legs
        target += Offset(leg.start.x.toFloat(), leg.start.y.toFloat())
        target += Offset(leg.end.x.toFloat(), leg.end.y.toFloat())
    }
    val splays = ArrayList<Offset>()
    for (s in l.splays) {
        splays += Offset(s.start.x.toFloat(), s.start.y.toFloat())
        splays += Offset(s.end.x.toFloat(), s.end.y.toFloat())
    }
    return Drawing(names, stations, legs, surface, emptyList(), splays, bounds(stations + splays), l.origin)
}

private fun profileDrawing(d: PlotData): Drawing {
    val p = d.profile
    val names = p.stations.keys.toList()
    val stations = names.map { p.stations[it]!!.let { sz -> Offset(sz.s.toFloat(), sz.z.toFloat()) } }
    val legs = ArrayList<Offset>()
    val closers = ArrayList<Offset>()
    for (leg in p.legs) {
        val target = if (leg.closesLoop) closers else legs
        target += Offset(leg.start.s.toFloat(), leg.start.z.toFloat())
        target += Offset(leg.end.s.toFloat(), leg.end.z.toFloat())
    }
    val splays = ArrayList<Offset>()
    for (s in p.splays) {
        splays += Offset(s.start.s.toFloat(), s.start.z.toFloat())
        splays += Offset(s.end.s.toFloat(), s.end.z.toFloat())
    }
    return Drawing(names, stations, legs, emptyList(), closers, splays, bounds(stations + splays + closers), d.layout.origin)
}

private fun bounds(points: List<Offset>): Rect? {
    val good = points.filter { it.x.isFinite() && it.y.isFinite() }
    if (good.isEmpty()) return null
    return Rect(good.minOf { it.x }, good.minOf { it.y }, good.maxOf { it.x }, good.maxOf { it.y })
}

/**
 * A round length in the survey's unit (1, 2 or 5 times a power of ten feet or metres) that
 * draws about 120 dp long. Returned in metres, the unit the plot is drawn in.
 */
private fun barMetres(scale: Float, px: Float, unit: String): Double {
    val target = Lengths.fromMetres(120.0 * px / scale, unit)
    val p = 10.0.pow(floor(log10(target)))
    val round = listOf(1.0, 2.0, 5.0, 10.0).map { it * p }.lastOrNull { it <= target * 1.3 } ?: p
    return Lengths.toMetres(round, unit)
}

private fun barLabel(scale: Float, px: Float, unit: String): String {
    val m = barMetres(scale, px, unit)
    if (Lengths.isFeet(unit)) {
        val ft = Lengths.fromMetres(m, unit)
        return if (ft >= 1) "${fmt(ft, 0)} ft" else "${fmt(ft * 12, 0)} in"
    }
    return when {
        m >= 1000 -> "${fmt(m / 1000, 0)} km"
        m >= 1 -> "${fmt(m, 0)} m"
        m >= 0.01 -> "${fmt(m * 100, 0)} cm"
        else -> "${fmt(m * 1000, 0)} mm"
    }
}

private fun DrawScope.scaleBar(scale: Float, px: Float, unit: String, label: TextLayoutResult) {
    val length = (barMetres(scale, px, unit) * scale).toFloat()
    val left = 16f * px
    val y = 22f * px
    val c = Field.muted
    drawLine(c, Offset(left, y), Offset(left + length, y), strokeWidth = 3f * px)
    drawLine(c, Offset(left, y - 6 * px), Offset(left, y + 6 * px), strokeWidth = 3f * px)
    drawLine(c, Offset(left + length, y - 6 * px), Offset(left + length, y + 6 * px), strokeWidth = 3f * px)
    drawText(label, topLeft = Offset(left, y + 8f * px))
}

private fun DrawScope.northArrow(px: Float, label: TextLayoutResult) {
    val cx = size.width - 36f * px
    val top = 18f * px
    val arrow = Path().apply {
        moveTo(cx, top + 18f * px)
        lineTo(cx - 10f * px, top + 44f * px)
        lineTo(cx, top + 38f * px)
        lineTo(cx + 10f * px, top + 44f * px)
        close()
    }
    drawPath(arrow, Field.text)
    drawText(label, topLeft = Offset(cx - label.size.width / 2f, top - 4f * px))
}
