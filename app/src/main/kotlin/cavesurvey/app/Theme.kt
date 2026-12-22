package cavesurvey.app

import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The field theme from the mockups: dark, high contrast, amber accent.
 *
 * Sizes are set for the Galaxy Tab Active2 (8 inches, 1280 x 800) used with gloves: every
 * control is at least [Field.touch] tall, text starts at 18 sp, and nothing needs a long
 * press, since long presses are unreliable through gloves and in Glove Touch mode.
 */
object Field {
    val background = Color(0xFF101418)
    val surface = Color(0xFF1A2026)
    val panel = Color(0xFF182029)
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

    /** Smallest height for anything tapped. Material's minimum is 48 dp; gloves need more. */
    val touch = 64.dp
    val row = 60.dp
    /** Splays come in bunches and are tapped less, so their rows are a little shorter. */
    val splayRow = 52.dp
}

/** "1 survey", "3 surveys". */
fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

private val typography = Typography(
    bodyLarge = TextStyle(fontSize = 20.sp),
    bodyMedium = TextStyle(fontSize = 18.sp),
    bodySmall = TextStyle(fontSize = 15.sp),
    titleLarge = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.SemiBold),
    labelLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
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

/** A large, glove-sized button. [primary] gives the amber fill for the main action on a screen. */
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
        modifier = modifier.heightIn(min = Field.touch).defaultMinSize(minWidth = 96.dp),
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = when { primary -> Field.accent; danger -> Field.danger; else -> Field.surface },
            contentColor = when { primary -> Field.onAccent; danger -> Color.White; else -> Field.text },
            disabledContainerColor = Field.surface,
            disabledContentColor = Field.muted.copy(alpha = 0.6f),
        ),
    ) {
        // One line always: a label that wraps makes the button hard to read at a glance.
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
    }
}
