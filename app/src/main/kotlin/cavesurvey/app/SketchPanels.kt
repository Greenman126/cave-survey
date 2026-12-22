package cavesurvey.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cavesurvey.core.sketch.Ink
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.PointItem
import cavesurvey.core.sketch.SketchItem
import cavesurvey.core.sketch.SketchSymbol
import cavesurvey.core.sketch.Slot
import cavesurvey.core.sketch.SymbolLibrary
import cavesurvey.core.sketch.Toolbar
import java.io.File

/**
 * One panel for whatever item is chosen, so nothing hides behind a dialog: its symbol, weight, direction, size, turn and text, and Delete.
 */
@Composable
fun PropertiesPanel(session: SketchSession, ui: SketchUi, item: SketchItem) {
    val sym = session.library.get(item.kind, item.symbol)
    Text(sym?.label ?: item.symbol, style = MaterialTheme.typography.titleMedium, color = Field.text)
    Text(
        when (item) {
            is LineItem -> "Line · ${plural(item.nodes.size, "point")}"
            is PointItem -> "Point symbol"
            else -> "Area"
        } + if (sym == null) " · symbol not known to this app, kept as it is" else "",
        style = MaterialTheme.typography.bodySmall, color = Field.muted,
    )
    if (item.review) {
        Text("Its leg was deleted, so it was tied to the nearest leg. Check it sits right.",
            color = Field.warnText, style = MaterialTheme.typography.bodySmall)
        BigButton("Looks right", { session.replace(item.withReview(false)) }, Modifier.fillMaxWidth())
    }
    BigButton("Change symbol", { ui.picker = PickerFor.Restyle(item.id, item.kind) }, Modifier.fillMaxWidth())
    Text("Weight", color = Field.muted, style = MaterialTheme.typography.labelMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (w in ui.toolbar.weights) {
            val on = item.ink.weight == w.weight
            PanelChip(w.name, on, Modifier.weight(1f)) { session.replace(item.withInk(Ink(w.weight, w.opacity, w.color))) }
        }
    }
    when (item) {
        is LineItem -> {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BigButton("Reverse", { session.replace(item.copy(reversed = !item.reversed)) }, Modifier.weight(1f))
                BigButton(if (item.closed) "Open" else "Close", {
                    session.replace(item.copy(closed = !item.closed))
                }, Modifier.weight(1f), enabled = item.nodes.size >= 3)
            }
            val env = session.library.line(item.symbol)?.fan
            if (env != null) {
                val peak = env.clamp(item.peak)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    BigButton("Shorter", { session.replace(item.copy(peak = env.clamp(peak - 1))) }, Modifier.weight(1f))
                    Text("Middle ×${"%.0f".format(peak)}", color = Field.text, style = MaterialTheme.typography.bodyMedium)
                    BigButton("Longer", { session.replace(item.copy(peak = env.clamp(peak + 1))) }, Modifier.weight(1f))
                }
            }
        }
        is PointItem -> {
            val ps = session.library.point(item.symbol)
            if (ps == null || ps.orientable) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BigButton("Turn ⟲", { session.replace(item.copy(angle = (item.angle + 345) % 360)) }, Modifier.weight(1f))
                    BigButton("Turn ⟳", { session.replace(item.copy(angle = (item.angle + 15) % 360)) }, Modifier.weight(1f))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BigButton("Smaller", { session.replace(item.copy(scale = (item.scale / 1.25).coerceAtLeast(0.2))) }, Modifier.weight(1f))
                BigButton("Bigger", { session.replace(item.copy(scale = (item.scale * 1.25).coerceAtMost(8.0))) }, Modifier.weight(1f))
            }
            if (ps?.hasText == true || ps?.hasValue == true || item.text != null) {
                val what = if (ps?.numeric == true) "number" else "text"
                BigButton(if (item.text.isNullOrEmpty()) "Add $what" else "Change $what", { ui.askText = item }, Modifier.fillMaxWidth())
            }
        }
        else -> {}
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BigButton("Delete", { session.remove(listOf(item.id)); ui.selected = null }, Modifier.weight(1f), danger = true)
        BigButton("Done", { ui.selected = null }, Modifier.weight(1f), primary = true)
    }
    Text("Drag one of its blue points to move that point, or the item to move it all.",
        color = Field.muted, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun PanelChip(label: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = Field.button),
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (on) Field.accent else Field.raised,
            contentColor = if (on) Field.onAccent else Field.text,
        ),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
    }
}

