package cavesurvey.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cavesurvey.core.Lengths
import cavesurvey.core.importer.ImportException
import cavesurvey.core.importer.ImportResult
import cavesurvey.core.importer.SurveyImport
import java.io.ByteArrayOutputStream

/**
 * Reads a file the person picked with Android's file picker. Runs off the main thread.
 * Returns the file's name as the picker shows it, and its bytes.
 */
fun readPickedFile(context: Context, uri: Uri): Pair<String, ByteArray> {
    val resolver = context.contentResolver
    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "survey file"
    val bytes = resolver.openInputStream(uri)?.use { input ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > SurveyImport.LARGEST_FILE) throw ImportException("$name is too big to be a survey file (over 50 MB).")
        }
        out.toByteArray()
    } ?: throw ImportException("Android couldn't open $name.")
    return name to bytes
}

@Composable
fun ImportDialog(result: ImportResult, existing: Set<String>, busy: Boolean, onDismiss: () -> Unit, onImport: () -> Unit,
                 archived: Set<String> = emptySet()) {
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ImportForm(result, existing, busy, onDismiss, onImport, archived)
    }
}

/** What the file holds, before anything is saved. Its own function so the picture tests can draw it. */
@Composable
fun ImportForm(result: ImportResult, existing: Set<String>, busy: Boolean, onDismiss: () -> Unit, onImport: () -> Unit,
               archived: Set<String> = emptySet()) {
    val n = result.surveys.size
    Column(
        Modifier.padding(12.dp).widthIn(max = 600.dp).fillMaxWidth()
            .background(Field.surface, RoundedCornerShape(Field.corner))
            .verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Import ${result.fileName}", style = MaterialTheme.typography.titleLarge, color = Field.text)
        Text("${result.format.label} file with ${plural(n, "survey")}. " +
            (if (n == 1) "It becomes a new survey." else "Each becomes a new survey.") +
            " Surveys already here are not changed.",
            style = MaterialTheme.typography.bodyMedium, color = Field.muted)
        for (s in result.surveys) {
            Column(
                Modifier.fillMaxWidth().background(Field.raised, RoundedCornerShape(Field.corner)).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val i = s.info
                Text(i.name, style = MaterialTheme.typography.titleMedium, color = Field.text)
                val facts = listOfNotNull(
                    i.date.toString(),
                    i.cave.takeIf { it.isNotBlank() },
                    "${plural(s.legCount, "leg")}, ${plural(s.splayCount, "splay")}",
                    if (Lengths.isFeet(i.lengthUnit)) "feet" else "metres",
                    i.declination?.let { "declination ${"%.2f".format(it)}°" },
                )
                Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Field.muted)
                if (i.team.isNotBlank()) Text("Team: ${i.team}", style = MaterialTheme.typography.bodySmall, color = Field.muted)
                if (i.name in existing || i.name in archived) {
                    Text(if (i.name in existing) "A survey with this name is already here. This comes in beside it as a new survey."
                    else "An archived survey has this name. This comes in as a new survey beside it.",
                        style = MaterialTheme.typography.bodySmall, color = Field.warnText)
                }
                for (note in s.notes.take(6)) Text(note, style = MaterialTheme.typography.bodySmall, color = Field.muted)
                if (s.notes.size > 6) Text("and ${plural(s.notes.size - 6, "more note")}", style = MaterialTheme.typography.bodySmall, color = Field.muted)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton("Cancel", onDismiss, enabled = !busy)
            Spacer(Modifier.weight(1f))
            BigButton(if (busy) "Importing…" else if (n == 1) "Import" else "Import $n", onImport, primary = true, enabled = !busy)
        }
    }
}
