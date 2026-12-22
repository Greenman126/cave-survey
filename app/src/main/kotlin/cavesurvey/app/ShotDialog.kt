package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cavesurvey.core.Lengths
import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag

data class ShotInput(
    val from: String,
    val to: String?,
    val distance: Double,
    val azimuth: Double,
    val clino: Double,
    val comment: String?,
    val flags: Set<ShotFlag>,
)

/**
 * Typing a shot in, or changing one. Fields are large for gloves. Distance is in the survey's
 * own unit ([lengthUnit], feet for new surveys). Inclination is typed as a signed number,
 * negative for down; its keyboard is asked for a minus key (see [SignedNumberField]).
 *
 * On a phone held upright Distance, Azimuth and Inclination each get a full-width row, so
 * their labels stay on one line. With room for all three side by side (a tablet), they share one row.
 */
@Composable
fun ShotDialog(
    initial: Shot?,
    suggestedFrom: String,
    suggestedTo: String,
    onDismiss: () -> Unit,
    onSave: (ShotInput) -> Unit,
    onDelete: (() -> Unit)? = null,
    onRestore: (() -> Unit)? = null,
    lengthUnit: String = Lengths.METRES,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ShotForm(initial, suggestedFrom, suggestedTo, onDismiss, onSave, onDelete, onRestore, lengthUnit)
    }
}

/** The dialog's content, on its own so the screen picture tests can draw it. */
@Composable
fun ShotForm(
    initial: Shot?,
    suggestedFrom: String,
    suggestedTo: String,
    onDismiss: () -> Unit,
    onSave: (ShotInput) -> Unit,
    onDelete: (() -> Unit)? = null,
    onRestore: (() -> Unit)? = null,
    lengthUnit: String = Lengths.METRES,
) {
    var from by remember { mutableStateOf(initial?.from ?: suggestedFrom) }
    var splay by remember { mutableStateOf(initial?.isSplay ?: false) }
    var to by remember { mutableStateOf(initial?.to ?: suggestedTo) }
    var dist by remember { mutableStateOf(initial?.let { fmt(it.distance, 3) } ?: "") }
    var azi by remember { mutableStateOf(initial?.let { fmt(it.azimuth, 2) } ?: "") }
    var inc by remember { mutableStateOf(initial?.let { fmt(it.clino, 2) } ?: "") }
    var comment by remember { mutableStateOf(initial?.comment ?: "") }
    var flags by remember { mutableStateOf(initial?.flags ?: emptySet()) }

    val unit = Lengths.short(lengthUnit)
    val longest = Lengths.longestShot(lengthUnit)
    val d = parseNumber(dist)
    val a = parseNumber(azi)
    val i = parseNumber(inc)
    val errors = buildList {
        if (from.isBlank()) add("From station is needed")
        if (!splay && to.isBlank()) add("To station is needed, or tick Splay")
        if (d == null || d <= 0 || d > longest) add("Distance must be between 0 and ${fmt(longest, 0)} $unit")
        if (a == null || a < 0 || a >= 360) add("Azimuth must be from 0 to 359.99°")
        if (i == null || i < -90 || i > 90) add("Inclination must be from -90 to 90°, with a minus sign for down")
    }
    val anyTyped = dist.isNotBlank() || azi.isNotBlank() || inc.isNotBlank()

    BoxWithConstraints {
        // Below this the three readings don't fit side by side with readable labels.
        val narrow = maxWidth < 560.dp
        val outer = if (narrow) 8.dp else 16.dp
        val inner = if (narrow) 16.dp else 24.dp
        Column(
            Modifier.widthIn(max = 760.dp).padding(outer)
                .background(Field.surface, RoundedCornerShape(14.dp))
                .verticalScroll(rememberScrollState()).padding(inner),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(if (initial == null) "Type a shot in" else "Change shot", style = MaterialTheme.typography.titleLarge,
                color = Field.text)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                InputField("From", from, { from = it }, Modifier.weight(1f), number = false)
                InputField("To", if (splay) "" else to, { to = it }, Modifier.weight(1f), number = false, enabled = !splay)
                CheckRow("Splay", splay) { splay = it }
            }
            val distance: @Composable (Modifier) -> Unit = { m -> InputField("Distance $unit", dist, { dist = it }, m) }
            val azimuth: @Composable (Modifier) -> Unit = { m -> InputField("Azimuth °", azi, { azi = it }, m) }
            val inclination: @Composable (Modifier) -> Unit = { m ->
                SignedNumberField("Inclination °", inc, { inc = it }, m, placeholder = "−12 for down")
            }
            if (narrow) {
                distance(Modifier.fillMaxWidth())
                azimuth(Modifier.fillMaxWidth())
                inclination(Modifier.fillMaxWidth())
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    distance(Modifier.weight(1f))
                    azimuth(Modifier.weight(1f))
                    inclination(Modifier.weight(1f))
                }
            }
            InputField("Comment", comment, { comment = it }, Modifier.fillMaxWidth(), number = false)
            if (initial != null) {
                val flagChoices = listOf(ShotFlag.DUPLICATE to "Duplicate", ShotFlag.SURFACE to "Surface",
                    ShotFlag.EXCLUDED to "Excluded")
                val box: @Composable (Pair<ShotFlag, String>) -> Unit = { (flag, label) ->
                    CheckRow(label, flag in flags) { on -> flags = if (on) flags + flag else flags - flag }
                }
                if (narrow) Column { flagChoices.forEach { box(it) } }
                else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { flagChoices.forEach { box(it) } }
            }
            if (anyTyped) for (e in errors) Text(e, color = Field.warnText, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                BigButton("Cancel", onDismiss)
                if (initial != null && !initial.deleted && onDelete != null) BigButton("Delete", onDelete, danger = true)
                if (initial != null && initial.deleted && onRestore != null) BigButton("Restore", onRestore)
                Spacer(Modifier.weight(1f))
                BigButton("Save", {
                    onSave(ShotInput(from.trim(), if (splay) null else to.trim(), d!!, a!!, i!!,
                        comment.trim().ifEmpty { null }, flags))
                }, primary = true, enabled = errors.isEmpty())
            }
        }
    }
}

