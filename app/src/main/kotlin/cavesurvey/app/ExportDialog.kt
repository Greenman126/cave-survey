package cavesurvey.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.export.ExportFormat
import cavesurvey.core.export.SketchDrawing
import cavesurvey.core.export.SurveyExport
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.survex.SurvexResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Export: pick formats, and the files are written to the survey's own `export` folder
 * (Documents/CaveSurvey/<survey>/export), then offered to Android's share sheet for email,
 * Drive, a printer and so on. Everything is made from the shots as they stand now; the
 * sketches are placed on [survex]'s station positions, as the sketch screen places them.
 */
@Composable
fun ExportDialog(survey: SurveyFolder, survex: SurvexResult?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun run(share: Boolean, formats: Set<ExportFormat>) {
        busy = true
        status = null
        scope.launch {
            val notes = ArrayList<String>()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val shots = survey.shots
                    val sketches = if (formats.none { it.sketch }) emptyList() else SketchView.entries.mapNotNull {
                        SketchDrawing.load(survey.folder, it, survey.info, shots, survex)
                    }
                    if (formats.any { it.sketch }) {
                        if (sketches.isEmpty()) notes += "Nothing is drawn in the plan or either profile yet, so there are no sketch files."
                        sketches.mapNotNullTo(notes) { it.note }
                    }
                    SurveyExport.writeAll(survey.folder, ExportFormat.entries.filter { it in formats },
                        survey.info, shots, BuildConfig.VERSION_NAME, sketches, survey.typedLruds)
                }
            }
            busy = false
            result.onSuccess { files ->
                val saved = if (files.isEmpty()) "No files were made." else
                    "Saved ${plural(files.size, "file")} in Documents/CaveSurvey/${survey.folder.name}/${SurveyExport.FOLDER}."
                status = (listOf(saved) + notes).joinToString(" ")
                if (share && files.isNotEmpty()) status = shareFiles(context, files) ?: status
            }.onFailure { e ->
                status = "Could not save the export files: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ExportForm(survey.info.name, busy, status, onDismiss,
            onSave = { run(share = false, formats = it) }, onShare = { run(share = true, formats = it) })
    }
}

/** The dialog's content, on its own so the screen picture tests can draw it. */
@Composable
fun ExportForm(
    surveyName: String,
    busy: Boolean,
    status: String?,
    onDismiss: () -> Unit,
    onSave: (Set<ExportFormat>) -> Unit,
    onShare: (Set<ExportFormat>) -> Unit,
) {
    var chosen by remember { mutableStateOf(ExportFormat.entries.toSet()) }
    Column(
        Modifier.padding(12.dp).widthIn(max = 560.dp).fillMaxWidth()
            .background(Field.surface, RoundedCornerShape(Field.corner))
            .verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Export $surveyName", style = MaterialTheme.typography.titleLarge, color = Field.text)
        for (f in ExportFormat.entries) {
            val on = f in chosen
            Row(
                Modifier.fillMaxWidth().heightIn(min = Field.touch)
                    .clickable { chosen = if (on) chosen - f else chosen + f },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(on, onCheckedChange = { chosen = if (it) chosen + f else chosen - f },
                    colors = CheckboxDefaults.colors(checkedColor = Field.accent, checkmarkColor = Field.onAccent,
                        uncheckedColor = Field.muted))
                Column(Modifier.weight(1f)) {
                    Text("${f.label}  .${f.extension}", style = MaterialTheme.typography.bodyLarge, color = Field.text)
                    Text(f.note, style = MaterialTheme.typography.bodySmall, color = Field.muted)
                }
            }
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Field.warnText, modifier = Modifier.padding(top = 6.dp)) }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton("Close", onDismiss)
            Spacer(Modifier.weight(1f))
            BigButton(if (busy) "Saving…" else "Save", { onSave(chosen) }, enabled = !busy && chosen.isNotEmpty())
            BigButton("Share", { onShare(chosen) }, primary = true, enabled = !busy && chosen.isNotEmpty())
        }
    }
}

/**
 * Hands the files to Android's share sheet. The files are copied to the app's cache first, so
 * the app shares only those copies and nothing else in the survey folder. Returns a message if
 * there is nothing to share with.
 */
private fun shareFiles(context: Context, files: List<File>): String? {
    val dir = File(context.cacheDir, "share").apply { deleteRecursively(); mkdirs() }
    val uris = ArrayList<Uri>()
    for (f in files) {
        val copy = f.copyTo(File(dir, f.name), overwrite = true)
        uris += FileProvider.getUriForFile(context, context.packageName + ".files", copy)
    }
    val types = files.map { f -> ExportFormat.entries.first { it.extension == f.extension }.mimeType }.distinct()
    val type = types.singleOrNull() ?: when {
        types.all { it.startsWith("text/") } -> "text/*"
        types.all { it.startsWith("image/") } -> "image/*"
        else -> "*/*"
    }
    val send = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }
    send.type = type
    send.clipData = ClipData.newUri(context.contentResolver, files.first().name, uris[0]).also { clip ->
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
    }
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return try {
        context.startActivity(Intent.createChooser(send, "Share export").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        null
    } catch (e: ActivityNotFoundException) {
        "No app on this device can take the files. They are saved in the survey folder."
    }
}
