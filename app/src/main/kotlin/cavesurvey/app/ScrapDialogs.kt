package cavesurvey.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.unit.dp
import cavesurvey.core.sketch.Scraps

/** A scrap's name cut to fit a button: "Upper passage by the d…". */
fun shortName(name: String, max: Int = 18): String = if (name.length <= max) name else name.take(max - 1).trimEnd() + "…"

/** What the scrap dialog is asking to be sure of. */
private sealed class ScrapConfirm {
    data object Delete : ScrapConfirm()
    data class Join(val into: Int) : ScrapConfirm()
}

/**
 * Names, joins or deletes the scrap on the screen. Joining and deleting ask once more first,
 * and Undo takes either back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScrapDialog(session: SketchSession, close: () -> Unit) {
    val n = session.scrap
    val current = session.nameOf(n)
    var name by remember(n) { mutableStateOf(session.scrapNames[n] ?: "") }
    var confirm by remember(n) { mutableStateOf<ScrapConfirm?>(null) }
    val size = session.items.size
    val others = session.scraps.filter { it != n }

    when (val c = confirm) {
        ScrapConfirm.Delete -> AlertDialog(
            onDismissRequest = { confirm = null },
            confirmButton = { BigButton("Delete", { session.deleteScrap(n); close() }, danger = true) },
            dismissButton = { BigButton("Cancel", { confirm = null }) },
            title = { Text("Delete $current?") },
            text = {
                Text("Its ${plural(size, "item")} leave the screen and the exports. Undo brings it back, " +
                    "and it is kept under Deleted on the scrap strip.", color = Field.text)
            },
            containerColor = Field.surface,
        )
        is ScrapConfirm.Join -> {
            val into = session.nameOf(c.into)
            AlertDialog(
                onDismissRequest = { confirm = null },
                confirmButton = { BigButton("Join", { session.joinScrap(n, c.into); close() }, primary = true) },
                dismissButton = { BigButton("Cancel", { confirm = null }) },
                title = { Text("Join $current into $into?") },
                text = {
                    Text("Its ${plural(size, "item")} move into $into, where they stay as drawn, and $current goes. " +
                        "Undo puts both back as they were.", color = Field.text)
                },
                containerColor = Field.surface,
            )
        }
        null -> AlertDialog(
            onDismissRequest = close,
            confirmButton = {
                BigButton("Save name", {
                    session.rename(n, name)
                    close()
                }, primary = true, enabled = Scraps.cleanName(name) != session.scrapNames[n])
            },
            dismissButton = { BigButton("Close", close) },
            title = { Text(current) },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(name, { if (it.length <= Scraps.NAME_MAX) name = it }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text("Name") }, placeholder = { Text(Scraps.name(n)) })
                    Text("A blank name goes back to ${Scraps.name(n)}.", color = Field.muted, style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider(color = Field.line)
                    if (others.isNotEmpty()) {
                        Text("Join into another scrap", color = Field.text, style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (m in others) ToolButton(shortName(session.nameOf(m)), { confirm = ScrapConfirm.Join(m) })
                        }
                        HorizontalDivider(color = Field.line)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BigButton("Delete scrap…", { confirm = ScrapConfirm.Delete }, danger = true, enabled = others.isNotEmpty())
                        if (others.isEmpty()) {
                            Text("The only scrap can't be deleted; erase its lines instead.", color = Field.muted,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            containerColor = Field.surface,
        )
    }
}

/** Deleted scraps of this view, each with a button to bring it back. */
@Composable
fun DeletedScrapsDialog(session: SketchSession, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        confirmButton = { BigButton("Close", close) },
        title = { Text("Deleted scraps") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (session.deletedScraps.isEmpty()) Text("None.", color = Field.muted)
                for (d in session.deletedScraps) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.name, color = Field.text, maxLines = 1)
                            d.joinedInto?.let {
                                Text("Joined into $it, so its lines are there too.", color = Field.muted,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        ToolButton("Bring back", { session.restoreScrap(d.number); close() })
                    }
                }
            }
        },
        containerColor = Field.surface,
    )
}
