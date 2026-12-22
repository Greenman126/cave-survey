package cavesurvey.app.instrument

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cavesurvey.app.BigButton
import cavesurvey.app.Dot
import cavesurvey.app.Field
import cavesurvey.core.instrument.Capability
import cavesurvey.core.instrument.Command
import cavesurvey.core.instrument.LinkState

/** Green while the instrument is connected; red otherwise, including while it connects. */
fun linkColor(state: LinkState): Color = if (state is LinkState.Connected) Field.good else Field.danger

/**
 * The instrument button at the top of the shot list: a small handheld drawn on a toolbar
 * button, with a green dot when the BRIC4 is connected and a red one when it isn't. Its tap
 * area is the full 48 dp, for gloves. Tapping it opens [InstrumentSheet]; when no instrument
 * has been used before, it starts looking straight away, as the old Find BRIC4 button did.
 * A long press opens the same sheet with the remote buttons (Shot, Scan, Laser, Get missed),
 * which most surveyors never use, since the BRIC4's own button takes the shot.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun InstrumentButton(c: InstrumentController) {
    var open by remember { mutableStateOf(false) }
    var remote by remember { mutableStateOf(false) }
    val state = c.state
    val said = when (state) {
        is LinkState.Connected -> "${state.device} connected. Tap for instrument options."
        else -> "No instrument connected. Tap to connect."
    }
    Box(
        Modifier.size(Field.touch)
            .combinedClickable(
                role = Role.Button,
                onLongClickLabel = "Show the remote buttons",
                onLongClick = { remote = true; open = true },
            ) {
                remote = false
                open = true
                if (state == LinkState.Off && c.remembered == null && !c.searching && c.found.none { !it.simulated }) c.search()
            }
            .semantics { contentDescription = said },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(Field.button).background(Field.raised, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(26.dp)) { drawHandheld(Field.text) }
        }
        // The dot sits on the button's top right corner, ringed in the page colour so it
        // stands clear of the button in the dark.
        Box(
            Modifier.align(Alignment.TopEnd).size(16.dp)
                .background(linkColor(state), CircleShape)
                .border(2.5.dp, Field.background, CircleShape),
        )
    }
    if (open) InstrumentDialog(c, remote, onDismiss = { open = false })
}

/** A handheld instrument seen from the front: body, display, button, and a laser beam out of the top. */
private fun DrawScope.drawHandheld(ink: Color) {
    val u = size.minDimension / 26f
    val w = 2f * u
    // Body.
    val bodyLeft = 7.5f * u
    val bodyTop = 7f * u
    val bodyW = 11f * u
    val bodyH = 18f * u
    drawRoundRect(ink, Offset(bodyLeft, bodyTop), Size(bodyW, bodyH), CornerRadius(2.5f * u), style = Stroke(w))
    // Display.
    drawRoundRect(ink, Offset(bodyLeft + 2.5f * u, bodyTop + 2.5f * u), Size(bodyW - 5f * u, 5f * u), CornerRadius(0.8f * u))
    // Button.
    drawCircle(ink, 1.7f * u, Offset(bodyLeft + bodyW / 2, bodyTop + 12.5f * u))
    // Laser.
    drawLine(ink, Offset(13f * u, 0.5f * u), Offset(13f * u, 5f * u), strokeWidth = w, cap = StrokeCap.Round,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.6f * u, 1.6f * u)))
}

@Composable
private fun InstrumentDialog(c: InstrumentController, remote: Boolean, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        InstrumentSheet(c, onDismiss, remote)
    }
}

/**
 * What the instrument button opens: the link's state in words, finding and connecting, and
 * Disconnect. With [remote] (a long press) it also has the remote buttons, and stays open so
 * Shot can be pressed again and again. Otherwise it closes itself once a connection it
 * started is made.
 */
