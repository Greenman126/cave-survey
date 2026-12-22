package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
 * Typing a shot in, or changing one. Fields are large for gloves. Inclination has its own
 * +/- button because some Samsung number keyboards have no minus key.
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
) {
    var from by remember { mutableStateOf(initial?.from ?: suggestedFrom) }
    var splay by remember { mutableStateOf(initial?.isSplay ?: false) }
    var to by remember { mutableStateOf(initial?.to ?: suggestedTo) }
    var dist by remember { mutableStateOf(initial?.let { fmt(it.distance, 3) } ?: "") }
    var azi by remember { mutableStateOf(initial?.let { fmt(it.azimuth, 2) } ?: "") }
    var inc by remember { mutableStateOf(initial?.let { fmt(kotlin.math.abs(it.clino), 2) } ?: "") }
    var down by remember { mutableStateOf((initial?.clino ?: 0.0) < 0) }
    var comment by remember { mutableStateOf(initial?.comment ?: "") }
    var flags by remember { mutableStateOf(initial?.flags ?: emptySet()) }

    fun num(s: String) = s.trim().replace(',', '.').toDoubleOrNull()
    val d = num(dist)
    val a = num(azi)
    val i = num(inc)?.let { if (down) -it else it }
    val errors = buildList {
        if (from.isBlank()) add("From station is needed")
        if (!splay && to.isBlank()) add("To station is needed, or tick Splay")
        if (d == null || d <= 0 || d > 500) add("Distance must be between 0 and 500 m")
        if (a == null || a < 0 || a >= 360) add("Azimuth must be from 0 to 359.99°")
        if (i == null || i < -90 || i > 90) add("Inclination must be from -90 to 90°")
    }
    val anyTyped = dist.isNotBlank() || azi.isNotBlank() || inc.isNotBlank()

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.widthIn(min = 480.dp, max = 760.dp).padding(16.dp)
                .background(Field.surface, RoundedCornerShape(20.dp))
                .verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(if (initial == null) "Type a shot in" else "Change shot", style = MaterialTheme.typography.titleLarge,
                color = Field.text)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                InputField("From", from, { from = it }, Modifier.weight(1f), number = false)
                InputField("To", if (splay) "" else to, { to = it }, Modifier.weight(1f), number = false, enabled = !splay)
                CheckRow("Splay", splay) { splay = it }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                InputField("Distance m", dist, { dist = it }, Modifier.weight(1f))
                InputField("Azimuth °", azi, { azi = it }, Modifier.weight(1f))
                InputField("Inclination °", inc, { inc = it.removePrefix("-").also { s -> if (it.startsWith("-")) down = true } },
                    Modifier.weight(1f))
                BigButton(if (down) "− down" else "+ up", { down = !down })
            }
            InputField("Comment", comment, { comment = it }, Modifier.fillMaxWidth(), number = false)
            if (initial != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((flag, label) in listOf(ShotFlag.DUPLICATE to "Duplicate", ShotFlag.SURFACE to "Surface",
                        ShotFlag.EXCLUDED to "Excluded")) {
                        CheckRow(label, flag in flags) { on -> flags = if (on) flags + flag else flags - flag }
                    }
                }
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

@Composable
private fun InputField(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier,
    number: Boolean = true, enabled: Boolean = true,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, modifier = modifier.heightIn(min = Field.touch),
        label = { Text(label) }, singleLine = true, enabled = enabled,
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
