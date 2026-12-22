package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import cavesurvey.core.ShotRow

/**
 * Renames a leg taken as several shots: the new stations go on every shot of the leg, so the
 * shots stay one row. Each shot gets its own edit line in shots.log; the readings don't change.
 */
@Composable
fun LegRenameDialog(leg: ShotRow.Leg, onDismiss: () -> Unit, onSave: (from: String, to: String) -> Unit) {
    Dialog(onDismissRequest = onDismiss) { LegRenameForm(leg, onDismiss, onSave) }
}

@Composable
fun LegRenameForm(leg: ShotRow.Leg, onDismiss: () -> Unit, onSave: (from: String, to: String) -> Unit) {
    var from by remember { mutableStateOf(leg.from) }
    var to by remember { mutableStateOf(leg.to) }
    val problem = when {
        from.isBlank() || to.isBlank() -> "Both stations are needed"
        from.trim() == to.trim() -> "From and to must be different stations"
        else -> null
    }
    Column(
        Modifier.widthIn(max = 520.dp).background(Field.surface, RoundedCornerShape(20.dp)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Rename leg ${leg.from} → ${leg.to}", style = MaterialTheme.typography.titleMedium, color = Field.text)
        Text("The new stations go on all ${leg.shots.size} shots of this leg.",
            style = MaterialTheme.typography.bodySmall, color = Field.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("From" to from, "To" to to).forEach { (label, value) ->
                OutlinedTextField(value, { if (label == "From") from = it else to = it },
                    Modifier.weight(1f).heightIn(min = Field.touch), label = { Text(label, maxLines = 1) },
                    singleLine = true, textStyle = MaterialTheme.typography.bodyLarge)
            }
        }
        problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Field.danger) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BigButton("Cancel", onDismiss, Modifier.weight(1f))
            BigButton("Save", { onSave(from.trim(), to.trim()) }, Modifier.weight(1f), primary = true,
                enabled = problem == null && (from.trim() != leg.from || to.trim() != leg.to))
        }
    }
}
