package cavesurvey.core.sketch

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import cavesurvey.core.LineCodec
import cavesurvey.core.geom.P2

/** The detail line, line joining per symbol, the retired round breakdown, sand, and the numbered ceiling height and ledge drop. */
class SketchLineToolsTest {
    private val lib = SymbolLibrary.default
    private val r = SketchRenderer(lib, 240)

    private fun line(symbol: String) = LineItem(1, symbol, Ink(2.0), listOf(Node(P2(0.0, 0.0)), Node(P2(10.0, 0.0))))

    @Test
    fun theDetailLineIsHalfAsThickOffWhiteAndPrintsBlack() {
        val detail = lib.line("u:user")!!
        assertEquals("Detail line", detail.label)
        assertEquals("passages", detail.category)
        val wall = r.render(line("wall")).single() as Mark.Stroke
        val d = r.render(line("u:user")).single() as Mark.Stroke
        assertEquals(wall.width / 2, d.width, 1e-12)
        assertTrue(d.color != wall.color, "off white, not white")
        val rgb = d.color and 0xffffff
        val r = (rgb shr 16) and 0xff; val g = (rgb shr 8) and 0xff; val b = rgb and 0xff
        assertTrue(minOf(r, g, b) in 0xb0..0xe8, "clearly off white, not white")
        assertTrue(maxOf(r, g, b) - minOf(r, g, b) <= 0x30, "a pale near-grey, not a colour")
        assertTrue(r >= g && g >= b, "warm, like bone")
        assertEquals("#000000", SketchSvg.hex(d.color), "printed black on paper")
        assertEquals("d", detail.mark)
        assertEquals("w", lib.line("wall")!!.mark)
    }

    @Test
    fun detailLinesDoNotJoinUnlessTurnedOn() {
        val detail = lib.line("u:user")!!
        val wall = lib.line("wall")!!
        val t = Toolbar.DEFAULT
        assertFalse(t.joins(detail))
        assertTrue(t.joins(wall))
        val on = t.withJoins(detail, true).withJoins(wall, false)
        assertTrue(on.joins(detail))
        assertFalse(on.joins(wall))
        // Kept in the toolbar file.
        val back = Toolbar.decode(on.encode())
        assertTrue(back.joins(detail))
        assertFalse(back.joins(wall))
        // Turned back to its default, nothing is kept for it.
        assertEquals(emptyMap(), on.withJoins(detail, false).withJoins(wall, true).joins)
    }

    @Test
    fun theRoundBreakdownIsRetiredButOldSketchesStillDrawIt() {
        val boulder = lib.point("boulder")
        assertNotNull(boulder)
        assertTrue(boulder.retired)
        assertTrue(lib.search("breakdown").none { it.thName == "boulder" })
        assertTrue(lib.inCategory("speleoclasts").none { it.thName == "boulder" })
        assertTrue(lib.search("breakdown").any { it.thName == "angular-block" })
        // A boulder saved in a sketch draws its shape, not the unknown-symbol ring.
        val marks = r.render(PointItem(1, "boulder", Ink(2.0), Node(P2.ZERO)))
        assertEquals(1, marks.size)
        assertTrue((marks[0] as Mark.Stroke).path.segs.size > 3)
        assertTrue(Toolbar.DEFAULT.rows.flatten().none { it.thName == "boulder" })
    }

    @Test
    fun anOlderToolbarLosesTheBoulderAndGainsTheNumberedSymbols() {
        val old = "# cave-survey sketch toolbar v1\n" + listOf(
            "row slots=${LineCodec.encodeValue("line/wall,line/u:user")}",
            "row slots=${LineCodec.encodeValue("point/blocks,point/boulder,point/sand")}",
            "quick slots=${LineCodec.encodeValue("point/label")}",
        ).joinToString("") { LineCodec.seal(it) + "\n" }
        val t = Toolbar.decode(old)
        assertEquals(listOf("blocks", "sand", Toolbar.CEILING_HEIGHT, Toolbar.LEDGE_DROP), t.rows[1].map { it.thName })
        // Saved again, it is the new kind of file: taking them out keeps them out.
        val trimmed = t.withoutSlot(1, 3).withoutSlot(1, 2)
        assertEquals(listOf("blocks", "sand"), Toolbar.decode(trimmed.encode()).rows[1].map { it.thName })
    }

