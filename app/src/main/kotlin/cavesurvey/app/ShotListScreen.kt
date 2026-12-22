package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cavesurvey.core.Backsights
import cavesurvey.core.Lengths
import cavesurvey.app.instrument.InstrumentButton
import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotRow
import cavesurvey.core.Stations
import cavesurvey.core.Extend
import cavesurvey.core.plot.ExtendedProfile
import cavesurvey.core.ShotExtend
import cavesurvey.core.survex.CavernLayout
import java.util.Locale

/**
 * The shot list. On the Tab Active2 held sideways (about 960 dp wide) the list and the
 * controls sit side by side; held upright, or on a phone, the controls move below the list.
 */
@Composable
fun ShotListScreen(model: AppModel) {
    val survey = model.survey ?: return
    // Read the revision so the screen redraws after every save.
    val shots = remember(model.revision) { survey.shots }
    val pending = remember(model.revision) { survey.pendingCount }
    val next = remember(model.revision) { nextStations(shots) }
    // Backsights get a quiet blue row; one more than 2° off its foresight gets a red row.
    val backsights = remember(model.revision) { Backsights.checks(shots, survey.info) }
    // Which way each leg runs on the extended profile, worked out the way the sketch does it.
    val survex = model.survex
    val extends = remember(model.revision, survex) {
        runCatching {
            val layout = CavernLayout(survex).layout(survey.info, shots)
            ExtendedProfile.shotDirections(ExtendedProfile.unfold(layout, shots), shots)
        }.getOrDefault(emptyMap())
    }
    val onExtend: (Shot, Extend?) -> Unit = { shot, e -> model.setExtend(shot, e) }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Shot?>(null) }
    var renaming by remember { mutableStateOf<ShotRow.Leg?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    val unit = survey.info.lengthUnit

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        val tools: @Composable () -> Unit = {
            // Icons in place of words; holding one shows its name.
            IconTool(ShotListIcons.addShot, "Add a shot", { adding = true })
            IconTool(ShotListIcons.lineplot, "Lineplot", { model.openPlot() })
            IconTool(ShotListIcons.sketch, "Sketch", { model.openSketch() })
            IconTool(ShotListIcons.export, "Export", { exporting = true })
            if (wide) IconTool(ShotListIcons.stats, "Statistics", { model.openSurveyStats() })
            SplayToggle(model.showSplays, shots.count { it.isSplay && !it.deleted }) { model.toggleSplays() }
        }
        // Upright Stats sits in the top bar, beside Details.
        val stats: @Composable () -> Unit = { IconTool(ShotListIcons.stats, "Statistics", { model.openSurveyStats() }) }
        Column(Modifier.fillMaxSize()) {
            Header(survey.info.name, shots, pending, onBack = { model.closeSurvey() }, onDetails = { details = true },
                tools = if (wide) tools else stats, instrument = { InstrumentButton(model.instrument) })
            if (!wide) {
                // Upright the toolbar gets its own row, with the next leg at its end.
                Row(
                    Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(TOOL_GAP),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tools()
                    Spacer(Modifier.weight(1f))
                    Text("Next ${next.first} → ${next.second}", style = MaterialTheme.typography.labelLarge,
                        color = Field.text, maxLines = 1)
                }
                HorizontalDivider(color = Field.line)
            }
            model.notice?.let { msg ->
                Row(Modifier.padding(horizontal = 12.dp).clickable { model.notice = null }) { Notice(msg) }
            }
            if (pending > 0) {
                Row(Modifier.padding(horizontal = 12.dp)) {
                    Notice("${plural(pending, "change")} on screen not saved yet. Free some space, then tap Retry saving.")
                }
                BigButton("Retry saving", { model.retry() }, modifier = Modifier.padding(horizontal = 12.dp), primary = true)
            }
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    ShotTable(shots, model.showSplays, backsights, extends, onExtend, Modifier.weight(1f).fillMaxHeight(), wide = true, unit = unit, onRenameLeg = { renaming = it }) { editing = it }
                    Column(
                        Modifier.width(280.dp).fillMaxHeight().background(Field.panel)
                            .verticalScroll(rememberScrollState()).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Next leg ${next.first} → ${next.second}", style = MaterialTheme.typography.titleMedium, color = Field.text)
                        SurvexStrip(model)
                    }
                }
            } else {
                ShotTable(shots, model.showSplays, backsights, extends, onExtend, Modifier.weight(1f).fillMaxWidth(), wide = false, unit = unit, onRenameLeg = { renaming = it }) { editing = it }
                Column(Modifier.fillMaxWidth().background(Field.panel).padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SurvexStrip(model)
                }
            }
        }
    }

    if (exporting) ExportDialog(survey, model.survex) { exporting = false }
    if (details) DetailsDialog(survey.info, onDismiss = { details = false }) { info ->
        details = false
        model.updateDetails(info)
    }
    if (adding) {
        ShotDialog(initial = null, suggestedFrom = next.first, suggestedTo = next.second,
            onDismiss = { adding = false },
            onSave = { r -> adding = false; model.addManual(r.from, r.to, r.distance, r.azimuth, r.clino, r.comment) },
            lengthUnit = unit)
    }
    renaming?.let { leg ->
        LegRenameDialog(leg, onDismiss = { renaming = null }) { from, to ->
            renaming = null
            model.editAll(leg.shots.map { it.id }, mapOf("from" to from, "to" to to))
        }
    }
    editing?.let { shot ->
        ShotDialog(initial = shot, suggestedFrom = shot.from ?: "", suggestedTo = shot.to ?: "",
            onDismiss = { editing = null },
            onSave = { r -> editing = null; changesFor(shot, r).takeIf { it.isNotEmpty() }?.let { model.edit(shot.id, it) } },
            onDelete = { editing = null; model.delete(shot.id) },
            onRestore = { editing = null; model.restore(shot.id) },
            lengthUnit = unit)
    }
}

