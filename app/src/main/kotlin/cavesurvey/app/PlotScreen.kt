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
import androidx.compose.ui.draw.clipToBounds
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
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import cavesurvey.core.Lrud
import cavesurvey.core.export.ExportData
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
fun PlotScreen(model: AppModel, method: SurveyLayout = SimpleTraverse, initialView: PlotView = PlotView.PLAN,
               initialStation: String? = null) {
    val survey = model.survey ?: return
    // Keyed on the shots themselves, so typing an LRUD doesn't redraw the plot or move the view.
    val shots = remember(model.revision) { survey.shots }
    val data = remember(shots, method) {
        runCatching {
            val layout = method.layout(survey.info, shots)
            PlotData(layout, ExtendedProfile.unfold(layout, shots))
        }
    }
    var view by remember { mutableStateOf(initialView) }
    var showSplays by remember { mutableStateOf(true) }
    var showLabels by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf(initialStation) }
    val plot = data.getOrNull()
    // Positions are in metres; lengths are shown in the survey's own unit.
    val unit = survey.info.lengthUnit
    // Passage sizes: as typed, or estimated from the splays.
    val typedLruds = remember(model.revision) { survey.typedLruds }
    val sizes = remember(shots, typedLruds) { runCatching { ExportData(survey.info, shots, typedLruds) }.getOrNull() }
    val drawing = remember(plot, view) { plot?.let { if (view == PlotView.PLAN) planDrawing(it.layout) else profileDrawing(it) } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackButton({ model.closePlot() }, "Back to shots")
                Spacer(Modifier.size(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(survey.info.name, style = MaterialTheme.typography.titleMedium, color = Field.text, maxLines = 1)
                    Text(summary(plot?.layout, unit), style = MaterialTheme.typography.bodySmall, color = Field.muted,
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                if (wide) {
                    Spacer(Modifier.size(8.dp))
                    ViewToggles(view, { view = it; selected = null }, showSplays, { showSplays = it },
                        showLabels, { showLabels = it }, Modifier)
                }
            }
            if (!wide) {
                ViewToggles(view, { view = it; selected = null }, showSplays, { showSplays = it },
                    showLabels, { showLabels = it }, Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 4.dp))
            }
            HorizontalDivider(color = Field.line)
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                val failure = data.exceptionOrNull()
                when {
                    failure != null -> Message("The plot could not be drawn (${failure.message}). Your shots are not affected.")
                    drawing == null || drawing.names.isEmpty() ->
                        Message("No shots to draw yet. Add a leg on the shot list and it shows here.")
                    else -> PlotCanvas(drawing, view, showSplays, showLabels, selected, { selected = it }, unit,
                        info = {
                            InfoPanel(plot!!, view, selected, unit) { station ->
                                LrudEditor(station, typedLruds[station], sizes?.estimated?.get(station), unit) {
                                    model.setLrud(station, it)
                                }
                            }
                        })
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
    // Plan and Profile fill amber when chosen; Splays and Labels are switches with an amber edge when on.
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        ToolButton("Plan", { onView(PlotView.PLAN) }, on = view == PlotView.PLAN)
        ToolButton("Profile", { onView(PlotView.PROFILE) }, on = view == PlotView.PROFILE)
        Spacer(Modifier.size(6.dp))
        ToolButton("Splays", { onSplays(!splays) }, on = splays, solid = false)
        ToolButton("Labels", { onLabels(!labels) }, on = labels, solid = false)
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
    // Once the user pans or zooms, the view stays put when the notes or the keyboard change size.
    var moved by remember { mutableStateOf(false) }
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

    fun autoFit() { if (!moved) fit() }

    LaunchedEffect(drawing) { moved = false; fit() }

    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier.fillMaxSize()
                // Fit as soon as the size is known, so the first frame drawn already shows the whole survey.
                .onSizeChanged { if (it != canvasSize) { val wider = it.width != canvasSize.width; canvasSize = it; if (wider) fit() else autoFit() } }
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, move, zoom, _ ->
                        moved = true
                        if (zoom != 1f) zoomBy(zoom, centroid)
                        pan += move
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { moved = true; zoomBy(2f, it) },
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

        Box(Modifier.align(Alignment.BottomStart).padding(10.dp).padding(end = 64.dp).onSizeChanged {
            if (it.height != infoHeight) { infoHeight = it.height; autoFit() }
        }) { info() }

        Column(
            Modifier.align(Alignment.BottomEnd).padding(8.dp),
        ) {
            val centre = Offset(canvasSize.width / 2f, canvasSize.height / 2f)
            ZoomButtons({ moved = true; zoomBy(1.6f, centre) }, { moved = true; zoomBy(1 / 1.6f, centre) }, { moved = false; fit() })
        }
    }
}

@Composable
private fun InfoPanel(plot: PlotData, view: PlotView, selected: String?, unit: String,
                      lrud: @Composable (String) -> Unit) {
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
        if (s == null) add(if (view == PlotView.PLAN) "Tap a station to see where it is and its passage size." else "Extended profile, unrolled left to right.")
        add(if (layout.method == SimpleTraverse.METHOD) "Simple traverse for now, loops not adjusted. Survex comes later."
            else "Positions: ${layout.method}.")
    }
    Column(
        Modifier.background(Field.panel.copy(alpha = 0.92f), RoundedCornerShape(Field.corner)).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        lines.forEachIndexed { i, line ->
            Text(line, style = MaterialTheme.typography.bodySmall,
                color = if (i == 0 && selected != null) Field.text else Field.muted)
            // The chosen station's passage size, under its position.
            if (i == 0 && selected != null && layout.stations[selected] != null) {
                key(selected) { lrud(selected) }
            }
        }
    }
}

