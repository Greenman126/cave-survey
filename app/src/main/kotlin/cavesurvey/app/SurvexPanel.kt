package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cavesurvey.core.Lengths
import cavesurvey.core.Shot
import cavesurvey.core.stats.StatsFormat
import cavesurvey.core.stats.SurveyStats
import cavesurvey.core.survex.CavernMessage
import cavesurvey.core.survex.LoopClosure
import cavesurvey.core.survex.SurvexResult
import java.util.Locale

/** What the Survex line on the shot list says, and in which colour. */
data class SurvexLine(val text: String, val colour: Color, val hasDetails: Boolean)

/**
 * [stats], when given and worked out from this Survex run, supplies the loop count and the
 * worst closure, so a leg shot three times or shot back isn't counted as a loop of its own.
 */
fun survexLine(r: SurvexResult?, busy: Boolean, current: Boolean, stats: SurveyStats? = null): SurvexLine {
    if (r == null) return SurvexLine("Survex: working it out…", Field.muted, false)
    val updating = if (busy || !current) " (updating…)" else ""
    val errors = r.errors.size
    val warnings = r.warnings.size
    return when {
        errors > 0 -> SurvexLine("Survex: ${plural(errors, "error")} to fix. Tap to see$updating", Field.danger, true)
        !r.processed -> SurvexLine("Survex: ${r.problem ?: "no results"}$updating", Field.muted, r.log.isNotEmpty())
        else -> {
            val fromStats = stats != null && current && stats.positionsFrom == SurveyStats.Source.SURVEX
            val loops = if (fromStats) stats!!.loops else r.loops.size
            val worst = if (fromStats) stats!!.worstLoop?.percent else r.loops.mapNotNull { it.percent }.maxOrNull()
            val loopText = when {
                loops == 0 -> "no loops"
                worst != null -> "${plural(loops, "loop")}, worst ${pct(worst)}"
                else -> plural(loops, "loop")
            }
            val warnText = if (warnings > 0) ", ${plural(warnings, "warning")}" else ""
            SurvexLine("Survex: $loopText$warnText$updating", if (warnings > 0) Field.accent else Field.good, true)
        }
    }
}

private fun pct(p: Double) = String.format(Locale.ROOT, "%.1f%%", p)
/** A length cavern gave in metres, shown in the survey's unit. */
private fun len(metres: Double, unit: String) =
    String.format(Locale.ROOT, "%.2f %s", Lengths.fromMetres(metres, unit), Lengths.short(unit))

private val cavernMetres = Regex("""(\d+\.\d+)m\b""")

/** Cavern's totals give lengths in metres ("122.53m"); a feet survey sees them in feet. */
fun inSurveyUnit(line: String, unit: String): String =
    if (!Lengths.isFeet(unit)) line
    else cavernMetres.replace(line) { mr -> len(mr.groupValues[1].toDouble(), unit) }

/** The survey's length and vertical range in one line, counted as on the statistics page. */
fun totalsLine(st: SurveyStats): String {
    if (st.legs == 0) return "No legs yet"
    val length = "${StatsFormat.length(st.length, st.unit)} surveyed"
    return st.verticalRange?.let { "$length · ${StatsFormat.length(it, st.unit)} vertical" } ?: length
}

/**
 * The survey's surveyed length and vertical range (splays, backsights, repeat readings and
 * duplicate legs left out, as on the statistics page), with Survex's verdict under it.
 * Tap it for loop closures and messages.
 */
@Composable
fun SurvexStrip(model: AppModel, modifier: Modifier = Modifier) {
    val survey = model.survey ?: return
    val r = model.survex
    val current = remember(model.revision, r) { r != null && r.isFor(survey.info, survey.shots) }
    val stats = remember(model.revision, r) { SurveyStats.of(survey.info, survey.shots, r) }
    val line = survexLine(r, model.survexBusy, current, stats)
    var open by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxWidth().heightIn(min = Field.touch)
            .background(Field.raised, RoundedCornerShape(Field.corner))
            .clickable(enabled = line.hasDetails) { open = true }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(totalsLine(stats), style = MaterialTheme.typography.titleMedium, color = Field.text, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(line.colour)
            Spacer(Modifier.size(8.dp))
            Text(line.text, style = MaterialTheme.typography.bodySmall,
                color = if (line.colour == Field.danger) Field.danger else Field.muted, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
        }
    }
    if (open && r != null) SurvexDialog(r, survey.shots, onDismiss = { open = false }, lengthUnit = survey.info.lengthUnit)
}

