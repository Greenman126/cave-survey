package cavesurvey.app.instrument

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cavesurvey.app.BigButton
import cavesurvey.app.Dot
import cavesurvey.app.Field
import cavesurvey.core.instrument.Capability
import cavesurvey.core.instrument.Command
import cavesurvey.core.instrument.LinkState

/**
 * The instrument box on the shot list: the link's state, connecting, and the Shot and Scan
 * buttons. Sideways it is a column of full-width buttons; upright ([compact]) the buttons sit
 * in rows.
 */
@Composable
fun InstrumentPanel(c: InstrumentController, compact: Boolean) {
    val state = c.state
    val connected = state is LinkState.Connected
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StatusLine(state, c)
        c.problem?.let { p ->
            Column(Modifier.fillMaxWidth().background(Field.warnBg, RoundedCornerShape(Field.corner)).padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(p, style = MaterialTheme.typography.bodySmall, color = Field.warnText)
            }
            if (c.locationOff) BigButton("Location settings", { c.openLocationSettings() }, Modifier.fillMaxWidth())
        }
        when {
            c.searching || (state == LinkState.Off && c.found.isNotEmpty()) -> FoundList(c)
            state == LinkState.Off || state is LinkState.Failed -> ConnectButtons(c, compact)
            else -> Unit
        }
        val caps = c.driver?.capabilities.orEmpty()
        val shoot: @Composable (Modifier) -> Unit = { m ->
            BigButton("Shot", { c.send(Command.SHOT) }, m, primary = connected, enabled = connected && Capability.SHOT in caps)
            BigButton("Scan", { c.send(Command.SCAN) }, m, enabled = connected && Capability.SCAN in caps)
        }
        if (compact) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { shoot(Modifier.weight(1f)) }
        else shoot(Modifier.fillMaxWidth())
        if (connected || state is LinkState.Connecting || state is LinkState.Reconnecting) {
            val more: @Composable (Modifier) -> Unit = { m ->
                if (connected && Capability.LASER in caps) BigButton("Laser", { c.send(Command.LASER) }, m)
                if (connected && Capability.MEMORY in caps) BigButton("Get missed", { c.fetchMissed() }, m)
                BigButton("Disconnect", { c.disconnect() }, m)
            }
            if (compact) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { more(Modifier.weight(1f)) }
            else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { more(Modifier.fillMaxWidth()) }
        }
    }
}

@Composable
private fun StatusLine(state: LinkState, c: InstrumentController) {
    val (color, text) = when (state) {
        LinkState.Off -> Field.muted to if (c.searching) "Looking for instruments…" else "No instrument connected"
        is LinkState.Connecting -> Field.accent to "Connecting to ${state.device}…"
        is LinkState.Connected -> Field.good to "${state.device} connected"
        is LinkState.Reconnecting -> Field.accent to "${state.device}: ${state.reason}. Trying again…"
        is LinkState.Failed -> Field.danger to state.reason
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Dot(color)
        Spacer(Modifier.size(8.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = Field.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ConnectButtons(c: InstrumentController, compact: Boolean) {
    val last = c.remembered
    val buttons: @Composable (Modifier) -> Unit = { m ->
        if (last != null) BigButton("Connect ${if (last.simulated) "practice" else last.name}", { c.connectRemembered() }, m, primary = true)
        BigButton(if (last == null) "Find BRIC4" else "Find others", { c.search() }, m, primary = last == null)
    }
    if (compact) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { buttons(Modifier.weight(1f)) }
    else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { buttons(Modifier.fillMaxWidth()) }
}

@Composable
private fun FoundList(c: InstrumentController) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (c.found.isEmpty()) {
            Text("Switch the BRIC4 on. It shows up here when found.", style = MaterialTheme.typography.bodySmall, color = Field.muted)
        }
        for (f in c.found) BigButton(f.label, { c.connect(f) }, Modifier.fillMaxWidth(), primary = !f.simulated)
        BigButton(if (c.searching) "Stop looking" else "Close list", { c.stopSearching(); c.clearFound() }, Modifier.fillMaxWidth())
    }
}
