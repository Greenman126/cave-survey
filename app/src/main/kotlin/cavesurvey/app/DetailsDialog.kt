package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.window.DialogProperties
import cavesurvey.core.SurveyInfo

/**
 * The survey's name, cave, team, sketcher and comment, which go on the printed survey sheet
 * and into the exports. Surveys made before the app asked for them can be filled in here.
 */
@Composable
fun DetailsDialog(info: SurveyInfo, onDismiss: () -> Unit, onSave: (SurveyInfo) -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        DetailsForm(info, onDismiss, onSave)
    }
}

/** The dialog's content, on its own so the screen picture tests can draw it. */
@Composable
fun DetailsForm(info: SurveyInfo, onDismiss: () -> Unit, onSave: (SurveyInfo) -> Unit) {
    var name by remember { mutableStateOf(info.name) }
    var cave by remember { mutableStateOf(info.cave) }
    var team by remember { mutableStateOf(info.team) }
    var sketcher by remember { mutableStateOf(info.sketcher) }
    var comment by remember { mutableStateOf(info.comment) }
    Column(
        Modifier.padding(12.dp).widthIn(max = 560.dp).fillMaxWidth()
            .background(Field.surface, RoundedCornerShape(Field.corner))
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Survey details", style = MaterialTheme.typography.titleLarge, color = Field.text)
        OutlinedTextField(name, { name = it }, label = { Text("Survey name") }, singleLine = true,
            isError = name.isBlank(), textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(cave, { cave = it }, label = { Text("Cave") }, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(team, { team = it }, label = { Text("Team, separated by commas") }, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(sketcher, { sketcher = it }, label = { Text("Sketcher") }, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
        // Notes about the whole survey; Enter starts a new line.
        OutlinedTextField(comment, { comment = it }, label = { Text("Survey comment") }, minLines = 3, maxLines = 8,
            textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
        Text("These go on the survey sheet and into the export files.",
            style = MaterialTheme.typography.bodySmall, color = Field.muted)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton("Cancel", onDismiss)
            Spacer(Modifier.weight(1f))
            BigButton("Save", {
                onSave(info.copy(name = name.trim(), cave = cave.trim(), team = team.trim(), sketcher = sketcher.trim(),
                    comment = comment.trim()))
            }, primary = true, enabled = name.isNotBlank())
        }
    }
}
