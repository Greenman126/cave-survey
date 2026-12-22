package cavesurvey.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The field theme: dark, high contrast, amber accent, and compact, with small buttons in
 * toolbars rather than big blocks.
 *
 * Buttons are drawn [Field.button] tall, but every tap target is still at least [Field.touch]
 * (48 dp, Material's minimum): Material pads each button's tap area out to 48 dp even where
 * it looks smaller. That keeps them usable with thin gloves or the Tab Active2's Glove Touch
 * mode. Long presses are unreliable through gloves, so nothing everyday needs one: the only
 * long press is on the instrument button, for the remote buttons the user asked to keep out of
 * the way (the BRIC4's own button does the same job).
 */
object Field {
    val background = Color(0xFF101418)
    val surface = Color(0xFF1A2026)
    val panel = Color(0xFF182029)
    /** Buttons: a step lighter than the panels, so a plain button still reads as a button. */
    val raised = Color(0xFF29323C)
    val line = Color(0xFF222A31)
    val text = Color(0xFFE8ECEF)
    val muted = Color(0xFF9AA6B1)
    val accent = Color(0xFFF2A33A)
    val onAccent = Color(0xFF1A1206)
    val good = Color(0xFF4CC38A)
    val info = Color(0xFF5BA4E6)
    val warnBg = Color(0xFF2A2116)
    val warnText = Color(0xFFFFD9A3)
    val danger = Color(0xFFE5675C)
    /** Row behind a backsight more than 2° off its foresight: plainly red, still easy to read white text on in the dark. */
    val backsight = Color(0xFF7A1F1F)
    /** Row behind a backsight that agrees: a quiet slate blue, so it doesn't read as a leg shot. */
    val backsightGood = Color(0xFF1E3248)
    val backsightNote = Color(0xFFF3C4BF)

    /** Smallest tap target for anything tapped: Material's minimum. */
    val touch = 48.dp
    /** How tall a button is drawn. Its tap area is padded out to [touch]. */
    val button = 40.dp
    val row = 48.dp
    /** Splays come in bunches and are tapped less, so their rows are a little shorter. */
    val splayRow = 40.dp
    val corner = 10.dp
}

/** "1 survey", "3 surveys". */
fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

private val typography = Typography(
    bodyLarge = TextStyle(fontSize = 17.sp),
    bodyMedium = TextStyle(fontSize = 15.sp),
    bodySmall = TextStyle(fontSize = 13.sp),
    titleLarge = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
)

@Composable
fun FieldTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Field.accent, onPrimary = Field.onAccent,
            background = Field.background, onBackground = Field.text,
            surface = Field.surface, onSurface = Field.text,
            surfaceVariant = Field.panel, onSurfaceVariant = Field.muted,
            error = Field.danger, outline = Field.muted,
        ),
        typography = typography,
        content = content,
    )
}

/**
 * The app's button: drawn [Field.button] tall with a 48 dp tap area. [primary] gives the amber
 * fill for the main action on a screen. (The name is older than the compact look; other
 * branches still call it, so it stays.)
 */
@Composable
fun BigButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = Field.button).defaultMinSize(minWidth = Field.touch),
        shape = RoundedCornerShape(Field.corner),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = when { primary -> Field.accent; danger -> Field.danger; else -> Field.raised },
            contentColor = when { primary -> Field.onAccent; danger -> Color.White; else -> Field.text },
            disabledContainerColor = Field.raised.copy(alpha = 0.45f),
            disabledContentColor = Field.muted.copy(alpha = 0.6f),
        ),
    ) {
        // One line always: a label that wraps makes the button hard to read at a glance.
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
    }
}

/**
 * A toolbar button: a short label on a flat background, amber when [on]. Toolbars are rows of
 * these along the top of a screen. [solid] fills amber when on (a choice, like Plan or
 * Profile); otherwise an on button shows an amber edge and text (a switch, like Splays).
 */
@Composable
fun ToolButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    on: Boolean = false,
    solid: Boolean = true,
    enabled: Boolean = true,
) {
    val filled = on && solid
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = Field.button).defaultMinSize(minWidth = Field.touch),
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        border = if (on && !solid) BorderStroke(1.5.dp, Field.accent) else null,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (filled) Field.accent else Field.raised,
            contentColor = when { filled -> Field.onAccent; on -> Field.accent; !solid -> Field.muted; else -> Field.text },
            disabledContainerColor = Field.raised.copy(alpha = 0.45f),
            disabledContentColor = Field.muted.copy(alpha = 0.5f),
        ),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
    }
}

/** The square back button at the top left of a screen. */
@Composable
fun BackButton(onClick: () -> Unit, description: String = "Back") {
    Button(
        onClick = onClick,
        modifier = Modifier.size(Field.button).semantics { contentDescription = description },
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Field.raised, contentColor = Field.text),
    ) {
        Text("‹", style = MaterialTheme.typography.titleLarge.copy(fontSize = 26.sp), maxLines = 1)
    }
}

/** Zoom in, zoom out and fit, stacked at the bottom right of a plot or sketch. */
@Composable
fun ZoomButtons(zoomIn: () -> Unit, zoomOut: () -> Unit, fit: () -> Unit, paper: (() -> Unit)? = null) {
    // Each is drawn 44 dp square; with Material's padding they sit 48 dp apart.
    // Paper, where given, zooms to true paper size at the drawing scale.
    val buttons = listOf("+" to zoomIn, "−" to zoomOut, "Fit" to fit) + listOfNotNull(paper?.let { "Paper" to it })
    for ((label, action) in buttons) {
        Button(
            onClick = action,
            modifier = Modifier.size(44.dp),
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(0.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Field.raised.copy(alpha = 0.92f), contentColor = Field.text),
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = when (label) { "Fit" -> 14.sp; "Paper" -> 11.sp; else -> 20.sp }), maxLines = 1)
        }
    }
}