/**
 * A typed number: a comma works as the decimal point, and a minus sign may be the Unicode
 * one (−) or a dash some keyboards put in its place.
 */
fun parseNumber(text: String): Double? =
    text.trim().replace(',', '.').replace('\u2212', '-').replace('\u2013', '-').replace(" ", "")
        .toDoubleOrNull()?.takeIf { it.isFinite() }

/**
 * A number field whose keyboard offers a minus key. Compose's number keyboards don't ask for
 * one, and some Samsung keyboards then leave it off, so this adds Android's "signed number"
 * flag to what the field tells the keyboard.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SignedNumberField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier, placeholder: String? = null) {
    InterceptPlatformTextInput(
        interceptor = { request, nextHandler ->
            val signed = PlatformTextInputMethodRequest { outAttributes ->
                request.createInputConnection(outAttributes).also { addSignedFlag(outAttributes) }
            }
            nextHandler.startInputMethod(signed)
        },
    ) {
        InputField(label, value, onChange, modifier, placeholder = placeholder)
    }
}

/** Asks the keyboard for a minus key on a number field. Text fields are left alone. */
fun addSignedFlag(info: EditorInfo) {
    if ((info.inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER) {
        info.inputType = info.inputType or InputType.TYPE_NUMBER_FLAG_SIGNED or InputType.TYPE_NUMBER_FLAG_DECIMAL
    }
}

@Composable
private fun InputField(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier,
    number: Boolean = true, enabled: Boolean = true, placeholder: String? = null,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, modifier = modifier.heightIn(min = Field.touch),
        label = { Text(label, maxLines = 1) }, singleLine = true, enabled = enabled,
        placeholder = placeholder?.let { { Text(it, maxLines = 1) } },
        textStyle = MaterialTheme.typography.bodyLarge,
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text),
    )
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.heightIn(min = Field.touch).clickable { onChange(!checked) }.padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onChange, colors = CheckboxDefaults.colors(checkedColor = Field.accent, checkmarkColor = Field.onAccent))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = Field.text)
    }
}

/** Only what changed goes into the log, as one edit entry. */
fun changesFor(shot: Shot, r: ShotInput): Map<String, String?> {
    val c = LinkedHashMap<String, String?>()
    if (r.from != shot.from) c["from"] = r.from
    if (r.to != shot.to) c["to"] = r.to
    if (fmt(r.distance, 3) != fmt(shot.distance, 3)) c["dist"] = fmt(r.distance, 3)
    if (fmt(r.azimuth, 2) != fmt(shot.azimuth, 2)) c["az"] = fmt(r.azimuth, 2)
    if (fmt(r.clino, 2) != fmt(shot.clino, 2)) c["inc"] = fmt(r.clino, 2)
    if (r.comment != shot.comment) c["comment"] = r.comment
    if (r.flags != shot.flags) c["flags"] = ShotFlag.format(r.flags)
    return c
}
