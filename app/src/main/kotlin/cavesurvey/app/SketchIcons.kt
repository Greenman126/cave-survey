package cavesurvey.app

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The app's own toolbar icons, drawn as simple strokes on a 24 unit square so they stay sharp
 * at any size and need no icon library. Icons are tinted when drawn, so the colour here is
 * only a placeholder.
 */
object SketchIcons {
    private fun icon(name: String, strokes: PathBuilder.() -> Unit, fills: (PathBuilder.() -> Unit)? = null): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        b.path(stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round, pathBuilder = strokes)
        if (fills != null) b.path(fill = SolidColor(Color.White), pathBuilder = fills)
        return b.build()
    }

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcToRelative(r, r, 0f, true, true, 2 * r, 0f)
        arcToRelative(r, r, 0f, true, true, -2 * r, 0f)
        close()
    }

    private fun PathBuilder.square(cx: Float, cy: Float, h: Float) {
        moveTo(cx - h, cy - h); lineTo(cx + h, cy - h); lineTo(cx + h, cy + h); lineTo(cx - h, cy + h); close()
    }

    /** Draw: a pencil. */
    val draw = icon("draw", {
        moveTo(4f, 20f); lineTo(4f, 16f); lineTo(15f, 5f); lineTo(19f, 9f); lineTo(8f, 20f); close()
        moveTo(12.5f, 7.5f); lineTo(16.5f, 11.5f)
    })

    /** Erase: an eraser on its edge. */
    val erase = icon("erase", {
        moveTo(14f, 4f); lineTo(20f, 10f); lineTo(11f, 19f); lineTo(7f, 19f); lineTo(4f, 16f); close()
        moveTo(8.5f, 9.5f); lineTo(14.5f, 15.5f)
        moveTo(13f, 21f); lineTo(20f, 21f)
    })

    /** Edit: a curve with its points, for reshaping a line. */
    val edit = icon("edit", {
        moveTo(4f, 18f); curveTo(8f, 4f, 15f, 21f, 20f, 7f)
    }, {
        square(4f, 18f, 2.2f); square(11.6f, 12.4f, 2.2f); square(20f, 7f, 2.2f)
    })

    /** Select: a pointer. */
    val select = icon("select", {
        moveTo(6f, 3f); lineTo(6f, 18.5f); lineTo(10f, 14.8f); lineTo(12.8f, 21f); lineTo(15.4f, 19.8f)
        lineTo(12.6f, 13.8f); lineTo(18f, 13.6f); close()
    })

    /** Move the view: four arrows. */
    val move = icon("move", {
        moveTo(12f, 3f); lineTo(12f, 21f); moveTo(3f, 12f); lineTo(21f, 12f)
        moveTo(9f, 6f); lineTo(12f, 3f); lineTo(15f, 6f)
        moveTo(9f, 18f); lineTo(12f, 21f); lineTo(15f, 18f)
        moveTo(6f, 9f); lineTo(3f, 12f); lineTo(6f, 15f)
        moveTo(18f, 9f); lineTo(21f, 12f); lineTo(18f, 15f)
    })

    val undo = icon("undo", {
        moveTo(8.5f, 14f); lineTo(3.5f, 9f); lineTo(8.5f, 4f)
        moveTo(3.5f, 9f); lineTo(14.5f, 9f)
        curveTo(18f, 9f, 20.5f, 11.5f, 20.5f, 14.5f)
        curveTo(20.5f, 17.5f, 18f, 20f, 14.5f, 20f); lineTo(10f, 20f)
    })

    val redo = icon("redo", {
        moveTo(15.5f, 14f); lineTo(20.5f, 9f); lineTo(15.5f, 4f)
        moveTo(20.5f, 9f); lineTo(9.5f, 9f)
        curveTo(6f, 9f, 3.5f, 11.5f, 3.5f, 14.5f)
        curveTo(3.5f, 17.5f, 6f, 20f, 9.5f, 20f); lineTo(14f, 20f)
    })

    /** Plan: a folded map, the cave seen from above. */
    val plan = icon("plan", {
        moveTo(3f, 6f); lineTo(9f, 4f); lineTo(15f, 6f); lineTo(21f, 4f); lineTo(21f, 18f)
        lineTo(15f, 20f); lineTo(9f, 18f); lineTo(3f, 20f); close()
        moveTo(9f, 4f); lineTo(9f, 18f); moveTo(15f, 6f); lineTo(15f, 20f)
    })

    /** Extended profile: the passage seen from the side, stretched out flat. */
    val profile = icon("profile", {
        moveTo(2f, 9f); lineTo(7f, 9f); lineTo(11f, 15f); lineTo(15f, 15f); lineTo(18f, 20f); lineTo(22f, 20f)
        moveTo(3f, 3.5f); lineTo(21f, 3.5f)
        moveTo(5.5f, 1.5f); lineTo(3f, 3.5f); lineTo(5.5f, 5.5f)
        moveTo(18.5f, 1.5f); lineTo(21f, 3.5f); lineTo(18.5f, 5.5f)
    })

    /** Projected profile: the passage seen from the side, from one direction. */
    val projected = icon("projected", {
        moveTo(2f, 11f); lineTo(7f, 11f); lineTo(11f, 16f); lineTo(15f, 16f); lineTo(18f, 21f); lineTo(22f, 21f)
        moveTo(5f, 5f); quadTo(12f, -1f, 19f, 5f); quadTo(12f, 11f, 5f, 5f); close()
    }, { circle(12f, 5f, 1.8f) })

    /** Scraps: a stack of sheets. */
    val scraps = icon("scraps", {
        moveTo(12f, 3f); lineTo(21f, 8f); lineTo(12f, 13f); lineTo(3f, 8f); close()
        moveTo(3f, 12.5f); lineTo(12f, 17.5f); lineTo(21f, 12.5f)
        moveTo(3f, 17f); lineTo(12f, 22f); lineTo(21f, 17f)
    })

    /** Drawing settings: sliders. */
    val settings = icon("settings", {
        moveTo(3f, 6f); lineTo(21f, 6f); moveTo(3f, 12f); lineTo(21f, 12f); moveTo(3f, 18f); lineTo(21f, 18f)
    }, { circle(8f, 6f, 2.6f); circle(16f, 12f, 2.6f); circle(10f, 18f, 2.6f) })

    /** The projected profile's facing: a compass. */
    val facing = icon("facing", {
        circle(12f, 12f, 9f)
        moveTo(12f, 5.5f); lineTo(14.5f, 12f); lineTo(12f, 18.5f); lineTo(9.5f, 12f); close()
    }, { moveTo(12f, 5.5f); lineTo(14.5f, 12f); lineTo(9.5f, 12f); close() })

    /** Changes not saved: a warning sign. */
    val warning = icon("warning", {
        moveTo(12f, 3f); lineTo(22f, 20f); lineTo(2f, 20f); close()
        moveTo(12f, 9.5f); lineTo(12f, 14f)
    }, { circle(12f, 17f, 1.3f) })

    /** Fit the whole drawing on the screen: four corners. */
    val fit = icon("fit", {
        moveTo(4f, 9f); lineTo(4f, 4f); lineTo(9f, 4f)
        moveTo(15f, 4f); lineTo(20f, 4f); lineTo(20f, 9f)
        moveTo(20f, 15f); lineTo(20f, 20f); lineTo(15f, 20f)
        moveTo(9f, 20f); lineTo(4f, 20f); lineTo(4f, 15f)
    })

    /** Paper size: a page. */
    val paper = icon("paper", {
        moveTo(6f, 3f); lineTo(14f, 3f); lineTo(19f, 8f); lineTo(19f, 21f); lineTo(6f, 21f); close()
        moveTo(14f, 3f); lineTo(14f, 8f); lineTo(19f, 8f)
        moveTo(9f, 13f); lineTo(16f, 13f); moveTo(9f, 17f); lineTo(16f, 17f)
    })

    /** More choices, in a panel that opens above the bar: a small arrow up. */
    val more = icon("more", { moveTo(6f, 15f); lineTo(12f, 9f); lineTo(18f, 15f) })

    /** Line joining on: two lines meeting at a point, so they become one. */
    val joinOn = icon("join-on", {
        moveTo(3f, 17f); lineTo(12f, 9f); lineTo(21f, 16f)
    }, { circle(12f, 9f, 2.6f) })

    /** Line joining off: the same two lines with a gap between them. */
    val joinOff = icon("join-off", {
        moveTo(3f, 17f); lineTo(9f, 11.7f)
        moveTo(15f, 11.3f); lineTo(21f, 16f)
    })

    /** Smooth curves on: a smooth S curve. */
    val curvesOn = icon("curves-on", {
        moveTo(3f, 18f); curveTo(8f, 2f, 16f, 22f, 21f, 6f)
    })

    /** Smooth curves off: a line kept as drawn, in short straight pieces. */
    val curvesOff = icon("curves-off", {
        moveTo(3f, 18f); lineTo(6f, 10f); lineTo(9f, 8f); lineTo(12f, 12f); lineTo(15f, 16f); lineTo(18f, 13f); lineTo(21f, 6f)
    })

    /** Preset Straight: one straight piece between two points. */
    val presetStraight = icon("preset-straight", { moveTo(4f, 18f); lineTo(20f, 6f) }, { circle(4f, 18f, 2.2f); circle(20f, 6f, 2.2f) })

    /** Preset Snap: a line held to set angles, with its angle marked. */
    val presetSnap = icon("preset-snap", {
        moveTo(4f, 19f); lineTo(20f, 19f); moveTo(4f, 19f); lineTo(16f, 7f)
        moveTo(11f, 19f); curveTo(11f, 17f, 10.3f, 15.6f, 9f, 14f)
    })

    /** Preset Simplified: a line kept as a few straight pieces. */
    val presetSimplified = icon("preset-simplified", { moveTo(3f, 18f); lineTo(9f, 8f); lineTo(15f, 15f); lineTo(21f, 6f) })

    /** Line weight, thin, standard or thick: a level line of that thickness. */
    val weights: List<ImageVector> = listOf(1.4f, 2.8f, 5f).mapIndexed { i, w ->
        val b = ImageVector.Builder("weight-$i", 24.dp, 24.dp, 24f, 24f)
        b.path(stroke = SolidColor(Color.White), strokeLineWidth = w, strokeLineCap = StrokeCap.Round) { moveTo(4f, 12f); lineTo(20f, 12f) }
        b.path(stroke = SolidColor(Color.White), strokeLineWidth = 1.2f, strokeLineCap = StrokeCap.Round) {
            moveTo(4f, 20f); lineTo(20f, 20f); moveTo(4f, 4f); lineTo(20f, 4f)
        }
        b.build()
    }
}
