package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import cavesurvey.core.Lengths
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyLibrary
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun PermissionScreen(onAsk: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Allow storage to keep your surveys safe", style = MaterialTheme.typography.titleLarge, color = Field.text)
        Spacer(Modifier.size(16.dp))
        Text(
            "Surveys are saved as plain files in Documents/CaveSurvey. Android keeps that folder " +
                "if the app is removed, and you can copy it to a computer.",
            style = MaterialTheme.typography.bodyLarge, color = Field.muted, modifier = Modifier.widthIn(max = 640.dp),
        )
        Spacer(Modifier.size(28.dp))
        BigButton("Allow storage", onAsk, primary = true)
    }
}

/** Shown after a crash or when a survey folder needed repair. Says what is intact first. */
@Composable
fun RecoveryScreen(report: RecoveryReport, model: AppModel, onAllowAccess: () -> Unit = {}) {
    var message by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp)) {
        val totalShots = report.checks.sumOf { it.shotsRead }
        Text(
            when {
                report.access != null && report.folderError == null && report.crash == null ->
                    "Open surveys from an earlier install?"
                report.folderError == null -> "Your surveys are safe"
                else -> "Some surveys need a look"
            },
            style = MaterialTheme.typography.titleLarge, color = Field.text,
        )
        Spacer(Modifier.size(8.dp))
        Text(
            "${plural(report.checks.size, "survey")} and ${plural(totalShots, "reading")} were read from ${report.root.path}.",
            style = MaterialTheme.typography.bodyLarge, color = Field.muted,
        )
        Spacer(Modifier.size(20.dp))
        if (report.crash != null) {
            Notice("The app closed unexpectedly last time. Every reading it had shown was already saved.")
        }
        report.folderError?.let { Notice(it) }
        report.access?.let { AccessPanel(it, report.root) }
        for (c in report.checks) {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 6.dp)
                    .background(Field.panel, RoundedCornerShape(Field.corner)).padding(18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(if (c.isClean) Field.good else Field.accent)
                    Spacer(Modifier.size(10.dp))
                    Text(c.folder.name, style = MaterialTheme.typography.titleMedium, color = Field.text)
                }
                Text("${plural(c.shotsRead, "reading")} intact", style = MaterialTheme.typography.bodyMedium, color = Field.muted)
                for (p in c.problems) {
                    Text("• $p", style = MaterialTheme.typography.bodyMedium, color = Field.warnText)
                }
            }
        }
        message?.let { Spacer(Modifier.size(12.dp)); Text(it, color = Field.good, style = MaterialTheme.typography.bodyMedium) }
        Spacer(Modifier.size(24.dp))
        val access = report.access
        if (access != null) {
            // Asked once: Not now starts fresh and leaves the old folders as they are.
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                BigButton("Allow in settings", onAllowAccess, primary = true)
                BigButton("Not now", { model.declineAccess(access.folders) })
            }
            Spacer(Modifier.size(12.dp))
            Text("Not now starts with an empty list. The old folders stay where they are, unchanged, " +
                "and the survey list keeps a button to allow access later.",
                style = MaterialTheme.typography.bodySmall, color = Field.muted)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                BigButton("Continue", { model.leaveRecovery() }, primary = true)
                BigButton("Make backup zips", { model.backupAll { message = it } })
            }
        }
    }
}

@Composable
private fun AccessPanel(offer: AccessOffer, root: java.io.File) {
    val names = offer.folders.take(5).joinToString(", ") + if (offer.folders.size > 5) " and ${offer.folders.size - 5} more" else ""
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).background(Field.panel, RoundedCornerShape(Field.corner)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("${plural(offer.folders.size, "folder")} from an earlier install: $names",
            style = MaterialTheme.typography.titleMedium, color = Field.text)
        Text("These were made before Cave Survey was removed and installed again. Android only lets this copy " +
            "open them if you turn on All files access for Cave Survey in Android settings.",
            style = MaterialTheme.typography.bodyMedium, color = Field.muted)
        Text("All files access lets the app read and change any file in the phone's shared storage, not just " +
            "its own. Cave Survey only uses ${root.path}. You can turn it off again in Android settings.",
            style = MaterialTheme.typography.bodyMedium, color = Field.muted)
    }
}