/** Every symbol, by picker category, with a search box. */
@Composable
fun SymbolPicker(session: SketchSession, ui: SketchUi, why: PickerFor) {
    val lib = session.library
    var category by remember { mutableStateOf(SymbolLibrary.CATEGORIES.first().first) }
    var query by remember { mutableStateOf("") }
    val kindOnly = (why as? PickerFor.Restyle)?.kind
    val list = (if (query.isBlank()) lib.inCategory(category) else lib.search(query))
        .filter { kindOnly == null || it.kind == kindOnly }
    val title = when (why) {
        PickerFor.Tool -> "Choose a tool"
        is PickerFor.SlotAt -> "Choose a symbol for this slot"
        is PickerFor.Restyle -> "Change the symbol"
    }
    fun close() { ui.picker = null }
    fun pick(s: SketchSymbol) {
        val slot = Slot(s.kind, s.thName)
        when (why) {
            PickerFor.Tool -> { ui.slot = slot; ui.mode = SketchMode.DRAW }
            is PickerFor.SlotAt -> saveToolbar(ui, ui.toolbar.withSlot(why.row, why.index, slot), session.folder.parentFile)
            is PickerFor.Restyle -> session.items.firstOrNull { it.id == why.itemId }?.let { item ->
                val next: SketchItem = when (item) {
                    is LineItem -> item.copy(symbol = s.thName, closed = item.closed || (lib.line(s.thName)?.closed == true))
                    is PointItem -> item.copy(symbol = s.thName)
                    is cavesurvey.core.sketch.AreaItem -> item.copy(symbol = s.thName)
                }
                session.replace(next)
            }
        }
        close()
    }
    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().padding(12.dp).background(Field.background, RoundedCornerShape(18.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Field.text)
                if (why is PickerFor.SlotAt) {
                    val row = if (why.row < 0) ui.toolbar.quick else ui.toolbar.rows.getOrElse(why.row) { emptyList() }
                    if (why.index < row.size) {
                        BigButton("Empty slot", { saveToolbar(ui, ui.toolbar.withoutSlot(why.row, why.index), session.folder.parentFile); close() })
                        Spacer(Modifier.size(8.dp))
                    }
                }
                BigButton("Close", { close() })
            }
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Search, e.g. pit, water, gypsum") })
            if (query.isBlank()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((id, label) in SymbolLibrary.CATEGORIES) PanelChip(label, category == id) { category = id }
                }
            }
            if (list.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text("Nothing here.", color = Field.muted, style = MaterialTheme.typography.bodyLarge)
                }
            }
            LazyVerticalGrid(GridCells.Adaptive(96.dp), Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list, key = { "${it.kind.word}/${it.thName}" }) { s ->
                    Button(
                        onClick = { pick(s) },
                        modifier = Modifier.heightIn(min = 76.dp),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(6.dp),
                        border = if (ui.slot == Slot(s.kind, s.thName)) BorderStroke(2.dp, Field.accent) else null,
                        colors = ButtonDefaults.buttonColors(containerColor = Field.raised, contentColor = Field.text),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            SymbolIcon(s, session.renderer, Modifier.size(width = 76.dp, height = 38.dp))
                            Text(s.label, style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp), maxLines = 2)
                            Text(s.kind.word, style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp), color = Field.muted)
                        }
                    }
                }
            }
        }
    }
}

/** Saves the toolbar file next to the survey folders, off the screen's thread. */
internal fun saveToolbar(ui: SketchUi, next: Toolbar, root: File?) {
    ui.toolbar = next
    if (root == null) return
    Thread {
        try { next.save(root) } catch (_: Exception) { }
    }.apply { isDaemon = true }.start()
}

/** The text of a label or station mark, or the number in a ceiling height or ledge drop. */
@Composable
fun LabelDialog(session: SketchSession, ui: SketchUi, item: PointItem) {
    var text by remember(item) { mutableStateOf(item.text ?: "") }
    val isNew = item.id <= 0
    val sym = session.library.point(item.symbol)
    val numeric = sym?.numeric == true
    // A number: digits with one decimal point (a comma counts as one).
    val ok = text.isNotBlank() && (!numeric || numberText(text) != null)
    fun done(save: Boolean) {
        if (save && ok) {
            val t = if (numeric) numberText(text)!! else text.trim()
            if (isNew) session.add(item.copy(text = t)) else session.replace(item.copy(text = t))
        }
        ui.askText = null
    }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    AlertDialog(
        onDismissRequest = { done(false) },
        confirmButton = { BigButton(if (isNew) "Place" else "Save", { done(true) }, primary = true, enabled = ok) },
        dismissButton = { BigButton("Cancel", { done(false) }) },
        title = {
            Text(when {
                sym?.thName == SymbolLibrary.STATION -> "Station name"
                numeric -> "${sym!!.label} (${if (session.lengthUnit == "feet") "feet" else "metres"})"
                else -> "Label text"
            })
        },
        text = {
            OutlinedTextField(text, { text = it }, singleLine = numeric,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                keyboardOptions = if (numeric) androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal) else androidx.compose.foundation.text.KeyboardOptions.Default,
                placeholder = if (numeric) ({ Text("Number, e.g. 12") }) else null)
        },
        containerColor = Field.surface,
    )
    if (numeric) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** [s] as a plain number ("12", "3.5"), or null when it isn't one. */
internal fun numberText(s: String): String? {
    val t = s.trim().replace(',', '.')
    if (t.isEmpty() || t.length > 8 || !Regex("[0-9]+(\\.[0-9]*)?|\\.[0-9]+").matches(t)) return null
    return t.trimEnd('.')
}