/**
 * Left, right, up and down at a station, each in a box to type in. A side typed in shows in
 * white; a side never typed shows the estimate from the splays in grey, or nothing when there
 * are no splays that way. Clearing a box goes back to the estimate. Saved when the keyboard's
 * Done is pressed, when another box is picked, or when the station is left.
 */
@Composable
private fun LrudEditor(station: String, typed: Lrud?, estimate: Lrud?, unit: String, onSave: (Lrud) -> Unit) {
    val texts = remember(station) {
        mutableStateListOf(*(typed ?: Lrud.NONE).sides.map { v -> v?.let { lrudText(it) } ?: "" }.toTypedArray())
    }
    val saved by rememberUpdatedState(typed ?: Lrud.NONE)
    val save by rememberUpdatedState(onSave)
    fun commit() {
        val now = Lrud.of(texts.map { t -> t.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } })
        if (now != saved) save(now)
    }
    DisposableEffect(station) { onDispose { commit() } }
    val focus = LocalFocusManager.current
    val est = estimate?.sides ?: List(4) { null }
    Row(Modifier.padding(top = 4.dp, bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom) {
        listOf("L", "R", "U", "D").forEachIndexed { k, label ->
            var focused by remember { mutableStateOf(false) }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = Field.muted)
                BasicTextField(
                    value = texts[k],
                    onValueChange = { v ->
                        val c = v.replace(',', '.')
                        if (c.length <= 6 && c.count { it == '.' } <= 1 && c.all { it.isDigit() || it == '.' }) texts[k] = c
                    },
                    singleLine = true,
                    textStyle = TextStyle(color = Field.text, fontSize = 17.sp, textAlign = TextAlign.Center),
                    cursorBrush = SolidColor(Field.accent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal,
                        imeAction = if (k < 3) ImeAction.Next else ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { commit(); focus.clearFocus() }),
                    modifier = Modifier.size(width = 58.dp, height = 44.dp)
                        .border(1.dp, if (focused) Field.accent else Field.line, RoundedCornerShape(6.dp))
                        .onFocusChanged { f -> if (focused && !f.isFocused) commit(); focused = f.isFocused },
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.Center) {
                            if (texts[k].isEmpty()) est[k]?.let {
                                Text(fmt(it, 1), fontSize = 17.sp, color = Field.muted.copy(alpha = 0.75f))
                            }
                            inner()
                        }
                    },
                )
            }
        }
        Text(Lengths.short(unit), style = MaterialTheme.typography.bodySmall, color = Field.muted,
            modifier = Modifier.padding(bottom = 12.dp))
    }
    if (texts.indices.any { texts[it].isEmpty() && est[it] != null }) {
        Text("Grey: estimated from splays. Type to replace.", style = MaterialTheme.typography.labelSmall, color = Field.muted)
    }
}

/** A typed size as it reads back: 1.5, not 1.50. */
private fun lrudText(v: Double): String = fmt(v, 2).trimEnd('0').trimEnd('.')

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