@Composable
fun Notice(text: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).background(Field.warnBg, RoundedCornerShape(Field.corner)).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Dot(Field.accent)
        Spacer(Modifier.size(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Field.warnText)
    }
}

@Composable
fun Dot(color: androidx.compose.ui.graphics.Color) {
    Spacer(Modifier.size(9.dp).background(color, CircleShape))
}

private val listDate = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm").withZone(ZoneId.systemDefault())

@Composable
fun SurveyListScreen(
    model: AppModel, onAllowAccess: () -> Unit = {},
    sideways: Boolean = false, onSideways: (Boolean) -> Unit = {},
    onPickCard: () -> Unit = {},
    startShowArchived: Boolean = false,
) {
    var creating by remember { mutableStateOf(false) }
    var showArchived by remember { mutableStateOf(startShowArchived) }
    var asking by remember { mutableStateOf<Pair<SurveyLibrary.Entry, SurveyAsk>?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    // Survex and Compass files have no proper file type on Android, so the picker shows every file.
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.readImport { readPickedFile(context, uri) }
    }
    val importButton: @Composable () -> Unit = {
        BigButton(if (model.importBusy && model.importing == null) "Reading…" else "Import",
            { pick.launch(arrayOf("*/*")) }, enabled = !model.importBusy)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
        androidx.compose.foundation.layout.BoxWithConstraints {
            val narrow = maxWidth < 600.dp
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Surveys", style = MaterialTheme.typography.titleLarge, color = Field.text, modifier = Modifier.weight(1f))
                    ToolButton("Stats", { model.openAllStats() })
                    Spacer(Modifier.size(8.dp))
                    // The screen stays upright unless this is on; it shows an amber edge when on.
                    ToolButton("Allow sideways", { onSideways(!sideways) }, on = sideways, solid = false)
                    Spacer(Modifier.size(8.dp))
                    if (!narrow) { importButton(); Spacer(Modifier.size(8.dp)) }
                    BigButton("New survey", { creating = true }, primary = true)
                }
                // On a phone there is no room for another button beside the title.
                if (narrow) Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) { importButton() }
            }
        }
        cavesurvey.app.backup.CardBackupRow(model, onPickCard)
        if (model.lowStorage) Notice("Storage is nearly full. Free some space before a long trip.")
        model.notice?.let { Notice(it) }
        if (model.closedFolders.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp).background(Field.panel, RoundedCornerShape(Field.corner))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${plural(model.closedFolders.size, "folder")} from an earlier install can't be opened yet.",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Field.muted)
                Spacer(Modifier.size(12.dp))
                BigButton("Allow access", onAllowAccess)
            }
        }
        Spacer(Modifier.size(12.dp))
        val active = model.surveys.filter { !it.archived }
        val archived = model.surveys.filter { it.archived }
        if (active.isEmpty()) {
            Text(if (archived.isEmpty()) "No surveys yet." else "No surveys in the list.",
                style = MaterialTheme.typography.bodyLarge, color = Field.muted)
        }
        SurveyList(active, archived, showArchived, { showArchived = it },
            onOpen = { model.openSurvey(it) },
            onLongPress = { e -> asking = e to if (e.archived) SurveyAsk.ARCHIVED else SurveyAsk.ARCHIVE })
    }
    asking?.let { (e, ask) ->
        SurveyAskDialog(e, ask, cardOn = model.card.status.state != cavesurvey.app.backup.CardBackupController.State.OFF,
            onDismiss = { asking = null },
            onArchive = { asking = null; model.archiveSurvey(e) },
            onUnarchive = { asking = null; model.unarchiveSurvey(e) },
            onAskDelete = { asking = e to SurveyAsk.DELETE },
            onDelete = { asking = null; model.deleteSurvey(e) })
    }
    if (creating) NewSurveyDialog(onDismiss = { creating = false }) { info ->
        creating = false
        model.createSurvey(info)
    }
    model.importing?.let { r ->
        ImportDialog(r, model.surveys.filter { !it.archived }.map { it.name }.toSet(), model.importBusy,
            archived = model.surveys.filter { it.archived }.map { it.name }.toSet(),
            onDismiss = { model.cancelImport() }, onImport = { model.importSurveys() })
    }
}