/**
 * The slim bar along the top: back, the survey's name and state, the toolbar when wide, and
 * the instrument button with its connected dot at the end.
 */
@Composable
private fun Header(name: String, shots: List<Shot>, pending: Int, onBack: () -> Unit, onDetails: () -> Unit,
                   tools: (@Composable () -> Unit)?, instrument: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BackButton(onBack, "Back to surveys")
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, color = Field.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(if (pending == 0) Field.good else Field.accent)
                Spacer(Modifier.size(6.dp))
                // A BRIC4 leg is three shots between the same stations; count it once.
                val legs = shots.filter { it.isLeg && !it.deleted }.map { setOf(it.from, it.to) }.distinct().size
                val splays = shots.count { it.isSplay && !it.deleted }
                Text(
                    (if (pending == 0) "All saved" else "$pending not saved") + " · ${plural(legs, "leg")} · ${plural(splays, "splay")}",
                    style = MaterialTheme.typography.bodySmall, color = Field.muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(TOOL_GAP), verticalAlignment = Alignment.CenterVertically) {
            // Cave, team and sketcher, for the survey sheet and exports.
            IconTool(ShotListIcons.details, "Survey details", onDetails)
            tools?.invoke()
            instrument()
        }
    }
    HorizontalDivider(color = Field.line)
}

/**
 * Shows or hides the splay rows. Shown is lit up in the accent colour, like the other buttons
 * that are switched on; hidden is plain white, struck through, with the hidden splays counted
 * in its corner so they aren't forgotten.
 */
@Composable
private fun SplayToggle(shown: Boolean, splays: Int, onToggle: () -> Unit) {
    if (shown) IconTool(ShotListIcons.splays, "Splays shown: tap to hide", onToggle, on = true, solid = false)
    else IconTool(ShotListIcons.splaysHidden, "${plural(splays, "splay")} hidden: tap to show", onToggle,
        badge = if (splays == 0) null else if (splays > 99) "99+" else "$splays")
}

/**
 * Between toolbar icons. Each 40 dp icon already has a 48 dp tap area, so they sit 52 dp
 * apart: close, but no glove touches two.
 */
private val TOOL_GAP = 4.dp

/** The shot numbers: smaller than body text, so more of the survey fits on the screen. */
@Composable
private fun shotText() = MaterialTheme.typography.bodyMedium
/** Notes under a shot. */
@Composable
private fun noteText() = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp)

private val columns = listOf(0.9f, 0.9f, 1.1f, 1.1f, 1.0f)
/** Sideways there is room for notes beside the numbers, which keeps rows short. */
private const val NOTE_WEIGHT = 2.6f
/** The extended profile arrow's column: narrow, but wide enough to tap with gloves. */
private val EXTEND_WIDTH = 44.dp
/** The numbers' height when a note follows on the line below. */
private val NOTE_ROW = 24.dp