    @Test
    fun sandIsOnlyDots() {
        val sand = lib.point("sand")!!
        assertTrue(sand.outline.isEmpty)
        val marks = r.render(PointItem(1, "sand", Ink(2.0), Node(P2.ZERO)))
        val fill = marks.filterIsInstance<Mark.Fill>().single()
        val dots = fill.path.segs.count { it is cavesurvey.core.geom.Seg.MoveTo }
        assertTrue(dots >= 15, "$dots dots")
        val b = fill.path.bounds()!!
        // Each dot is tiny next to the whole patch.
        assertTrue(b.width > 10 * 0.45 * 2 * r.inkUnit, "$b")
    }

    @Test
    fun ceilingHeightAndLedgeDropDrawTheirNumberInsideACircleAndASquare() {
        for ((th, sides) in listOf(Toolbar.CEILING_HEIGHT to null, Toolbar.LEDGE_DROP to 4)) {
            val sym = lib.point(th)!!
            assertTrue(sym.hasText && sym.numeric && sym.frame != null, th)
            assertEquals("text-marks", sym.category)
            val at = P2(3.0, 4.0)
            val marks = r.render(PointItem(1, th, Ink(2.0), Node(at), text = "12"))
            val frame = marks.filterIsInstance<Mark.Stroke>().single()
            val text = marks.filterIsInstance<Mark.Text>().single()
            assertEquals("12", text.text)
            assertEquals(at, text.at, "the number sits in the middle")
            val b = frame.path.bounds()!!
            assertEquals(at.x, b.centerX, 1e-9)
            assertTrue(b.width > text.size * 1.2 && b.height > text.size, "$th frame $b holds the number ${text.size}")
            if (sides != null) assertEquals(sides + 1, frame.path.segs.size, "a square: move, three lines and close")
            // A longer number gets a bigger frame.
            val wide = r.render(PointItem(1, th, Ink(2.0), Node(at), text = "123.5")).filterIsInstance<Mark.Stroke>().single()
            assertTrue(wide.path.bounds()!!.width > b.width)
            // The SVG has the frame and the number.
            val svg = SketchSvg.write(SketchView.PLAN, listOf(PointItem(1, th, Ink(2.0), Node(at), text = "12")), r, 1, 2)
            assertTrue(svg.contains(">12</text>"), svg)
        }
        // A number with no text yet still shows its frame.
        assertNull(r.render(PointItem(1, Toolbar.CEILING_HEIGHT, Ink(2.0), Node(P2.ZERO))).firstOrNull { it is Mark.Text })
    }

    @Test
    fun aSmoothStrokeKeepsItsStartWhenTheHookReachIsShort() {
        // Pen points 10 units apart (the Smooth preset's spacing): 3 points straight down, then a long curve to the right.
        val pts = (0..3).map { P2(0.0, it * 0.1) } + (1..40).map { k -> P2(k * 0.1, 0.3 + 0.2 * kotlin.math.sin(k / 8.0)) }
        // With no limit, the start reads as a hook and goes.
        assertTrue(StrokeFilter.apply(pts, LineStyle.SMOOTH)!!.first().p.distance(pts.first()) > 0.2)
        // With the screen's few dp of reach, the line starts where the pen went down and ends where it lifted.
        val nodes = StrokeFilter.apply(pts, LineStyle.SMOOTH, hookReach = 0.03)!!
        assertEquals(pts.first(), nodes.first().p)
        assertEquals(pts.last(), nodes.last().p)
    }
}
