package cavesurvey.core.sketch

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import cavesurvey.core.geom.P2
import cavesurvey.core.geom.Path2
import cavesurvey.core.geom.Seg

/**
 * The app's own sketch symbols, drawn for this app. The names and their meanings follow the
 * usual cave map symbols and Therion's names for them (the names are what sketch files store);
 * the shapes, sizes and line decorations are this app's.
 *
 * Point shapes are about 14 point units across (about 3 mm on paper), y down, centred on
 * the point. Line decorations are in line widths, x along the line, negative y on its left.
 */
object SymbolCatalog {
    private const val WHITE = 0xffffffff.toInt()
    private const val GREY = 0xffcccccc.toInt()
    private const val DARK_GREY = 0xff888888.toInt()
    private const val BLUE = 0xff6699ff.toInt()
    private const val PURPLE = 0xffa070d0.toInt()
    private const val GREEN = 0xff33cc33.toInt()
    /**
     * The detail line's ink: a plain off white (bone), clearly apart from the white walls on the
     * screen. On paper it prints black like the walls (see [SketchSvg.hex]).
     */
    const val DETAIL_INK = 0xffded3bb.toInt()

    fun all(): List<SketchSymbol> = points() + lines() + areas()

    /** Where the sand symbol's dots sit: an even scatter over a circle about 13 units across. */
    private val SAND_DOTS = listOf(
        -1.0 to -5.8, 2.6 to -5.0, -4.4 to -4.0, 0.8 to -3.2, 4.8 to -2.6, -2.4 to -1.8, -5.8 to -0.6,
        2.6 to -0.8, -0.4 to 0.2, 5.6 to 0.8, -3.6 to 1.6, 1.4 to 2.0, 3.8 to 3.0, -1.6 to 3.6, -5.0 to 3.2,
        0.4 to 5.6, 2.8 to 5.0, -3.0 to 5.4,
    )

    // ================================================================== building shapes

    /** A small path builder for the shapes below. */
    class Shape {
        private val segs = ArrayList<Seg>()

        fun move(x: Double, y: Double) { segs += Seg.MoveTo(P2(x, y)) }
        fun to(x: Double, y: Double) { segs += Seg.LineTo(P2(x, y)) }
        fun curve(x1: Double, y1: Double, x2: Double, y2: Double, x: Double, y: Double) { segs += Seg.CubicTo(P2(x1, y1), P2(x2, y2), P2(x, y)) }
        fun close() { segs += Seg.Close }

        fun line(x1: Double, y1: Double, x2: Double, y2: Double) { move(x1, y1); to(x2, y2) }

        /** A polyline through x, y pairs; closed when [closed]. */
        fun poly(vararg xy: Double, closed: Boolean = false) {
            move(xy[0], xy[1])
            var i = 2
            while (i + 1 < xy.size) { to(xy[i], xy[i + 1]); i += 2 }
            if (closed) close()
        }

        fun circle(x: Double, y: Double, r: Double) { segs += Path2.circle(x, y, r) }

        /** An ellipse, as a closed polygon of 16 sides turned [turnDeg] degrees. */
        fun ellipse(x: Double, y: Double, rx: Double, ry: Double, turnDeg: Double = 0.0) {
            val t = turnDeg * PI / 180
            for (k in 0..16) {
                val a = k * PI / 8
                val px = rx * cos(a); val py = ry * sin(a)
                val p = P2(x + px * cos(t) - py * sin(t), y + px * sin(t) + py * cos(t))
                if (k == 0) segs += Seg.MoveTo(p) else if (k < 16) segs += Seg.LineTo(p)
            }
            close()
        }

        /** A rectangle from (x0, y0) to (x1, y1). */
        fun rect(x0: Double, y0: Double, x1: Double, y1: Double) = poly(x0, y0, x1, y0, x1, y1, x0, y1, closed = true)

        /** An open arc of a circle from [fromDeg] to [toDeg], clockwise on the page (y down). */
        fun arc(x: Double, y: Double, r: Double, fromDeg: Double, toDeg: Double) {
            val n = maxOf(2, ((toDeg - fromDeg) / 15).toInt())
            for (k in 0..n) {
                val a = (fromDeg + (toDeg - fromDeg) * k / n) * PI / 180
                if (k == 0) move(x + r * cos(a), y + r * sin(a)) else to(x + r * cos(a), y + r * sin(a))
            }
        }

        /** A wavy line from x0 to x1 at height y, [waves] whole waves of height [amp]. */
        fun wave(x0: Double, x1: Double, y: Double, amp: Double, waves: Int) {
            move(x0, y)
            val step = (x1 - x0) / (2 * waves)
            var x = x0
            for (k in 0 until 2 * waves) {
                val a = if (k % 2 == 0) -amp else amp
                curve(x + step * 0.35, y + a, x + step * 0.65, y + a, x + step, y)
                x += step
            }
        }