@Composable
private fun ShotTable(shots: List<Shot>, showSplays: Boolean, backsights: Map<Long, Backsights.Check>, extends: Map<Long, ShotExtend>,
                      onExtend: (Shot, Extend?) -> Unit, modifier: Modifier, wide: Boolean, unit: String,
                      onRenameLeg: (ShotRow.Leg) -> Unit, onTap: (Shot) -> Unit) {
    val state = rememberLazyListState()
    // A leg taken as several shots shows as one row; tap it to see the shots behind it.
    // Hidden splays are taken out after grouping, so the legs group just as they do with them shown.
    val rows = remember(shots, showSplays) {
        ShotRow.of(shots).filter { showSplays || !(it is ShotRow.Single && it.shot.isSplay) }
    }
    var open by remember { mutableStateOf(setOf<Long>()) }
    LaunchedEffect(shots.size, showSplays) { if (rows.isNotEmpty()) state.scrollToItem(rows.size - 1) }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp)) {
            listOf("FROM", "TO", "DIST ${Lengths.short(unit)}", "AZI °", "INC °").forEachIndexed { i, h ->
                Text(h, Modifier.weight(columns[i]), style = MaterialTheme.typography.labelMedium, color = Field.muted,
                    textAlign = if (i >= 2) TextAlign.End else TextAlign.Start)
            }
            Text("EXT", Modifier.width(EXTEND_WIDTH), style = MaterialTheme.typography.labelMedium, color = Field.muted,
                textAlign = TextAlign.Center)
            if (wide) Text("NOTE", Modifier.weight(NOTE_WEIGHT).padding(start = 20.dp),
                style = MaterialTheme.typography.labelMedium, color = Field.muted)
        }
        if (shots.isEmpty()) {
            Text("No shots yet. Tap the BRIC4 button at the top right to connect, or tap the + button to type one in.", Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyLarge, color = Field.muted)
        } else if (rows.isEmpty()) {
            Text("Only splays so far, and they are hidden. Tap the splay button at the top to show them.", Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyLarge, color = Field.muted)
        }
        LazyColumn(Modifier.fillMaxSize(), state = state) {
            for (r in rows) when (r) {
                is ShotRow.Single -> item(key = r.key) {
                    ShotLine(r.shot, wide, backsights[r.shot.id]?.agrees, extend = extends[r.shot.id],
                        onExtend = { e -> onExtend(r.shot, e) }) { onTap(r.shot) }
                }
                is ShotRow.Leg -> {
                    val expanded = r.key in open
                    item(key = r.key) {
                        LegLine(r, wide, unit, expanded, Backsights.agree(r.shots.mapNotNull { backsights[it.id] }),
                            extends[r.shots.first().id], { e -> onExtend(r.shots.first(), e) }) { open = if (expanded) open - r.key else open + r.key }
                    }
                    if (expanded) {
                        items(r.shots, key = { -it.id }) { s -> ShotLine(s, wide, backsights[s.id]?.agrees, inLeg = true) { onTap(s) } }
                        item(key = "rename-${r.key}") {
                            Row(Modifier.fillMaxWidth().background(Field.panel).padding(start = 28.dp, end = 16.dp, top = 2.dp, bottom = 6.dp)) {
                                BigButton("Rename leg", { onRenameLeg(r) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A leg taken as several shots: their average, with how many shots and a marker to open them. */
@Composable
private fun LegLine(leg: ShotRow.Leg, wide: Boolean, unit: String, expanded: Boolean, backsight: Boolean?,
                    extend: ShotExtend?, onExtend: (Extend?) -> Unit, onTap: () -> Unit) {
    val (dd, da, dc) = leg.spread
    val note = buildList {
        if (leg.unsaved) add("not saved yet")
        // Upright the ×3 says enough; the spread shows when the leg is opened.
        if (wide || expanded) add("${leg.shots.size} shots, within ${fmt(dd, 2)} ${Lengths.short(unit)}, ${fmt(da, 1)}°, ${fmt(dc, 1)}°")
        if (ShotFlag.DUPLICATE in leg.shots[0].flags) add("duplicate")
        if (ShotFlag.SURFACE in leg.shots[0].flags) add("surface")
        leg.shots.mapNotNull { it.comment }.distinct().forEach { add(it) }
    }.joinToString(" · ")
    val noteColor = if (leg.unsaved) Field.accent else if (backsight == false) Field.backsightNote else Field.muted
    val rowBg = backsightBackground(backsight)
    Column(Modifier.fillMaxWidth().then(rowBg).clickable(onClick = onTap)) {
        HorizontalDivider(color = Field.line)
        ShotRowLayout(wide, note, noteColor, Field.row, Modifier.padding(horizontal = 16.dp),
            extend = { h -> ExtendCell(leg.shots.first(), extend, onExtend, h) }) {
            val values = listOf(leg.from, leg.to, fmt(leg.distance, 2), fmt(leg.azimuth, 1), fmt(leg.clino, 1))
            values.forEachIndexed { i, v ->
                Row(Modifier.weight(columns[i]), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (i >= 2) Arrangement.End else Arrangement.Start) {
                    Text(v, color = Field.text,
                        style = shotText().copy(fontWeight = if (i < 2) FontWeight.SemiBold else FontWeight.Normal))
                    if (i == 1) {
                        Spacer(Modifier.size(6.dp))
                        // "×3", and an arrow showing whether the shots are open.
                        Text("×${leg.shots.size} ${if (expanded) "▾" else "▸"}",
                            Modifier.background(Field.surface, RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelMedium, color = Field.accent, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ShotLine(s: Shot, wide: Boolean, backsight: Boolean?, inLeg: Boolean = false,
                     extend: ShotExtend? = null, onExtend: (Extend?) -> Unit = {}, onTap: () -> Unit) {
    val dim = s.deleted || ShotFlag.EXCLUDED in s.flags
    // On a red row grey text would be hard to read, so it keeps full brightness.
    val color = if (dim || ((s.isSplay || inLeg) && backsight != false)) Field.muted else Field.text
    val deco = if (s.deleted) TextDecoration.LineThrough else TextDecoration.None
    val note = buildList {
        if (s.unsaved) add("not saved yet")
        if (s.deleted) add("deleted, tap to restore")
        if (ShotFlag.DUPLICATE in s.flags) add("duplicate")
        if (ShotFlag.SURFACE in s.flags) add("surface")
        if (ShotFlag.EXCLUDED in s.flags) add("excluded")
        s.comment?.let { add(it) }
    }.joinToString(" · ")
    // backsight: null for an ordinary shot, true when it agrees with its foresight, false when not.
    val noteColor = if (s.unsaved) Field.accent else if (backsight == false) Field.backsightNote else Field.muted
    val rowBg = backsightBackground(backsight)
    Column(Modifier.fillMaxWidth().then(rowBg).clickable(onClick = onTap)) {
        HorizontalDivider(color = Field.line)
        ShotRowLayout(wide, note, noteColor, if (s.isSplay || inLeg) Field.splayRow else Field.row,
            Modifier.background(if (inLeg && backsight == null) Field.panel else androidx.compose.ui.graphics.Color.Transparent)
                .padding(start = if (inLeg) 28.dp else 16.dp, end = 16.dp),
            // The shots under an opened leg share its arrow, so they show none.
            extend = { h -> ExtendCell(s, if (inLeg) null else extend, onExtend, h) }) {
            val values = listOf(s.from ?: "?", if (s.isSplay) "–" else s.to ?: "?",
                fmt(s.distance, 2), fmt(s.azimuth, 1), fmt(s.clino, 1))
            values.forEachIndexed { i, v ->
                Text(v, Modifier.weight(columns[i]), color = color,
                    style = shotText().copy(
                        fontWeight = if (i < 2 && !s.isSplay && !inLeg) FontWeight.SemiBold else FontWeight.Normal,
                        textDecoration = deco),
                    textAlign = if (i >= 2) TextAlign.End else TextAlign.Start)
            }
        }
    }
}

/**
 * One row of the shot list: the numbers, the EXT arrow, and the note. Sideways the note sits
 * in its own column; upright it goes straight under the numbers, and the arrow's tap area
 * runs the full height of both so it stays easy to hit with gloves.
 */
@Composable
private fun ShotRowLayout(wide: Boolean, note: String, noteColor: androidx.compose.ui.graphics.Color, minHeight: androidx.compose.ui.unit.Dp,
                          modifier: Modifier, extend: @Composable (arrowHeight: androidx.compose.ui.unit.Dp) -> Unit, numbers: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val noteBelow = !wide && note.isNotEmpty()
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).then(modifier), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(columns.sum()), verticalArrangement = Arrangement.Center) {
            // With a note under them the numbers need less height; the note makes up the rest.
            Row(Modifier.fillMaxWidth().heightIn(min = if (noteBelow) NOTE_ROW else minHeight),
                verticalAlignment = Alignment.CenterVertically, content = numbers)
            if (noteBelow) Text(note, Modifier.padding(bottom = 3.dp),
                style = noteText(), color = noteColor)
        }
        // With a note below, the arrow lines up with the numbers rather than the middle of the row.
        extend(if (noteBelow) NOTE_ROW else minHeight)
        if (wide) Text(note, Modifier.weight(NOTE_WEIGHT).padding(start = 20.dp), color = noteColor,
            style = noteText(), maxLines = 2)
    }
}

/** Backsight rows: null for an ordinary shot, quiet blue when it agrees with its foresight, red when not. */
private fun backsightBackground(backsight: Boolean?): Modifier = when (backsight) {
    true -> Modifier.background(Field.backsightGood)
    false -> Modifier.background(Field.backsight)
    null -> Modifier
}

/**
 * The leg's arrow on the extended profile: → right, ← left, ↕ vertical, seen from its
 * from-station. Grey when it just follows the passage, white and bold when someone set it.
 * Tapping it offers the four choices. Splays and deleted shots have none.
 */
@Composable
private fun ExtendCell(s: Shot, extend: ShotExtend?, onExtend: (Extend?) -> Unit, arrowHeight: androidx.compose.ui.unit.Dp = Field.row) {
    if (extend == null || s.deleted) {
        Spacer(Modifier.width(EXTEND_WIDTH))
        return
    }
    var open by remember { mutableStateOf(false) }
    Box(Modifier.width(EXTEND_WIDTH).fillMaxHeight().heightIn(min = Field.row).clickable { open = true },
        contentAlignment = Alignment.TopCenter) {
        Box(Modifier.heightIn(min = arrowHeight), contentAlignment = Alignment.Center) {
            Text(arrow(extend.extend), style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp,
                fontWeight = if (extend.chosen) FontWeight.Bold else FontWeight.Normal),
                color = if (extend.chosen) Field.text else Field.muted)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Field.raised) {
            ExtendChoices(s.from ?: "", s.to ?: "", extend) { e -> open = false; onExtend(e) }
        }
    }
}

/** The extended profile choices for one leg; [onPick] gets null for "follow the passage". */
@Composable
fun ExtendChoices(from: String, to: String, extend: ShotExtend, onPick: (Extend?) -> Unit) {
    Column {
        Text("Extended profile, $from → $to", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge, color = Field.muted)
        val choices = listOf(Extend.RIGHT to "Right", Extend.LEFT to "Left", Extend.VERTICAL to "Vertical", null to "Follow the passage")
        for ((e, label) in choices) {
            val current = if (extend.chosen) extend.extend == e else e == null
            DropdownMenuItem(
                text = {
                    Text((e?.let { arrow(it) + "  " } ?: "") + label + (if (current) "  ✓" else ""),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (current) FontWeight.Bold else FontWeight.Normal),
                        color = Field.text)
                },
                onClick = { onPick(e) },
                modifier = Modifier.heightIn(min = Field.touch),
            )
        }
    }
}

private fun arrow(e: Extend) = when (e) {
    Extend.RIGHT -> "→"
    Extend.LEFT -> "←"
    Extend.VERTICAL -> "↕"
}

fun fmt(v: Double, decimals: Int): String = String.format(Locale.ROOT, "%.${decimals}f", v)

/** The next leg's stations. Instrument shots use the same rule (see [Stations]). */
fun nextStations(shots: List<Shot>): Pair<String, String> = Stations.next(shots)

/** "7" gives "8", "A12" gives "A13", "A15a" gives "A15b"; skips names already used (see [Stations.nextName]). */
fun nextName(name: String, shots: List<Shot>): String = Stations.nextName(name, shots)
