package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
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
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Shot?>(null) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        Column(Modifier.fillMaxSize()) {
            Header(survey.info.name, shots, pending, onBack = { model.closeSurvey() })
            model.notice?.let { msg ->
                Row(Modifier.padding(horizontal = 16.dp).clickable { model.notice = null }) { Notice(msg) }
            }
            if (pending > 0) {
                Row(Modifier.padding(horizontal = 16.dp)) {
                    Notice("${plural(pending, "change")} on screen not saved yet. Free some space, then tap Retry saving.")
                }
                BigButton("Retry saving", { model.retry() }, modifier = Modifier.padding(horizontal = 16.dp), primary = true)
            }
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    ShotTable(shots, Modifier.weight(1f).fillMaxHeight(), wide = true) { editing = it }
                    Column(
                        Modifier.width(320.dp).fillMaxHeight().background(Field.panel)
                            .verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        SurvexStrip(model)
                        Controls(next, onByHand = { adding = true }, onPlot = { model.openPlot() }, onSketch = { model.openSketch() })
                    }
                }
            } else {
                ShotTable(shots, Modifier.weight(1f).fillMaxWidth(), wide = false) { editing = it }
                Column(Modifier.fillMaxWidth().background(Field.panel).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SurvexStrip(model)
                    Controls(next, onByHand = { adding = true }, onPlot = { model.openPlot() }, onSketch = { model.openSketch() }, compact = true)
                }
            }
        }
    }

    if (adding) {
        ShotDialog(initial = null, suggestedFrom = next.first, suggestedTo = next.second,
            onDismiss = { adding = false },
            onSave = { r -> adding = false; model.addManual(r.from, r.to, r.distance, r.azimuth, r.clino, r.comment) })
    }
    editing?.let { shot ->
        ShotDialog(initial = shot, suggestedFrom = shot.from ?: "", suggestedTo = shot.to ?: "",
            onDismiss = { editing = null },
            onSave = { r -> editing = null; changesFor(shot, r).takeIf { it.isNotEmpty() }?.let { model.edit(shot.id, it) } },
            onDelete = { editing = null; model.delete(shot.id) },
            onRestore = { editing = null; model.restore(shot.id) })
    }
}

@Composable
private fun Header(name: String, shots: List<Shot>, pending: Int, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BigButton("‹ Surveys", onBack)
        Spacer(Modifier.size(16.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleLarge, color = Field.text)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(if (pending == 0) Field.good else Field.accent)
                Spacer(Modifier.size(8.dp))
                val legs = shots.count { it.isLeg && !it.deleted }
                val splays = shots.count { it.isSplay && !it.deleted }
                Text(
                    (if (pending == 0) "All saved" else "$pending not saved") + " · ${plural(legs, "leg")} · ${plural(splays, "splay")}",
                    style = MaterialTheme.typography.bodySmall, color = Field.muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    HorizontalDivider(color = Field.line)
}

private val columns = listOf(0.9f, 0.9f, 1.1f, 1.1f, 1.0f)
/** Sideways there is room for notes beside the numbers, which keeps rows short. */
private const val NOTE_WEIGHT = 2.6f

@Composable
private fun ShotTable(shots: List<Shot>, modifier: Modifier, wide: Boolean, onTap: (Shot) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(shots.size) { if (shots.isNotEmpty()) state.scrollToItem(shots.size - 1) }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
            listOf("FROM", "TO", "DIST m", "AZI °", "INC °").forEachIndexed { i, h ->
                Text(h, Modifier.weight(columns[i]), style = MaterialTheme.typography.labelMedium, color = Field.muted,
                    textAlign = if (i >= 2) TextAlign.End else TextAlign.Start)
            }
            if (wide) Text("NOTE", Modifier.weight(NOTE_WEIGHT).padding(start = 24.dp),
                style = MaterialTheme.typography.labelMedium, color = Field.muted)
        }
        if (shots.isEmpty()) {
            Text("No shots yet. Tap By hand to type one in.", Modifier.padding(20.dp),
                style = MaterialTheme.typography.bodyLarge, color = Field.muted)
        }
        LazyColumn(Modifier.fillMaxSize(), state = state) {
            items(shots, key = { it.id }) { s -> ShotRow(s, wide) { onTap(s) } }
        }
    }
}

