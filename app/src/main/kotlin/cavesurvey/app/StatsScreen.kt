package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cavesurvey.core.Lengths
import cavesurvey.core.stats.StatsFormat
import cavesurvey.core.stats.StatsTotals
import cavesurvey.core.stats.SurveyStats
import java.time.format.DateTimeFormatter

private val statsDate = DateTimeFormatter.ofPattern("d MMM yyyy")

/** Figures for the open survey, from the shot list's Stats button. */
@Composable
fun SurveyStatsScreen(model: AppModel) {
    val survey = model.survey ?: return
    val survex = model.survex
    val stats = remember(model.revision, survex) { SurveyStats.of(survey.info, survey.shots, survex) }
    SurveyStatsPage(stats, survexBusy = model.survexBusy, onBack = { model.closeStats() })
}

/** Figures across every survey, from the survey list's Stats button. */
@Composable
fun AllStatsScreen(model: AppModel) {
    AllStatsPage(model.allStats, model.allStatsLoading, model.allStatsUnreadable, onBack = { model.closeStats() })
}

@Composable
fun SurveyStatsPage(st: SurveyStats, survexBusy: Boolean = false, onBack: () -> Unit) {
    val u = st.unit
    fun len(m: Double) = StatsFormat.length(m, u)
    StatsFrame("Statistics", st.name, onBack) {
        BigFigures(
            "Surveyed" to len(st.length),
            "Vertical range" to (st.verticalRange?.let { len(it) } ?: "–"),
            "Horizontal extent" to (st.horizontalExtent?.let { len(it.distance) } ?: "–"),
        )
        if (st.legs == 0 && st.duplicateLegs == 0 && st.surfaceLegs == 0) {
            Note("No legs yet. Figures show up once there are shots between stations.")
        }
        Section("Length") {
            Fact("Legs", "${st.legs}" + if (st.legReadings > st.legs) " (${plural(st.legReadings, "reading")})" else "")
            Fact("Surveyed length", len(st.length))
            Fact("Plan length", len(st.planLength))
            Fact("Vertical length", len(st.verticalLength))
            st.averageLeg?.let { Fact("Average leg", len(it)) }
            st.longestLeg?.let { Fact("Longest leg", "${it.from} → ${it.to}, ${len(it.length)}") }
            Fact("Stations", "${st.stations}")
            Fact("Splays", "${st.splays}")
            if (st.duplicateLegs > 0) Fact("Duplicate legs", "${st.duplicateLegs}, ${len(st.duplicateLength)}, not counted")
            if (st.surfaceLegs > 0) Fact("Surface legs", "${st.surfaceLegs}, ${len(st.surfaceLength)}, not counted")
        }
        if (st.positionsFrom != null) {
            Section("Depth and extent") {
                // Heights are measured from the start station, which Survex puts at 0.
                fun at(h: SurveyStats.StationHeight) =
                    if (h.station == st.start) "${h.station}, the start"
                    else "${h.station}, ${StatsFormat.height(h.height, u)}" + (st.start?.let { " from $it" } ?: "")
                st.highest?.let { Fact("Highest", at(it)) }
                st.lowest?.let { Fact("Lowest", at(it)) }
                st.verticalRange?.let { Fact("Vertical range", len(it)) }
                st.horizontalExtent?.let { Fact("Horizontal extent", "${it.a} to ${it.b}, ${len(it.distance)}") }
                st.northSouth?.let { Fact("North–south", len(it)) }
                st.eastWest?.let { Fact("East–west", len(it)) }
            }
            Section("Loops") {
                Fact("Loops", "${st.loops}")
                st.worstLoop?.let {
                    Fact("Worst closure", "${StatsFormat.percent(it.percent)}, ${len(it.miss)} over ${len(it.length)}")
                }
            }
        }
        val source = when (st.positionsFrom) {
            SurveyStats.Source.SURVEX -> "Heights, extents and loop closures are Survex's, with loops adjusted."
            SurveyStats.Source.LINEPLOT -> if (survexBusy) "Heights and extents are from the lineplot until Survex finishes."
                else "Heights and extents are from the lineplot, with loops not adjusted, because Survex hasn't run on these shots."
            null -> null
        }
        source?.let { Note(it) }
        st.notes.forEach { Note(it) }
        Note("Each leg counts once, however many times it was shot or shot back. Splays, duplicate legs and " +
            "surface legs aren't counted. Lengths are along the tape.")
    }
}