        /** An arrowhead with its tip at (x, y), pointing along (dx, dy), [len] long. */
        fun arrowHead(x: Double, y: Double, dx: Double, dy: Double, len: Double) {
            val l = kotlin.math.hypot(dx, dy)
            val ux = dx / l; val uy = dy / l
            val bx = x - ux * len; val by = y - uy * len
            poly(bx - uy * len * 0.5, by + ux * len * 0.5, x, y, bx + uy * len * 0.5, by - ux * len * 0.5)
        }

        fun build() = Path2(segs.toList())
    }

    private fun shape(block: Shape.() -> Unit): Path2 = Shape().apply(block).build()

    // ================================================================== points

    private class P(
        val th: String, val name: String, val category: String, val group: String?,
        val section: String? = null, val search: String = "", val color: Int = WHITE,
        val orientable: Boolean = true, val text: Boolean = false, val value: Boolean = false,
        val outline: Shape.() -> Unit = {}, val solid: Shape.() -> Unit = {},
        val frame: Frame? = null, val numeric: Boolean = false, val retired: Boolean = false,
    ) {
        fun symbol() = PointSymbol(th, name, group, category, section, search, color, shape(outline), shape(solid), orientable, text, value,
            frame, numeric, retired)
    }

    private fun points(): List<PointSymbol> = listOf(
        // ---- built in: a plain label and a station mark
        P(SymbolLibrary.LABEL, "label", "text-marks", "label", search = "text label name note", text = true),
        P(SymbolLibrary.STATION, "station", "text-marks", "station", search = "station mark", orientable = false, text = true,
            outline = { poly(0.0, -4.5, 4.0, 2.5, -4.0, 2.5, closed = true) }, solid = { circle(0.0, 0.0, 0.8) }),

        // ---- passages and marks
        P("slope", "slope", "passages", "slope", outline = {
            poly(-4.0, -5.0, 0.0, -1.0, 4.0, -5.0); poly(-4.0, -1.0, 0.0, 3.0, 4.0, -1.0); line(0.0, -7.0, 0.0, 7.0)
        }),
        P("continuation", "continuation", "text-marks", "continuation", search = "lead continues unexplored", text = true, outline = {
            move(-3.5, -3.0); curve(-3.5, -7.5, 3.5, -7.5, 3.5, -3.5); curve(3.5, -0.5, 0.0, -0.5, 0.0, 2.5)
        }, solid = { circle(0.0, 5.5, 1.0) }),
        P("passage-height", "passage_height", "text-marks", null, search = "height ceiling", color = GREY, orientable = false, value = true, outline = {
            line(0.0, -6.5, 0.0, 6.5); arrowHead(0.0, -6.5, 0.0, -1.0, 3.0); arrowHead(0.0, 6.5, 0.0, 1.0, 3.0)
            line(-3.0, 0.0, 3.0, 0.0)
        }),
        P("u:pit-depth", "pit", "text-marks", null, search = "depth drop", color = GREY, orientable = false, value = true, outline = {
            line(-5.0, -6.0, 5.0, -6.0); line(0.0, -6.0, 0.0, 6.0); arrowHead(0.0, 6.0, 0.0, 1.0, 3.5)
        }),
        // A number in a circle (the ceiling's height) or a square (a ledge's drop), asked for when placed.
        P("u:ceiling-height", "ceiling_height", "text-marks", null, search = "ceiling height roof number circle",
            orientable = false, text = true, frame = Frame.CIRCLE, numeric = true),
        P("u:ledge-drop", "ledge_drop", "text-marks", null, search = "ledge drop step height number square",
            orientable = false, text = true, frame = Frame.SQUARE, numeric = true),
        P("u:caver", "caver", "text-marks", null, search = "person surveyor", color = 0xff777777.toInt(), orientable = false, outline = {
            line(0.0, -3.0, 0.0, 2.5); line(-3.5, -1.0, 3.5, -1.0); poly(-3.0, 7.0, 0.0, 2.5, 3.0, 7.0)
        }, solid = { circle(0.0, -5.2, 2.0) }),
        P("photo", "photo", "text-marks", null, search = "camera image picture media", text = true, outline = {
            rect(-6.0, -3.5, 6.0, 4.5); poly(-2.5, -3.5, -1.5, -5.5, 1.5, -5.5, 2.5, -3.5); circle(0.0, 0.5, 2.5)
        }),
        P("audio", "audio", "text-marks", null, search = "sound recording voice media", orientable = false, outline = {
            poly(-6.0, -2.0, -3.0, -2.0, 1.0, -5.5, 1.0, 5.5, -3.0, 2.0, -6.0, 2.0, closed = true)
            arc(1.0, 0.0, 3.5, -50.0, 50.0); arc(1.0, 0.0, 6.0, -50.0, 50.0)
        }),
        P("u:title-legend", "title_sheet_and_legend", "text-marks", null, search = "text title legend key", orientable = false, outline = {
            rect(-7.0, -5.0, 7.0, 5.0); line(-7.0, -1.5, 7.0, -1.5); line(-5.0, 1.0, 5.0, 1.0); line(-5.0, 3.0, 2.0, 3.0)
        }),
        P("anchor", "anchor", "other", "anchor", search = "bolt rigging", outline = {
            circle(0.0, 0.0, 3.0); line(0.0, 3.0, 0.0, 7.0); line(-2.5, 7.0, 2.5, 7.0)
        }, solid = { circle(0.0, 0.0, 1.0) }),
        P("air-draught", "air-draught", "other", "air-draught", search = "draft airflow breeze wind", outline = {
            line(0.0, 7.0, 0.0, -7.0); arrowHead(0.0, -7.0, 0.0, -1.0, 3.5)
            line(0.0, 2.0, -3.0, 4.5); line(0.0, 5.0, -3.0, 7.5); line(0.0, 2.0, 3.0, 4.5); line(0.0, 5.0, 3.0, 7.5)
        }),
        P("archeo-excavation", "archeo-excavation", "other", "archeo", orientable = false, outline = {
            rect(-6.0, -6.0, 6.0, 6.0); line(-6.0, 0.0, 6.0, 0.0); line(0.0, -6.0, 0.0, 6.0)
            line(-6.0, -6.0, 0.0, 0.0)
        }),

        // ---- speleothems: formations
        P("stalactite", "stalactite", "speleothems", "stalactite", "formations", orientable = false,
            outline = { line(-5.0, -6.0, 5.0, -6.0) }, solid = { poly(-3.0, -6.0, 3.0, -6.0, 0.0, 7.0, closed = true) }),
        P("stalactite:alternate", "stalactite_alternate", "speleothems", "stalactite", "formations", orientable = false, outline = {
            move(-3.5, -6.0); to(3.5, -6.0); curve(3.0, -1.0, 1.0, 3.0, 0.0, 7.0); curve(-1.0, 3.0, -3.0, -1.0, -3.5, -6.0)
        }),
        P("stalagmite", "stalagmite", "speleothems", "stalagmite", "formations", orientable = false,
            outline = { line(-5.0, 6.0, 5.0, 6.0) }, solid = { poly(-3.0, 6.0, 3.0, 6.0, 0.0, -7.0, closed = true) }),
        P("stalagmite:alternate", "stalagmite_alternate", "speleothems", "stalagmite", "formations", orientable = false, outline = {
            move(-4.0, 6.0); curve(-3.5, 1.0, -2.0, -6.0, 0.0, -6.0); curve(2.0, -6.0, 3.5, 1.0, 4.0, 6.0); close()
        }),
        P("column", "column", "speleothems", "pillar", "formations", solid = {
            poly(-4.0, -7.0, 4.0, -7.0, 1.0, 0.0, 4.0, 7.0, -4.0, 7.0, -1.0, 0.0, closed = true)
        }),
        P("soda-straw", "soda-straw", "speleothems", "stalactite", "formations", orientable = false, outline = {
            line(-5.0, -6.0, 5.0, -6.0); line(-1.0, -6.0, -1.0, 5.0); line(1.0, -6.0, 1.0, 5.0); circle(0.0, 6.0, 1.0)
        }),
        P("curtain", "draperies", "speleothems", "curtain", "formations", outline = {
            line(-6.5, -5.0, 6.5, -5.0); poly(-6.0, -5.0, -4.0, 5.0, -2.0, -2.0, 0.0, 6.0, 2.0, -2.0, 4.0, 5.0, 6.0, -5.0)
        }),
        P("helictite", "helictite", "speleothems", "helictite", "formations", outline = {
            line(-4.0, -6.0, 4.0, -6.0)
            move(0.0, -6.0); curve(4.0, -3.0, -4.0, -1.0, 0.0, 2.0); curve(3.0, 4.0, 1.0, 7.0, -2.0, 5.5)
        }),
        P("broken-formation", "broken_formation", "speleothems", "speleothem", "formations", outline = {
            poly(-3.5, 6.0, -2.0, -1.0, -0.5, 0.5, 0.5, -2.0, 1.5, 0.0, 2.0, -1.0, 3.5, 6.0, closed = true)
            line(-5.0, 6.0, 5.0, 6.0); line(-1.0, -6.0, 1.5, -3.5)
        }),
        P("subaqueous-helictites", "helictite,_subaqueous", "speleothems", "speleothem", "formations", color = BLUE, orientable = false, outline = {
            wave(-6.0, 6.0, -5.0, 1.0, 2)
            move(0.0, -2.0); curve(3.5, 0.0, -3.5, 2.0, 0.0, 4.0); curve(2.0, 5.0, 2.0, 6.5, 0.0, 7.0)
        }),

        // ---- speleothems: pool and mineral
        P("aragonite", "aragonite", "speleothems", "mineral", "mineral-pool", outline = {
            for (k in 0 until 6) {
                val a = k * PI / 3
                line(0.0, 0.0, 6.0 * cos(a), 6.0 * sin(a))
                line(4.5 * cos(a), 4.5 * sin(a), 4.5 * cos(a) + 1.5 * cos(a + 0.8), 4.5 * sin(a) + 1.5 * sin(a + 0.8))
            }
        }),
        P("anthodites", "anthodites", "speleothems", "mineral", "formations", outline = {
            for (x in listOf(-5.5, -3.0, 0.0, 3.0, 5.5)) line(0.0, 4.0, x, if (x == 0.0) -6.5 else -6.0 + kotlin.math.abs(x) * 0.4)
        }, solid = { circle(0.0, 4.5, 1.6) }),
        P("boxwork", "boxwork", "speleothems", "mineral", "mineral-pool", orientable = false, outline = {
            line(-6.0, -3.0, 6.0, -5.0); line(-6.0, 3.0, 6.0, 1.0); line(-3.0, -6.0, -2.0, 6.0); line(2.5, -6.0, 3.5, 6.0)
        }),
        P("calcite-crust", "calcite_crust", "speleothems", "mineral", "mineral-pool", orientable = false, outline = {
            poly(-6.0, 1.0, -3.0, -2.0, 0.0, 1.0, 3.0, -2.0, 6.0, 1.0); line(-6.0, 4.0, 6.0, 4.0)
        }),
        P("calcite-rafts", "calcite_rafts", "speleothems", "mineral", "mineral-pool", outline = {
            rect(-6.0, -4.0, -1.0, -2.5); rect(1.0, -1.0, 6.0, 0.5); rect(-4.0, 2.5, 1.0, 4.0)
        }),
        P("calcite-spar", "calcite_spar", "speleothems", "mineral", "mineral-pool", orientable = false, solid = {
            poly(-2.5, -6.0, 4.0, -3.0, 2.5, 6.0, -4.0, 3.0, closed = true)
        }),
        P("cave-pearl", "cave-pearl", "speleothems", "mineral", "mineral-pool", outline = { circle(0.0, 0.0, 3.5); circle(0.0, 0.0, 1.5) }),
        P("conulite", "conulite", "speleothems", "speleothem", "mineral-pool", orientable = false, outline = {
            poly(-5.0, 5.0, -1.5, -5.0, 1.5, -5.0, 5.0, 5.0); line(-6.0, 5.0, 6.0, 5.0); line(-1.5, -5.0, 1.5, -5.0)
        }, solid = { circle(0.0, 1.0, 1.2) }),
        P("folia", "folia", "speleothems", "aragonite", "mineral-pool", outline = {
            arc(0.0, 4.0, 6.0, 200.0, 340.0); arc(0.0, 7.0, 6.0, 200.0, 340.0); arc(0.0, 10.0, 6.0, 210.0, 330.0)
        }),
        P("frostwork", "frostwork", "speleothems", "aragonite", "mineral-pool", outline = {
            line(0.0, 6.0, 0.0, -6.0); line(0.0, -1.0, -4.0, -5.0); line(0.0, -1.0, 4.0, -5.0); line(0.0, 3.0, -5.0, -1.0); line(0.0, 3.0, 5.0, -1.0)
            line(-2.0, -3.0, -1.0, -6.0); line(2.0, -3.0, 1.0, -6.0)
        }),
        P("mammalaries-cave-clouds", "mammalaries_cave_clouds", "speleothems", "speleothem", "mineral-pool", outline = {
            move(-6.0, 3.0); curve(-8.0, -1.0, -4.0, -4.0, -2.5, -2.0); curve(-2.0, -6.0, 3.0, -6.0, 3.0, -2.0)
            curve(6.0, -4.0, 8.0, 1.0, 6.0, 3.0); close()
        }),
        P("moonmilk", "moonmilk", "speleothems", "speleothem", "mineral-pool", outline = {
            move(-6.0, 0.0); curve(-6.0, -5.0, -1.0, -6.0, 1.0, -4.0); curve(4.0, -6.0, 7.0, -2.0, 5.5, 1.0)
            curve(7.0, 5.0, 1.0, 6.5, -1.0, 4.5); curve(-4.0, 6.0, -7.0, 3.0, -6.0, 0.0); close()
        }, solid = { circle(-2.5, -1.0, 0.7); circle(1.5, -1.5, 0.7); circle(0.0, 2.0, 0.7); circle(3.5, 1.5, 0.7) }),
        P("pool-spar", "pool_spar", "speleothems", "mineral", "mineral-pool", outline = {
            wave(-6.0, 6.0, -5.0, 1.0, 2); poly(-3.0, 4.0, -1.0, -1.0, 1.0, 4.0, closed = true); poly(1.5, 5.0, 3.5, 0.0, 5.0, 5.0, closed = true)
        }),
        P("popcorn", "popcorn", "speleothems", "popcorn", "mineral-pool", outline = {
            line(-6.0, 4.0, 6.0, 4.0); circle(-4.0, 2.0, 1.8); circle(0.0, 1.0, 2.5); circle(4.0, 2.0, 1.8); circle(-1.5, -3.0, 1.5); circle(2.5, -3.0, 1.5)
        }),
        P("raft-cone", "raft_cone", "speleothems", "speleothem", "mineral-pool", outline = {
            poly(-5.0, 6.0, 0.0, -6.0, 5.0, 6.0, closed = true); line(-3.0, 2.0, 3.0, 2.0); line(-1.8, -1.0, 1.8, -1.0)
        }),
        P("rusticles", "rusticles", "speleothems", "speleothem", "mineral-pool", outline = {
            line(-6.0, -6.0, 6.0, -6.0); poly(-4.0, -6.0, -3.0, 0.0, -4.5, 4.0); poly(0.0, -6.0, 1.0, -1.0, 0.0, 6.0); poly(4.0, -6.0, 3.5, -1.0, 4.5, 2.5)
        }, solid = { circle(-4.5, 4.5, 1.0); circle(0.0, 6.0, 1.0); circle(4.5, 3.0, 1.0) }),

        // ---- speleothems: gypsum
        P("gypsum-chandelier", "gypsum_chandelier", "speleothems", "gypsum", "gypsum", outline = {
            line(0.0, -7.0, 0.0, 5.0); line(0.0, -3.0, -4.0, 1.0); line(0.0, -3.0, 4.0, 1.0); line(0.0, 1.0, -3.0, 6.0); line(0.0, 1.0, 3.0, 6.0)
            line(-4.0, 1.0, -5.0, 4.0); line(4.0, 1.0, 5.0, 4.0)
        }),
        P("gypsum-crystals", "gypsum_crystals", "speleothems", "mineral", "gypsum", orientable = false, outline = {
            poly(0.0, -6.0, 2.0, 0.0, 0.0, 6.0, -2.0, 0.0, closed = true); line(-6.0, -2.5, 6.0, 2.5); line(-6.0, 2.5, 6.0, -2.5)
        }),
        P("gypsum-dripholes", "gypsum_dripholes", "speleothems", "gypsum", "gypsum", orientable = false,
            outline = { circle(0.0, 0.0, 6.0) },
            solid = { circle(-2.5, -2.0, 1.2); circle(2.5, -1.5, 1.2); circle(0.0, 2.5, 1.2) }),
        P("gypsum-flower", "gypsum_flower", "speleothems", "gypsum", "gypsum", outline = {
            line(-5.0, 6.0, 5.0, 6.0)
            move(0.0, 6.0); curve(-1.0, 1.0, -6.0, 0.0, -5.0, -4.0)
            move(0.0, 6.0); curve(0.0, 0.0, -1.0, -4.0, 1.0, -6.0)
            move(0.0, 6.0); curve(1.0, 1.0, 6.0, 0.0, 5.0, -4.0)
        }),
        P("gypsum-hair", "gypsum_hair", "speleothems", "gypsum", "gypsum", outline = {
            line(-6.0, -6.0, 6.0, -6.0)
            for (x in listOf(-4.0, 0.0, 4.0)) { move(x, -6.0); curve(x + 2.0, -3.0, x - 2.0, 0.0, x, 3.0); curve(x + 1.5, 4.5, x + 1.0, 6.0, x, 7.0) }
        }),
        P("gypsum-needles", "gypsum_needles", "speleothems", "gypsum", "gypsum", outline = {
            line(-6.0, 6.0, 6.0, 6.0); for (x in listOf(-4.5, -1.5, 1.5, 4.5)) line(x, 6.0, x * 1.2, -6.0 + kotlin.math.abs(x) * 0.3)
        }),
        P("gypsum-rim-vent", "gypsum_rim_vent", "speleothems", "gypsum", "gypsum", orientable = false, outline = {
            circle(0.0, 0.0, 3.0)
            for (k in 0 until 8) { val a = k * PI / 4; line(3.0 * cos(a), 3.0 * sin(a), 6.0 * cos(a), 6.0 * sin(a)) }
        }),

        // ---- speleoclasts
        P("blocks", "blocks", "speleoclasts", "blocks", search = "breakdown rocks", outline = {
            poly(-7.0, 1.0, -4.0, -4.0, 0.0, -2.0, -1.0, 3.0, closed = true)
            poly(1.0, -5.0, 6.0, -6.0, 7.0, -1.0, 2.0, 0.0, closed = true)
            poly(1.0, 2.0, 6.0, 2.0, 5.0, 7.0, -1.0, 6.0, closed = true)
        }),
        P("angular-block", "breakdown:_square", "speleoclasts", "blocks", search = "breakdown rock", outline = {
            poly(-5.0, -4.0, 4.0, -5.5, 5.5, 4.0, -4.0, 5.0, closed = true)
        }),
        P("bedding-slab", "breakdown:_rectangle", "speleoclasts", "blocks", outline = {
            poly(-7.0, -2.0, 6.0, -4.0, 7.0, 2.0, -6.0, 4.0, closed = true)
        }),
        // No longer offered (taken out Dec 2026); kept so sketches that used it still draw it.
        P("boulder", "breakdown:_round", "speleoclasts", "blocks", search = "breakdown rock", retired = true, outline = {
            move(-6.0, 0.0); curve(-6.0, -4.5, -2.0, -6.5, 1.0, -6.0); curve(5.0, -5.5, 6.5, -2.0, 6.0, 1.5)
            curve(5.5, 5.0, 2.0, 6.5, -1.0, 6.0); curve(-4.5, 5.5, -6.0, 3.5, -6.0, 0.0); close()
        }),
        P("debris:small", "debris_small", "speleoclasts", "debris", search = "small breakdown scree", outline = {
            poly(-6.0, -3.0, -3.0, -5.0, -3.5, -1.5, closed = true); poly(1.0, -5.0, 4.5, -4.0, 2.0, -1.5, closed = true)
            poly(-4.0, 2.0, -1.0, 2.5, -3.0, 5.5, closed = true); poly(2.0, 2.0, 6.0, 3.0, 3.0, 5.0, closed = true)
        }),
        P("pebbles", "pebbles", "speleoclasts", "pebbles", search = "cobbles gravel", outline = {
            ellipse(-3.5, -3.0, 2.5, 1.6, 15.0); ellipse(3.0, -2.5, 2.0, 1.4, -20.0); ellipse(-2.0, 3.0, 2.2, 1.5, -10.0); ellipse(4.0, 3.5, 1.6, 1.2, 30.0)
        }),
        // Sand: a stipple of fine dots.
        P("sand", "sand", "speleoclasts", "sand", search = "sand dots stipple", orientable = false, solid = {
            for ((x, y) in SAND_DOTS) circle(x, y, 0.45)
        }),
        P("clay", "clay", "speleoclasts", "clay", orientable = false, outline = {
            line(-6.0, -3.0, -1.5, -3.0); line(1.5, -3.0, 6.0, -3.0); line(-3.5, 0.5, 1.0, 0.5); line(3.5, 0.5, 6.5, 0.5); line(-6.0, 4.0, -1.5, 4.0); line(1.5, 4.0, 6.0, 4.0)
        }),
        P("bedrock", "bedrock", "speleoclasts", "bedrock", orientable = false, outline = {
            rect(-6.0, -4.0, 6.0, 4.0); line(-6.0, 0.0, 6.0, 0.0); line(-1.0, -4.0, -1.0, 0.0); line(2.5, 0.0, 2.5, 4.0); line(-4.0, 0.0, -4.0, 4.0)
        }),
        P("mudcrack", "mudcrack", "speleoclasts", "mud", orientable = false, outline = {
            poly(-6.0, -2.0, -2.0, -1.0, 1.0, -5.0); poly(-2.0, -1.0, -1.0, 3.0, -5.0, 5.0); poly(-1.0, 3.0, 4.0, 2.0, 6.0, -3.0); poly(4.0, 2.0, 5.0, 6.0)
        }),
        P("sediment-cone", "sediment_cone", "speleoclasts", "sediment", orientable = false,
            outline = { poly(-6.0, 5.0, 0.0, -6.0, 6.0, 5.0) },
            solid = { circle(0.0, -1.5, 0.7); circle(-1.8, 2.0, 0.7); circle(1.8, 2.0, 0.7) }),
        P("corrosion-residue", "corrosion_residue", "speleoclasts", "geology", orientable = false, outline = {
            poly(-5.0, -4.0, -3.0, -5.0, -2.5, -3.0, closed = true); poly(2.0, -3.0, 4.5, -4.0, 4.0, -1.5, closed = true)
            poly(-3.0, 2.0, -1.0, 1.0, -0.5, 3.5, closed = true); poly(3.0, 3.0, 5.0, 2.5, 4.0, 5.0, closed = true)
        }, solid = { circle(0.0, -0.5, 0.6); circle(-5.0, 4.0, 0.6) }),

        // ---- hydrology
        P("water-flow", "water-flow", "hydrology", "water-flow", search = "flow current stream", color = BLUE, outline = {
            move(0.0, 7.0); curve(-2.5, 4.5, 2.5, 2.0, 0.0, -0.5); to(0.0, -7.0); arrowHead(0.0, -7.0, 0.0, -1.0, 3.5)
        }),

        // ---- geology
        P("anastomosis", "anastomosis", "geology", "passage", outline = {
            ellipse(-2.5, -1.5, 3.5, 2.2, 20.0); ellipse(2.0, 1.0, 3.5, 2.2, -25.0); ellipse(0.0, 3.0, 2.5, 1.5, 0.0)
        }),
        P("u:bedding-attitude", "bedding", "geology", "strata", color = GREY, orientable = false, value = true, outline = {
            line(-6.5, 0.0, 6.5, 0.0); line(0.0, 0.0, 0.0, 3.5)
        }),
        P("chert", "chert", "geology", "mineral", solid = { ellipse(0.0, 0.0, 6.0, 2.5, 0.0) }),

        // ---- biology
        P("bat-skeleton", "bat_skeleton", "biology", "organic", outline = {
            poly(-7.0, -1.0, -5.0, -4.0, -3.5, -1.5, -1.5, -3.0, 0.0, 0.0, 1.5, -3.0, 3.5, -1.5, 5.0, -4.0, 7.0, -1.0)
            poly(-7.0, -1.0, -4.5, 1.0, -2.0, 0.5, 0.0, 3.0, 2.0, 0.5, 4.5, 1.0, 7.0, -1.0)
        }, solid = { circle(0.0, -1.0, 1.0) }),
        P("bones", "bones", "biology", "bones", outline = {
            line(-4.5, -4.5, 4.5, 4.5); line(-4.5, 4.5, 4.5, -4.5)
            for ((x, y) in listOf(-5.0 to -5.0, 5.0 to 5.0, -5.0 to 5.0, 5.0 to -5.0)) circle(x, y, 1.3)
        }),
        P("guano", "guano", "biology", "guano", orientable = false, outline = {
            arc(0.0, 6.0, 6.0, 200.0, 340.0)
        }, solid = { circle(-2.0, -1.0, 1.0); circle(1.5, -2.0, 1.0); circle(0.0, -5.0, 1.0) }),
        P("invertebrate-fossils", "invertebrate_fossils", "biology", "organic", outline = {
            move(0.0, 0.0)
            var r = 0.6
            var a = 0.0
            while (r < 6.0) { a += PI / 6; r *= 1.12; to(r * cos(a), r * sin(a)) }
        }),
        P("leaf-litter-organic", "leaf_litter", "biology", "organic", outline = {
            move(-6.0, 4.0); curve(-4.0, -4.0, 3.0, -5.0, 6.0, -4.0); curve(4.0, 2.0, -1.0, 5.0, -6.0, 4.0); close()
            line(-6.0, 4.0, 3.0, -2.5)
        }),
        P("midden", "midden", "biology", "organic", outline = {
            arc(0.0, 7.0, 7.0, 200.0, 340.0); line(-7.0, 4.5, 7.0, 4.5)
        }, solid = { circle(-2.5, 1.5, 0.8); circle(1.0, 0.5, 0.8); circle(3.0, 2.5, 0.8) }),
        P("vegetation", "vegetation", "biology", "organic", color = GREEN, orientable = false, outline = {
            line(0.0, 7.0, 0.0, -5.0)
            move(0.0, 2.0); curve(-2.0, 0.0, -5.0, 0.0, -5.0, -3.0); curve(-3.0, -3.0, -1.0, -1.0, 0.0, 2.0)
            move(0.0, -1.0); curve(2.0, -3.0, 5.0, -3.0, 5.0, -6.0); curve(3.0, -6.0, 1.0, -4.0, 0.0, -1.0)
        }),
    ).map { it.symbol() }

