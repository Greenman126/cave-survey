package cavesurvey.app

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp

/**
 * The Unjoin button: after a new line joined another line's end, a small button shows next
 * to the join. Pressing it puts the lines back as they were and the new line as it was drawn,
 * as one undo step. It goes away with the next stroke, erase or pick, and whenever the joined
 * line is no longer as joined (Undo, an edit).
 */
@Composable
fun BoxScope.UnjoinButton(session: SketchSession, ui: SketchUi, scale: Float, pan: Offset) {
    val join = ui.lastJoin ?: return
    if (ui.mode != SketchMode.DRAW || !join.current(session.items)) return
    val sx = pan.x + join.at.x.toFloat() * scale
    val sy = pan.y + join.at.y.toFloat() * scale
    BigButton(
        "Unjoin",
        { ui.lastJoin = null; session.unjoin(join) },
        Modifier.align(Alignment.TopStart).layout { m, c ->
            val pl = m.measure(c.copy(minWidth = 0, minHeight = 0))
            val gap = 14.dp.roundToPx()
            val maxX = (c.maxWidth - pl.width).coerceAtLeast(0)
            val maxY = (c.maxHeight - pl.height).coerceAtLeast(0)
            val x = (sx.toInt() + gap).coerceIn(0, maxX)
            // Above the join, or below it near the top edge, so the finger does not hide it.
            val above = sy.toInt() - gap - pl.height
            val y = (if (above >= 0) above else sy.toInt() + gap).coerceIn(0, maxY)
            layout(pl.width, pl.height) { pl.place(x, y) }
        },
        primary = true,
    )
}