@Composable
private fun ShotRow(s: Shot, wide: Boolean, onTap: () -> Unit) {
    val dim = s.deleted || ShotFlag.EXCLUDED in s.flags
    val color = if (dim || s.isSplay) Field.muted else Field.text
    val deco = if (s.deleted) TextDecoration.LineThrough else TextDecoration.None
    val note = buildList {
        if (s.unsaved) add("not saved yet")
        if (s.deleted) add("deleted, tap to restore")
        if (ShotFlag.DUPLICATE in s.flags) add("duplicate")
        if (ShotFlag.SURFACE in s.flags) add("surface")
        if (ShotFlag.EXCLUDED in s.flags) add("excluded")
        s.comment?.let { add(it) }
    }.joinToString(" · ")
    val noteColor = if (s.unsaved) Field.accent else Field.muted
    Column(Modifier.fillMaxWidth().clickable(onClick = onTap)) {
        HorizontalDivider(color = Field.line)
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (s.isSplay) Field.splayRow else Field.row).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val values = listOf(s.from ?: "?", if (s.isSplay) "–" else s.to ?: "?",
                fmt(s.distance, 2), fmt(s.azimuth, 1), fmt(s.clino, 1))
            values.forEachIndexed { i, v ->
                Text(v, Modifier.weight(columns[i]), color = color,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (i < 2 && !s.isSplay) FontWeight.SemiBold else FontWeight.Normal,
                        textDecoration = deco),
                    textAlign = if (i >= 2) TextAlign.End else TextAlign.Start)
            }
            if (wide) Text(note, Modifier.weight(NOTE_WEIGHT).padding(start = 24.dp), color = noteColor,
                style = MaterialTheme.typography.bodySmall, maxLines = 2)
        }
        if (!wide && note.isNotEmpty()) {
            Text(note, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
                style = MaterialTheme.typography.bodySmall, color = noteColor)
        }
    }
}

@Composable
private fun Controls(next: Pair<String, String>, onByHand: () -> Unit, onPlot: () -> Unit, onSketch: () -> Unit = {}, compact: Boolean = false) {
    val nextLeg: @Composable (Modifier) -> Unit = { m ->
        Text(
            "Next leg ${next.first} → ${next.second}", m,
            style = MaterialTheme.typography.titleMedium, color = Field.text,
        )
    }
    if (compact) {
        // Upright there is room for the lineplot button beside the next leg's stations.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            nextLeg(Modifier.weight(1f))
            BigButton("Lineplot", onPlot)
            Spacer(Modifier.size(8.dp))
            BigButton("Sketch", onSketch)
        }
    } else {
        nextLeg(Modifier)
    }
    if (!compact) {
        Column(Modifier.fillMaxWidth().background(Field.warnBg, RoundedCornerShape(14.dp)).padding(14.dp)) {
            Text("BRIC4 not connected", style = MaterialTheme.typography.labelLarge, color = Field.warnText)
            Text("The instrument link comes in the next phase. Type shots in by hand for now.",
                style = MaterialTheme.typography.bodySmall, color = Field.warnText)
        }
    }
    val buttons: @Composable (Modifier) -> Unit = { m ->
        BigButton("Shot", {}, m, enabled = false)
        BigButton("Scan", {}, m, enabled = false)
        BigButton("By hand", onByHand, m, primary = true)
    }
    if (compact) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { buttons(Modifier.weight(1f)) }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { buttons(Modifier.fillMaxWidth()) }
        Spacer(Modifier.size(8.dp))
        BigButton("Lineplot", onPlot, Modifier.fillMaxWidth())
        BigButton("Sketch", onSketch, Modifier.fillMaxWidth())
    }
}

fun fmt(v: Double, decimals: Int): String = String.format(Locale.ROOT, "%.${decimals}f", v)

/** The next leg's stations: from the last leg's to-station, to the next number after it. */
fun nextStations(shots: List<Shot>): Pair<String, String> {
    val last = shots.lastOrNull { it.isLeg && !it.deleted } ?: return "0" to "1"
    val from = last.to!!
    return from to nextName(from, shots)
}

/** "7" gives "8", "A12" gives "A13"; skips names already used. */
fun nextName(name: String, shots: List<Shot>): String {
    val used = shots.flatMap { listOfNotNull(it.from, it.to) }.toSet()
    val m = Regex("^(.*?)(\\d+)$").find(name)
    var candidate: String
    var n = 1L
    if (m != null) {
        val prefix = m.groupValues[1]
        var num = m.groupValues[2].toLong() + 1
        candidate = prefix + num
        while (candidate in used) { num++; candidate = prefix + num }
    } else {
        candidate = name + n
        while (candidate in used) { n++; candidate = name + n }
    }
    return candidate
}
