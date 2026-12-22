package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import cavesurvey.core.store.SurveyLibrary

/** What a long press on a survey asks: archive it, or for an archived one, bring it back or delete it. */
enum class SurveyAsk { ARCHIVE, ARCHIVED, DELETE }

/**
 * The dialog a long press on a survey opens. [cardOn] says whether the SD card backup is on,
 * which changes what deleting leaves behind.
 */
@Composable
fun SurveyAskDialog(
    entry: SurveyLibrary.Entry,
    ask: SurveyAsk,
    cardOn: Boolean,
    onDismiss: () -> Unit,
    onArchive: () -> Unit,
    onUnarchive: () -> Unit,
    onAskDelete: () -> Unit,
    onDelete: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        SurveyAskForm(entry, ask, cardOn, onDismiss, onArchive, onUnarchive, onAskDelete, onDelete)
    }
}

/** The dialog's content. Its own function so the picture tests can draw it. */
@Composable
fun SurveyAskForm(
    entry: SurveyLibrary.Entry,
    ask: SurveyAsk,
    cardOn: Boolean,
    onDismiss: () -> Unit = {},
    onArchive: () -> Unit = {},
    onUnarchive: () -> Unit = {},
    onAskDelete: () -> Unit = {},
    onDelete: () -> Unit = {},
) {
    Column(
        Modifier.widthIn(min = 300.dp, max = 560.dp).background(Field.surface, RoundedCornerShape(20.dp)).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val (title, body) = when (ask) {
            SurveyAsk.ARCHIVE -> "Archive ${entry.name}?" to
                "It's hidden from the survey list and left out of the stats. Its shots and sketches stay on the " +
                "tablet${if (cardOn) " and on the SD card" else ""}. You can bring it back from Archived at the " +
                "bottom of the list."
            SurveyAsk.ARCHIVED -> entry.name to
                "Archived. It's hidden from the survey list, and its shots and sketches are kept."
            SurveyAsk.DELETE -> "Delete ${entry.name} for good?" to
                "Its shots, sketches and backup zips are removed from this tablet. This can't be undone." +
                if (cardOn) " The copy on the SD card stays, and SD card › Restore can bring it back." else ""
        }
        Text(title, style = MaterialTheme.typography.titleLarge, color = Field.text)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Field.muted)
        Spacer(Modifier.padding(top = 2.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            when (ask) {
                SurveyAsk.ARCHIVE -> {
                    BigButton("Cancel", onDismiss)
                    Spacer(Modifier.weight(1f))
                    BigButton("Archive", onArchive, primary = true)
                }
                SurveyAsk.ARCHIVED -> {
                    BigButton("Delete…", onAskDelete, danger = true)
                    Spacer(Modifier.weight(1f))
                    BigButton("Cancel", onDismiss)
                    BigButton("Unarchive", onUnarchive, primary = true)
                }
                SurveyAsk.DELETE -> {
                    BigButton("Cancel", onDismiss)
                    Spacer(Modifier.weight(1f))
                    BigButton("Delete", onDelete, danger = true)
                }
            }
        }
    }
}
