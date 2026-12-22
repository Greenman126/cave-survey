package cavesurvey.app.backup

import androidx.compose.foundation.background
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import cavesurvey.app.AppModel
import cavesurvey.app.BigButton
import cavesurvey.app.Dot
import cavesurvey.app.Field
import cavesurvey.app.Notice
import cavesurvey.app.plural
import cavesurvey.core.backup.CardBackup
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val clock = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
private val dayTime = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm").withZone(ZoneId.systemDefault())
private val day = DateTimeFormatter.ofPattern("d MMM yyyy")

/** One line on the Surveys screen saying whether the SD card backup is working, and a button for it. */
@Composable
fun CardBackupRow(model: AppModel, onPick: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val st = model.card.status
    val (dot, text) = when (st.state) {
        CardBackupController.State.OFF -> Field.muted to "SD card backup is off"
        CardBackupController.State.OK ->
            (if (st.onCard) Field.good else Field.accent) to
                ("Backing up to the SD card" + (st.lastCopy?.let { " · last copy ${clock.format(it)}" } ?: ""))
        CardBackupController.State.MISSING -> Field.accent to "SD card not found · backup paused"
        CardBackupController.State.FULL -> Field.accent to "SD card full · backup paused"
        CardBackupController.State.READ_ONLY -> Field.accent to "Can't write to the SD card · backup paused"
        CardBackupController.State.FAILED -> Field.accent to "SD card backup failed · trying again"
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).background(Field.panel, RoundedCornerShape(Field.corner))
            .padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Dot(dot)
        Spacer(Modifier.size(10.dp))
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            color = if (st.paused) Field.warnText else Field.muted)
        Spacer(Modifier.size(8.dp))
        BigButton("SD card", { open = true })
    }
    if (open) CardBackupDialog(model, onPick = { open = false; onPick() }, onDismiss = { open = false })
}

/** Set up, change or turn off the SD card backup, and restore surveys from the card. */
@Composable
fun CardBackupDialog(model: AppModel, onPick: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) { CardBackupPanel(model, onPick, onDismiss) }
}

/** What the SD card dialog shows. [startRestoring] opens it on the restore list (for the screen pictures). */
@Composable
fun CardBackupPanel(model: AppModel, onPick: () -> Unit, onDismiss: () -> Unit, startRestoring: Boolean = false) {
    val st = model.card.status
    var restoring by remember { mutableStateOf(startRestoring) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    run {
        Column(
            Modifier.widthIn(min = 320.dp, max = 640.dp).background(Field.surface, RoundedCornerShape(20.dp))
                .verticalScroll(rememberScrollState()).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(if (restoring) "Restore from the SD card" else "SD card backup",
                style = MaterialTheme.typography.titleLarge, color = Field.text)
            if (!restoring) {
                when (st.state) {
                    CardBackupController.State.OFF -> {
                        Body("Keeps a copy of every survey on the SD card, updated a few seconds after each shot " +
                            "or sketch change. If the tablet dies, put the card in another tablet (or a computer) " +
                            "and the trip is still there.")
                        Body("In the picker, choose the SD card (open the side menu if it isn't shown), " +
                            "then tap Select or Use this folder. The copies go in a CaveSurvey folder there.")
                    }
                    else -> {
                        st.where?.let { Label("Copies go to", it) }
                        Label("Now", when (st.state) {
                            CardBackupController.State.OK -> "Working" + (st.lastCopy?.let { ", last copy at ${clock.format(it)}" } ?: "")
                            CardBackupController.State.MISSING -> "Paused: the SD card can't be found. It carries on by itself when the card is back."
                            CardBackupController.State.FULL -> "Paused: the SD card is full. The last copy on the card is kept. Free some space on the card."
                            CardBackupController.State.READ_ONLY -> "Paused: Android won't let the app write there. Pick the card again."
                            else -> "Trying again shortly (${st.detail})"
                        })
                        if (!st.onCard) Notice("This folder is on the tablet's own storage, so it won't help if the tablet dies. Pick the SD card instead.")
                        Body("Surveys are always saved on the tablet first. The card only ever gets copies, " +
                            "and a copy of an older trip is never overwritten.")
                    }
                }
                message?.let { Text(it, color = Field.good, style = MaterialTheme.typography.bodyMedium) }
                if (st.state == CardBackupController.State.OFF) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BigButton("Pick the SD card", onPick, primary = true)
                        BigButton("Close", onDismiss)
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BigButton("Restore a survey", {
                            restoring = true
                            busy = true
                            message = null
                            model.card.loadCardSurveys { err -> busy = false; message = err }
                        })
                        BigButton("Change card", onPick)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BigButton("Turn off", { model.card.turnOff() }, danger = true)
                        BigButton("Close", onDismiss, primary = true)
                    }
                }
            } else {
                Body("A restored survey is copied into a new folder on this tablet. Nothing already on the tablet is replaced.")
                val list = model.card.cardSurveys
                when {
                    busy -> Body("Reading the SD card…")
                    list.isNullOrEmpty() && message == null -> Body("No surveys on the SD card yet.")
                }
                message?.let { Text(it, color = Field.warnText, style = MaterialTheme.typography.bodyMedium) }
                for (s in list.orEmpty()) CardSurveyRow(s, enabled = !busy) {
                    busy = true
                    message = null
                    model.restoreFromCard(s.dir) { m -> busy = false; message = m }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigButton("Back", { restoring = false; message = null })
                    BigButton("Close", onDismiss)
                }
            }
        }
    }
}

@Composable
private fun CardSurveyRow(s: CardBackup.CardSurvey, enabled: Boolean, onRestore: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).background(Field.panel, RoundedCornerShape(Field.corner))
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(s.name, style = MaterialTheme.typography.titleMedium, color = Field.text)
            val parts = listOfNotNull(s.date?.let { day.format(it) }, plural(s.readings, "reading"),
                s.copied?.let { "copied ${dayTime.format(it)}" })
            Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Field.muted)
            s.onTablet?.let { Text("Also on this tablet as ${it.name}", style = MaterialTheme.typography.bodySmall, color = Field.muted) }
        }
        Spacer(Modifier.size(8.dp))
        BigButton(if (s.onTablet != null) "Restore a copy" else "Restore", onRestore, enabled = enabled)
    }
}

@Composable
private fun Body(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = Field.muted)

@Composable
private fun Label(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Field.muted)
        Text(value, style = MaterialTheme.typography.bodyLarge, color = Field.text)
    }
}