/**
 * The surveys, newest first. A long press asks to archive one. Archived surveys sit behind one
 * quiet line at the bottom; opened, they show dimmed, and a long press there brings one back.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SurveyList(
    active: List<SurveyLibrary.Entry>,
    archived: List<SurveyLibrary.Entry>,
    showArchived: Boolean,
    onShowArchived: (Boolean) -> Unit,
    onOpen: (SurveyLibrary.Entry) -> Unit,
    onLongPress: (SurveyLibrary.Entry) -> Unit,
) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    @Composable
    fun row(e: SurveyLibrary.Entry) {
        val dim = e.archived
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 3.dp)
                .background(if (dim) Field.panel else Field.surface, RoundedCornerShape(Field.corner))
                .combinedClickable(
                    onLongClickLabel = if (dim) "Unarchive or delete" else "Archive",
                    onLongClick = {
                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        onLongPress(e)
                    },
                ) { onOpen(e) }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(e.name, style = MaterialTheme.typography.titleMedium, color = if (dim) Field.muted else Field.text)
                // The folder name only helps when it differs from the survey's name.
                val folderNote = if (e.folder.name == SurveyLibrary.folderName(e.name)) "" else " · ${e.folder.name}"
                Text("Changed ${listDate.format(e.modified)}$folderNote",
                    style = MaterialTheme.typography.bodySmall, color = Field.muted)
                e.problem?.let { Text("Can't open: $it", style = MaterialTheme.typography.bodySmall, color = Field.warnText) }
            }
            Text(if (dim) "Archived" else "Open", Modifier.padding(start = 16.dp), style = MaterialTheme.typography.labelLarge,
                color = if (dim) Field.muted else Field.accent, maxLines = 1)
        }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(active, key = { it.folder.path }) { row(it) }
        if (archived.isNotEmpty()) {
            item(key = "archived-line") {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Field.touch).clickable { onShowArchived(!showArchived) }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Archived (${archived.size})", Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge, color = Field.muted)
                    Text(if (showArchived) "Hide" else "Show", style = MaterialTheme.typography.labelLarge, color = Field.accent)
                }
            }
            if (showArchived) {
                item(key = "archived-hint") {
                    Text("Press and hold one to bring it back.", Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.bodySmall, color = Field.muted)
                }
                items(archived, key = { it.folder.path }) { row(it) }
            }
        }
    }
}

@Composable
fun NewSurveyDialog(onDismiss: () -> Unit, onCreate: (SurveyInfo) -> Unit) {
    var name by remember { mutableStateOf("") }
    var cave by remember { mutableStateOf("") }
    var team by remember { mutableStateOf("") }
    var sketcher by remember { mutableStateOf("") }
    var declination by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf(Lengths.NEW_SURVEY_UNIT) }
    val decl = declination.replace(',', '.').toDoubleOrNull()
    val ok = name.isNotBlank() && (declination.isBlank() || (decl != null && decl in -90.0..90.0))
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.widthIn(min = 420.dp, max = 640.dp).background(Field.surface, RoundedCornerShape(20.dp))
                .verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("New survey", style = MaterialTheme.typography.titleLarge, color = Field.text)
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(cave, { cave = it }, label = { Text("Cave") }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(team, { team = it }, label = { Text("Team, separated by commas") }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(sketcher, { sketcher = it }, label = { Text("Sketcher") }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(declination, { declination = it }, label = { Text("Declination in degrees (optional)") },
                singleLine = true, textStyle = MaterialTheme.typography.bodyLarge,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text), modifier = Modifier.fillMaxWidth())
            // Shots are typed and saved in this unit, and survey.svx tells Survex the same.
            Text("Tape readings in", style = MaterialTheme.typography.labelLarge, color = Field.muted)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for ((choice, label) in listOf(Lengths.FEET to "Feet", Lengths.METRES to "Metres")) {
                    Row(
                        Modifier.heightIn(min = Field.touch).clickable { unit = choice }.padding(end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(unit == choice, { unit = choice },
                            colors = RadioButtonDefaults.colors(selectedColor = Field.accent))
                        Text(label, style = MaterialTheme.typography.bodyLarge, color = Field.text)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BigButton("Cancel", onDismiss)
                BigButton("Create", {
                    onCreate(SurveyInfo(name = name.trim(), team = team.trim(), declination = decl, lengthUnit = unit,
                        cave = cave.trim(), sketcher = sketcher.trim()))
                }, primary = true, enabled = ok)
            }
        }
    }
}
