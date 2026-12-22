package cavesurvey.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cavesurvey.core.plot.Layout
import cavesurvey.core.plot.ProjectedProfile
import cavesurvey.core.plot.Turn
import cavesurvey.core.plot.bearingLabel
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Picks the bearing the projected profile sketch faces. The line plot swivels round as the
 * bearing changes, tipped forward so it reads in three dimensions, and settles level (the
 * projected profile as it will be drawn) a moment after the last touch. Nothing changes until
 * Use is pressed; then anything drawn follows its legs to the new bearing, and a big change is
 * shown first with Reshape or Keep as drawn, as when Survex closes a loop.
 */
@Composable
fun FacingDialog(layout: Layout, current: Double, drawn: Boolean, onUse: (Double) -> Unit, onDismiss: () -> Unit) {
    var facing by remember { mutableDoubleStateOf(current) }
    val best = remember(layout) { ProjectedProfile.bestFacing(layout) }
    var picking by remember { mutableStateOf(false) }
    var touch by remember { mutableIntStateOf(0) }
    LaunchedEffect(touch) { if (touch > 0) { delay(SWIVEL_SETTLE_MS); picking = false } }
    val tilt by animateFloatAsState(if (picking) SWIVEL_TILT else 0f, tween(350), label = "swivel")
    val changed = facing.roundToInt() != current.roundToInt()
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { BigButton("Use ${bearingLabel(facing)}", { onUse(facing) }, primary = true, enabled = changed) },
        dismissButton = { BigButton("Cancel", onDismiss) },
        title = { Text("Projected profile facing") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SwivelPreview(layout, Turn(facing, tilt.toDouble()),
                    Modifier.fillMaxWidth().height(220.dp).background(Field.background, RoundedCornerShape(Field.corner)))
                FacingPicker(facing, best, { facing = it }, { picking = true; touch++ })
                Text(
                    if (drawn) "What is drawn follows its legs to the new bearing. A big change is shown first, to reshape or keep as drawn."
                    else "Drag round the dial or step it. Best looks square to the cave's main line.",
                    style = MaterialTheme.typography.bodySmall, color = Field.muted,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        },
        containerColor = Field.surface,
    )
}