@Composable
fun AllStatsPage(all: List<SurveyStats>, loading: Boolean, unreadable: Int, onBack: () -> Unit) {
    val t = remember(all) { StatsTotals.of(all) }
    val main = t.mainUnit
    val other = if (main == Lengths.FEET) Lengths.METRES else Lengths.FEET
    val mixed = t.feetLength > 0 && t.metresLength > 0
    StatsFrame("Statistics", "All surveys", onBack) {
        BigFigures(
            "Surveyed" to StatsFormat.length(t.length, main),
            "Surveys" to "${t.surveys}",
            "Legs" to "${t.legs}",
        )
        if (loading) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Field.accent, strokeWidth = 2.dp)
                Spacer(Modifier.size(10.dp))
                Text("Reading surveys…", style = MaterialTheme.typography.bodyMedium, color = Field.muted)
            }
        }
        Section("Totals") {
            Fact("Surveyed length", StatsFormat.length(t.length, main) + " (${StatsFormat.length(t.length, other)})")
            Fact("Plan length", StatsFormat.length(t.planLength, main))
            Fact("Stations", "${t.stations}")
            Fact("Splays", "${t.splays}")
            t.longest?.let { Fact("Longest survey", "${it.name}, ${StatsFormat.length(it.length, it.unit)}") }
            t.deepest?.let { Fact("Deepest survey", "${it.name}, ${StatsFormat.length(it.verticalRange!!, it.unit)} range") }
            if (t.firstDate != null && t.lastDate != null) {
                Fact("Dates", if (t.firstDate == t.lastDate) statsDate.format(t.firstDate)
                    else "${statsDate.format(t.firstDate)} to ${statsDate.format(t.lastDate)}")
            }
        }
        if (all.isNotEmpty()) {
            Section("Surveys") {
                for (s in all) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(s.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Field.text,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(StatsFormat.length(s.length, s.unit), style = MaterialTheme.typography.bodyLarge,
                                color = Field.text, textAlign = TextAlign.End)
                        }
                        val bits = buildList {
                            add(statsDate.format(s.date))
                            add(plural(s.legs, "leg"))
                            s.verticalRange?.let { add("${StatsFormat.length(it, s.unit)} deep") }
                            if (s.positionsFrom == SurveyStats.Source.LINEPLOT) add("lineplot")
                        }
                        Text(bits.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Field.muted)
                    }
                }
            }
        }
        if (unreadable > 0) Note("${plural(unreadable, "survey")} could not be read and ${if (unreadable == 1) "is" else "are"} left out.")
        if (mixed) Note("Your surveys use both feet and metres. Totals convert them, so each survey's own figures stay in its own unit.")
        Note("Depth is each survey's own vertical range, from its highest to lowest station. Surveys aren't joined " +
            "to each other, so depths aren't added up. Each leg counts once; splays, duplicate and surface legs aren't counted.")
    }
}

@Composable
private fun StatsFrame(title: String, subtitle: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackButton(onBack)
            Spacer(Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = Field.text)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Field.muted, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        HorizontalDivider(color = Field.line)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Sideways on the tablet the figures stay in a readable column rather than stretching across.
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}

@Composable
private fun BigFigures(vararg figures: Pair<String, String>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((label, value) in figures) {
            Column(
                Modifier.weight(1f).background(Field.panel, RoundedCornerShape(Field.corner)).padding(horizontal = 10.dp, vertical = 10.dp),
            ) {
                Text(value, style = MaterialTheme.typography.titleLarge, color = Field.accent, maxLines = 1)
                Text(label, style = MaterialTheme.typography.bodySmall, color = Field.muted, maxLines = 2)
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Field.panel, RoundedCornerShape(Field.corner)).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelMedium, color = Field.muted)
        Spacer(Modifier.size(4.dp))
        content()
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.weight(0.42f), style = MaterialTheme.typography.bodyMedium, color = Field.muted)
        Text(value, Modifier.weight(0.58f), style = MaterialTheme.typography.bodyMedium, color = Field.text, textAlign = TextAlign.End)
    }
}

@Composable
private fun Note(text: String) {
    Text(text, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = Field.muted)
}