/** Loop closures, Survex's errors and warnings tied to their shots, and cavern's own output. */
@Composable
fun SurvexDialog(r: SurvexResult, shots: List<Shot>, onDismiss: () -> Unit, lengthUnit: String = Lengths.METRES) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        SurvexDetails(r, shots, onDismiss, Modifier.padding(16.dp).widthIn(max = 720.dp), lengthUnit)
    }
}

@Composable
fun SurvexDetails(
    r: SurvexResult, shots: List<Shot>, onDismiss: () -> Unit, modifier: Modifier = Modifier,
    lengthUnit: String = Lengths.METRES,
) {
    var showOutput by remember { mutableStateOf(false) }
    val byId = remember(shots) { shots.associateBy { it.id } }
    Column(
        modifier.background(Field.panel, RoundedCornerShape(18.dp)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Survex", style = MaterialTheme.typography.titleLarge, color = Field.text)
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            r.problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Field.warnText) }
            val messages = r.messages.filter { it.level != CavernMessage.Level.INFO }
            if (messages.isNotEmpty()) {
                Section("Errors and warnings")
                // The same message on many shots (say a compass warning on every splay) is shown once.
                val grouped = messages.groupBy { it.level to it.text }
                for ((key, group) in grouped.entries.sortedBy { it.key.first.ordinal }) {
                    val (level, text) = key
                    val places = group.map { msg ->
                        val shot = msg.shotId?.let { byId[it] }
                        when {
                            shot != null -> "${shot.from ?: "?"} → ${shot.to?.takeIf { it.isNotEmpty() } ?: "splay"}"
                            msg.line != null -> "line ${msg.line}"
                            else -> null
                        }
                    }.filterNotNull()
                    val where = when {
                        places.isEmpty() -> ""
                        places.size == 1 -> "Shot ${places[0]}: "
                        places.size <= 4 -> "Shots ${places.joinToString(", ")}: "
                        else -> "${places.size} shots (${places.take(3).joinToString(", ")} and more): "
                    }
                    val error = level == CavernMessage.Level.ERROR
                    Text((if (error) "Error. " else "Warning. ") + where + text,
                        style = MaterialTheme.typography.bodyMedium, color = if (error) Field.danger else Field.warnText)
                }
                if (r.errors.isNotEmpty()) {
                    Text("Fix the shot and Survex runs again. Until then the lineplot uses the simple traverse.",
                        style = MaterialTheme.typography.bodySmall, color = Field.muted)
                }
            }
            if (r.processed) {
                Section(if (r.loops.isEmpty()) "Loops: none yet" else "Loops, worst first")
                for (loop in r.loops.sortedByDescending { it.e ?: it.percent ?: 0.0 }) LoopRow(loop, lengthUnit)
                if (r.loops.isNotEmpty()) {
                    Text("Survex spreads each loop's miss over its legs. Moved is how far the end had to shift.",
                        style = MaterialTheme.typography.bodySmall, color = Field.muted)
                }
            }
            if (r.summary.isNotEmpty() || r.exitCode != null) {
                Section("Totals")
                for (line in r.summary) Text(inSurveyUnit(line, lengthUnit), style = MaterialTheme.typography.bodySmall, color = Field.muted)
                if (r.exitCode != null || r.timedOut) {
                    Text("Survex took ${r.millis} ms." + if (r.legsOnly) " It is given the legs only; the app draws splays itself." else "",
                        style = MaterialTheme.typography.bodySmall, color = Field.muted)
                }
            }
            if (showOutput) {
                HorizontalDivider(color = Field.line)
                Text(r.log.ifBlank { "No output." }, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = Field.muted)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BigButton(if (showOutput) "Hide output" else "Survex output", { showOutput = !showOutput }, Modifier.weight(1f))
            BigButton("Close", onDismiss, Modifier.weight(1f), primary = true)
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.labelLarge, color = Field.accent)
}

@Composable
private fun LoopRow(loop: LoopClosure, unit: String) {
    Column(Modifier.fillMaxWidth().background(Field.surface, RoundedCornerShape(12.dp)).padding(12.dp)) {
        Text(loop.stations.joinToString(" → "), style = MaterialTheme.typography.bodyMedium, color = Field.text)
        val percent = loop.percent?.let { " (${pct(it)})" } ?: ""
        Text("${plural(loop.legs, "leg")}, ${len(loop.length, unit)} long, moved ${len(loop.moved, unit)}$percent",
            style = MaterialTheme.typography.bodySmall, color = Field.muted)
    }
}