    // ================================================================== lines

    private class L(
        val th: String, val name: String, val category: String, val group: String?,
        val section: String? = null, val search: String = "", val color: Int = WHITE,
        val base: Base = Base.Solid, val repeats: List<Repeat> = emptyList(), val arrow: Boolean = false, val fan: Fan? = null,
        val widthScale: Double = 1.0, val joins: Boolean = true, val mark: String? = null,
    ) {
        fun symbol() = LineSymbol(th, name, group, category, section, search, color, base, repeats, arrow, fan, straight = false, closed = false,
            widthScale = widthScale, joins = joins, mark = mark)
    }

    /** A bar standing across the line from [y0] to [y1], [w] wide. */
    private fun bar(y0: Double, y1: Double, w: Double = 1.0) = shape { rect(-w / 2, y0, w / 2, y1) }

    private fun lines(): List<LineSymbol> = listOf(
        // ---- passages
        L("wall", "wall", "passages", "wall", search = "passage boundary outline", mark = "w"),
        L("pit", "pit", "passages", "floor", repeats = listOf(Repeat(bar(0.0, -3.5), 4.5, 2.25, true))),
        L("chimney", "ceiling_ledge", "passages", "ceiling", base = Base.Dashed(4.0, 1.5),
            repeats = listOf(Repeat(bar(0.0, -2.0), 5.5, 2.0, true))),
        // Hachures longer in the middle, as slopes are usually drawn: twice the end length to start with.
        L("slope", "slope", "passages", "slope", base = Base.None,
            repeats = listOf(Repeat(bar(0.0, -5.0), 3.0, 1.5, true)), fan = Fan(2.0, 1.0, 10.0)),
        L("u:slope-fan", "slope_fan", "passages", "slope", base = Base.None,
            repeats = listOf(Repeat(bar(0.0, -5.0), 3.0, 1.5, true)), fan = Fan(3.0, 1.0, 10.0)),
        L("ceiling-meander", "ceiling_channel", "passages", "ceiling",
            base = Base.Rails(1.8, Base.Dashed(4.0, 2.0)),
            repeats = listOf(Repeat(shape { line(0.0, -1.8, 0.0, -3.8); line(0.0, 1.8, 0.0, 3.8) }, 6.0, 2.0, false))),
        L("floor-meander", "floor_channel", "passages", "floor", base = Base.Rails(2.0),
            repeats = listOf(Repeat(shape { line(0.0, -2.0, 0.0, 2.0) }, 6.0, 3.0, false))),
        L("crossbar-line", "crossbar_line", "passages", "floor",
            repeats = listOf(Repeat(bar(-3.0, 3.0), 5.0, 2.5, true))),
        L("crossbar-line-dashed", "dashed_crossbar_line", "passages", "ceiling", base = Base.Dashed(4.0, 2.0),
            repeats = listOf(Repeat(bar(-2.0, 2.0), 6.0, 2.0, true))),
        L("dripline", "dripline", "passages", "wall", base = Base.Dashed(4.0, 3.0),
            repeats = listOf(Repeat(shape { circle(0.0, 2.0, 0.7) }, 7.0, 5.5, true))),
        L("dashed", "dashed", "passages", "user", base = Base.Dashed(5.0, 3.5)),
        L("dotted", "dotted", "passages", "user", base = Base.Dotted(3.0)),
        L("u:line-with-arrow", "line_with_arrow", "passages", "user", color = BLUE, arrow = true),
        L("u:dashed-line-with-arrow", "dashed_line_with_arrow", "passages", "user", color = BLUE, base = Base.Dashed(5.0, 3.5), arrow = true),

        // ---- speleothems
        L("flowstone", "flowstone", "speleothems", "floor", "mineral-pool", base = Base.None,
            repeats = listOf(Repeat(shape { arc(1.75, 0.0, 1.75, 0.0, 180.0) }, 3.5, 0.0, false))),
        L("shelfstone", "shelfstone", "speleothems", "floor", "mineral-pool",
            repeats = listOf(Repeat(shape { arc(3.0, 0.0, 3.0, 180.0, 360.0) }, 6.0, 0.0, false))),
        L("dogtooth-spar", "dogtooth_spar", "speleothems", "floor", "mineral-pool", base = Base.None,
            repeats = listOf(Repeat(shape { poly(0.0, 0.0, 1.5, -3.0, 3.0, 0.0, 4.5, 3.0, 6.0, 0.0) }, 6.0, 0.0, false))),
        L("pool-fingers", "pool_fingers", "speleothems", "floor", "mineral-pool",
            repeats = listOf(Repeat(shape { line(0.0, 0.0, -0.8, -3.0) }, 2.5, 1.25, false))),
        L("gypsum-wall-crust", "gypsum_wall_crust", "speleothems", "wall", "gypsum",
            repeats = listOf(Repeat(shape { line(-1.2, -1.2, 1.2, -3.6); line(-1.2, -3.6, 1.2, -1.2) }, 5.0, 2.5, false))),

        // ---- speleoclasts
        L("talus", "talus", "speleoclasts", "floor", base = Base.None,
            repeats = listOf(Repeat(shape { poly(0.0, 0.0, 1.5, 3.0, 3.0, 0.0, closed = true) }, 4.5, 0.75, false))),

        // ---- hydrology
        L("water-flow", "water_flow", "hydrology", "water-flow", search = "flow current stream", color = BLUE,
            repeats = listOf(Repeat(shape { poly(-1.5, -2.0, 0.5, 0.0, -1.5, 2.0) }, 9.0, 6.0, false))),
        L("u:intermittent-dotted-arrow", "Intermittent_Dotted_Arrow", "hydrology", "user", search = "intermittent stream flow",
            color = BLUE, base = Base.Dashed(8.0, 7.0), arrow = true,
            repeats = listOf(Repeat(shape { circle(0.0, 0.0, 0.6) }, 15.0, 11.5, true))),

        // ---- geology
        L("joint", "joint", "geology", "joint", color = PURPLE,
            repeats = listOf(Repeat(shape { rect(-1.2, -1.2, 1.2, 1.2) }, 9.0, 4.5, true))),
        L("reverse-fault", "reverse_fault", "geology", "fault", color = PURPLE,
            repeats = listOf(Repeat(shape { rect(-1.5, 0.0, 1.5, -1.8) }, 9.0, 4.5, true))),
        L("thrust", "thrust_fault", "geology", "fault", color = PURPLE,
            repeats = listOf(Repeat(shape { poly(-2.0, 0.0, 0.0, -3.0, 2.0, 0.0, closed = true) }, 9.0, 4.5, true))),

        // ---- text and marks
        L("section", "section", "text-marks", null, search = "cross section cut", color = 0xbfcccccc.toInt(), base = Base.Dashed(3.0, 5.0)),
        // The detail line (saved as u:user, its name before): half as thick, off white, and
        // a new one doesn't join other detail lines unless the join button is turned on for it.
        L("u:user", "detail_line", "passages", "detail", search = "detail line freehand user custom", color = DETAIL_INK,
            widthScale = 0.5, joins = false, mark = "d"),
    ).map { it.symbol() }

    // ================================================================== areas

    private fun areas(): List<AreaSymbol> = listOf(
        AreaSymbol("water", "water", "water", "hydrology", null, "", 0x663366ff,
            AreaPattern(AreaPatternType.PARALLEL, 0.0, 0x993366ff.toInt(), 1.2, 8.0), closeHorizontal = true),
        AreaSymbol("sump", "sump", "water", "hydrology", null, "", 0x663366ff,
            AreaPattern(AreaPatternType.CROSSHATCH, 45.0, 0x993366ff.toInt(), 1.2, 9.0), closeHorizontal = true),
        AreaSymbol("clay", "clay", "clay", "speleoclasts", null, "", 0x66e0d5c0,
            AreaPattern(AreaPatternType.DASHES, 0.0, 0xaae0d5c0.toInt(), 1.2, 7.0, length = 5.0), closeHorizontal = false),
        AreaSymbol("bedrock", "bedrock", "bedrock", "speleoclasts", null, "", 0x66888888,
            AreaPattern(AreaPatternType.BRICKS, 0.0, 0xaa888888.toInt(), 1.2, 8.0, length = 16.0), closeHorizontal = false),
    )
}