@Composable
fun InstrumentSheet(c: InstrumentController, onDismiss: () -> Unit, remote: Boolean = false) {
    val state = c.state
    val connectedAtOpen = remember { state is LinkState.Connected }
    LaunchedEffect(state) { if (!remote && state is LinkState.Connected && !connectedAtOpen) onDismiss() }
    Column(
        Modifier.padding(12.dp).widthIn(max = 480.dp).fillMaxWidth()
            .background(Field.surface, RoundedCornerShape(Field.corner))
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Instrument", style = MaterialTheme.typography.titleLarge, color = Field.text)
        StatusLine(state, c)
        c.problem?.let { p ->
            Column(Modifier.fillMaxWidth().background(Field.warnBg, RoundedCornerShape(Field.corner)).padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(p, style = MaterialTheme.typography.bodySmall, color = Field.warnText)
            }
            if (c.locationOff) BigButton("Location settings", { c.openLocationSettings() }, Modifier.fillMaxWidth())
        }
        when {
            c.searching || (state == LinkState.Off && c.found.isNotEmpty()) -> FoundList(c)
            state == LinkState.Off || state is LinkState.Failed -> ConnectButtons(c)
            // Connecting, connected, or waiting to reconnect: Disconnect also ends the wait.
            else -> BigButton("Disconnect", { c.disconnect() }, Modifier.fillMaxWidth())
        }
        if (remote) RemoteButtons(c)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Spacer(Modifier.weight(1f))
            BigButton("Close", onDismiss)
        }
    }
}

/** Shot, Scan, Laser and Get missed: the BRIC4 worked from the screen. */
@Composable
private fun RemoteButtons(c: InstrumentController) {
    val connected = c.state is LinkState.Connected
    val caps = c.driver?.capabilities.orEmpty()
    Text("Remote buttons", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge, color = Field.muted)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BigButton("Shot", { c.send(Command.SHOT) }, Modifier.weight(1f), primary = connected, enabled = connected && Capability.SHOT in caps)
        BigButton("Scan", { c.send(Command.SCAN) }, Modifier.weight(1f), enabled = connected && Capability.SCAN in caps)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BigButton("Laser", { c.send(Command.LASER) }, Modifier.weight(1f), enabled = connected && Capability.LASER in caps)
        BigButton("Get missed", { c.fetchMissed() }, Modifier.weight(1f), enabled = connected && Capability.MEMORY in caps)
    }
}

@Composable
private fun StatusLine(state: LinkState, c: InstrumentController) {
    val text = when (state) {
        LinkState.Off -> if (c.searching) "Looking for instruments…" else "No instrument connected"
        is LinkState.Connecting -> "Connecting to ${state.device}…"
        is LinkState.Connected -> "${state.device} connected"
        is LinkState.Reconnecting -> "${state.device}: ${state.reason}. Trying again…"
        is LinkState.Failed -> state.reason
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Dot(linkColor(state))
        Spacer(Modifier.size(8.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = Field.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ConnectButtons(c: InstrumentController) {
    val last = c.remembered
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (last != null) BigButton("Connect ${if (last.simulated) "practice" else last.name}", { c.connectRemembered() },
            Modifier.fillMaxWidth(), primary = true)
        BigButton(if (last == null) "Find BRIC4" else "Find others", { c.search() }, Modifier.fillMaxWidth(), primary = last == null)
    }
}

@Composable
private fun FoundList(c: InstrumentController) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (c.found.none { !it.simulated }) {
            Text(
                if (c.searching) "Switch the BRIC4 on. It shows up here when found." else "No BRIC4 found. Check it is on, then look again.",
                style = MaterialTheme.typography.bodySmall, color = Field.muted,
            )
        }
        for (f in c.found) BigButton(f.label, { c.connect(f) }, Modifier.fillMaxWidth(), primary = !f.simulated)
        if (c.searching) BigButton("Stop looking", { c.stopSearching() }, Modifier.fillMaxWidth())
        else BigButton("Look again", { c.search() }, Modifier.fillMaxWidth())
    }
}
