package cavesurvey.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import cavesurvey.core.sketch.LineEdit
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.P2
import cavesurvey.core.sketch.PointItem
import cavesurvey.core.sketch.SketchItem
import cavesurvey.core.sketch.SketchOp
import cavesurvey.core.sketch.anchorLoose

/**
 * The sketch's Edit tool: pick a line, area or symbol with a tap, then reshape it point by
 * point. A drag that starts near a point moves that point by as much as the finger moves, so
 * a gloved finger never has to cover it; a drag on the line between points adds a point there
 * and moves it. With a reach, the points either side follow too, easing off along the line.
 * Each drag or button is one change: saved before it shows as saved, and one Undo takes it back.
 */
object SketchEditTool {
    /** How far, along the line on screen, the neighbours follow a dragged point: Point, Near, Wide. */
    val REACH_DP = floatArrayOf(0f, 60f, 160f)
    val REACH_NAMES = listOf("Point", "Near", "Wide")
    /** A press this close to a point (screen dp) picks the point up: wide enough for a glove. */
    const val POINT_DP = 32f
    /** A press this close to the line between points adds a point there. */
    const val LINE_DP = 24f
    /** A tap this close to an item picks it. */
    const val PICK_DP = 28f
}

/** What a press picked up: point [index] of [base], which may have a point just added under the finger. */
class EditGrab(val base: SketchItem, val index: Int, val added: Boolean)

/**
 * The point a press at [p] picks up on the chosen [item]: the nearest point within [pointTol],
 * or else a new point on the line within [lineTol]. Null when the press is away from the item,
 * which then moves the view instead.
 */
fun editGrab(item: SketchItem, p: P2, pointTol: Double, lineTol: Double): EditGrab? {
    val (i, d) = LineEdit.nearestNode(item, p) ?: return null
    if (d <= pointTol) return EditGrab(item, i, false)
    if (item is PointItem) return null
    val on = LineEdit.nearestOnLine(item, p) ?: return null
    if (on.distance > lineTol) return null
    val (added, at) = LineEdit.insert(item, on.seg, on.t)
    return if (added === item) null else EditGrab(added, at, true)
}

/** Commits an edited item: the points it moved or added are tied to the legs again, the rest keep their ties. */
fun commitEdit(session: SketchSession, edited: SketchItem) = session.replace(anchorLoose(edited, session.legs))

/**
 * Draws the chosen item's points for editing: small dots for every point, a ring round the
 * current one, and the curve handles of the pieces either side of it. [k] is the page-to-path
 * scale and [hair] one screen pixel in path units.
 */
fun DrawScope.drawEditHandles(item: SketchItem, current: Int, k: Float, hair: Float) {
    val nodes = LineEdit.nodes(item)
    if (nodes.isEmpty()) return
    fun o(p: P2) = Offset(p.x.toFloat() * k, p.y.toFloat() * k)
    // A thin line through the points shows their order, even where the drawn symbol hides it.
    if (nodes.size >= 2) {
        val path = Path().apply {
            moveTo(o(nodes[0].p).x, o(nodes[0].p).y)
            for (i in 1 until nodes.size) lineTo(o(nodes[i].p).x, o(nodes[i].p).y)
            if (LineEdit.isClosed(item)) close()
        }
        drawPath(path, Field.info.copy(alpha = 0.5f), style = Stroke(width = 1.2f * hair))
    }
    drawPoints(nodes.map { o(it.p) }, PointMode.Points, Field.info, strokeWidth = 9f * hair, cap = StrokeCap.Round)
    val c = current.coerceIn(0, nodes.lastIndex)
    val here = o(nodes[c].p)
    // Handles: the one arriving at this point, and the one leaving it.
    val handles = buildList {
        nodes[c].c2?.let { add(it) }
        nodes.getOrNull(c + 1)?.c1?.let { add(it) }
    }
    for (h in handles) {
        drawLine(Field.info, here, o(h), strokeWidth = 1.2f * hair)
        drawCircle(Field.info, radius = 3.5f * hair, center = o(h))
    }
    drawCircle(Field.accent, radius = 13f * hair, center = here, style = Stroke(width = 3f * hair))
    drawCircle(Field.accent, radius = 5f * hair, center = here)
}

/** The tool panel while an item is chosen in Edit mode. */
@Composable
fun EditPanel(session: SketchSession, ui: SketchUi, item: SketchItem) {
    val sym = session.library.get(item.kind, item.symbol)
    val nodes = LineEdit.nodes(item)
    val i = ui.editPoint.coerceIn(0, nodes.lastIndex)
    if (i != ui.editPoint) ui.editPoint = i
    val name = sym?.label ?: item.symbol
    Text(if (item is PointItem) name else "$name · point ${i + 1} of ${nodes.size}",
        style = MaterialTheme.typography.titleMedium, color = Field.text)
    if (item is PointItem) {
        Text("Drag the symbol to move it.", color = Field.muted, style = MaterialTheme.typography.bodySmall)
    } else {
        val closed = LineEdit.isClosed(item)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BigButton("‹ Previous", { ui.editPoint = if (i > 0) i - 1 else if (closed) nodes.lastIndex else 0 },
                Modifier.weight(1f), enabled = closed || i > 0)
            BigButton("Next ›", { ui.editPoint = if (i < nodes.lastIndex) i + 1 else if (closed) 0 else i },
                Modifier.weight(1f), enabled = closed || i < nodes.lastIndex)
        }
        Text("A drag moves", color = Field.muted, style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SketchEditTool.REACH_NAMES.forEachIndexed { r, label ->
                EditChip(label, ui.reach == r, Modifier.weight(1f)) { ui.reach = r }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BigButton("Add point", {
                val (added, at) = LineEdit.insertAfter(item, i)
                if (added !== item) { commitEdit(session, added); ui.editPoint = at }
            }, Modifier.weight(1f))
            BigButton("Delete point", {
                commitEdit(session, LineEdit.delete(item, i))
                ui.editPoint = (i - 1).coerceAtLeast(0)
            }, Modifier.weight(1f), enabled = LineEdit.canDelete(item))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val smooth = LineEdit.isSmooth(item, i)
            BigButton(if (smooth) "Make sharp" else "Make smooth", {
                commitEdit(session, if (smooth) LineEdit.sharpen(item, i) else LineEdit.smooth(item, i))
            }, Modifier.weight(1f), enabled = nodes.size >= 2)
            if (item is LineItem) {
                BigButton(if (item.closed) "Open here" else "Split here", {
                    val pieces = LineEdit.split(item, i)
                    if (pieces.size == 2) {
                        // One change: the first piece keeps the line's id, the second is new.
                        session.edit(listOf(SketchOp.Replace(pieces[0]), SketchOp.Add(pieces[1])))
                    } else {
                        session.replace(pieces[0])
                        ui.editPoint = 0
                    }
                }, Modifier.weight(1f), enabled = LineEdit.canSplit(item, i))
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BigButton("Symbol & weight", { ui.mode = SketchMode.SELECT }, Modifier.weight(1f))
        BigButton("Done", { ui.selected = null }, Modifier.weight(1f), primary = true)
    }
    Text(
        if (item is PointItem) "Tap another item to edit it instead."
        else "Drag near a point to move it; the finger can stay beside it. Drag the line between points to add a bend there. Undo takes back each change.",
        color = Field.muted, style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun EditChip(label: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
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
