package cavesurvey.core.sketch

import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SymbolTest {
    private val lib = SymbolLibrary.default

    @Test
    fun everyBundledSymbolFileIsRead() {
        val index = SymbolLibrary::class.java.getResourceAsStream("/cavesurvey/symbols/index.txt")!!.bufferedReader().readLines()
        assertEquals(98, index.size)
        assertEquals(67 + 2, lib.points.size, "67 point files plus label and station")
        assertEquals(27, lib.lines.size)
        assertEquals(4, lib.areas.size)
        for (s in lib.all) assertTrue(s.name.isNotEmpty() && s.thName.isNotEmpty())
        for (slot in Toolbar.DEFAULT.rows.flatten() + Toolbar.DEFAULT.quick) {
            assertNotNull(lib.get(slot.kind, slot.thName), "default toolbar slot ${slot.key} has no symbol")
        }
    }

    @Test
    fun pitHasItsCarrierAndTick() {
        val pit = lib.line("pit")!!
        val se = pit.sketchEffect!!
        assertEquals(listOf(Carrier(0.0, 1.0)), se.carriers)
        assertTrue(!se.stamp.isEmpty)
        assertEquals(4.2, pit.legacyAdvance, 1e-9)
        val arrow = lib.line("u:line-with-arrow")!!.sketchEffect!!
        assertTrue(arrow.terminalEnd && !arrow.terminalStamp.isEmpty)
        assertEquals(6.0, arrow.terminalInset)
        assertEquals(Envelope(3.0, 1.0, 10.0), lib.line("u:slope-fan")!!.sketchEffect!!.envelope)
        assertEquals(AreaPatternType.BEDROCK, lib.area("bedrock")!!.pattern!!.type)
        assertTrue(lib.area("water")!!.closeHorizontal)
    }

    @Test
    fun pitTicksAreDrawnAlongTheLine() {
        val r = SketchRenderer(lib)
        val line = LineItem(1, "pit", Ink(2.0), listOf(Node(P2(0.0, 0.0)), Node(P2(10.0, 0.0))))
        val marks = r.render(line)
        // One carrier band plus one tick every 4.2 line widths (4.2 × 0.03 m).
        val ticks = marks.size - 1
        assertEquals((10.0 / (4.2 * 0.03)).toInt(), ticks, "ticks")
        assertTrue(marks.all { it is Mark.Fill })
        // Ticks stand on one side; reversing the line puts them on the other.
        val side = marks.drop(1).map { (it as Mark.Fill).path.bounds()!!.top }.average()
        val rev = r.render(line.copy(reversed = true)).drop(1).map { (it as Mark.Fill).path.bounds()!!.bottom }.average()
        assertTrue(side < 0 && rev > 0, "ticks on opposite sides: $side, $rev")
        // A thicker weight means bigger, fewer ticks.
        assertTrue(r.render(line.copy(ink = Ink(5.0))).size < marks.size)
    }

    @Test
    fun areaPatternsStayInsideTheOutline() {
        val r = SketchRenderer(lib)
        val sq = listOf(P2(0.0, 0.0), P2(4.0, 0.0), P2(4.0, 3.0), P2(0.0, 3.0)).map { Node(it) }
        for (sym in listOf("water", "clay", "bedrock", "sump")) {
            val marks = r.render(AreaItem(1, sym, Ink(), sq))
            val strokes = marks.filterIsInstance<Mark.Stroke>()
            assertTrue(strokes.size >= 2, "$sym has a pattern and a border")
            for (s in strokes) {
                val b = s.path.bounds()!!
                assertTrue(b.left >= -0.01 && b.right <= 4.01 && b.top >= -0.01 && b.bottom <= 3.01, "$sym pattern leaks: $b")
            }
        }
    }
}

class StrokeFilterTest {
    private val wobbly = (0..60).map { P2(it * 0.1, 0.02 * kotlin.math.sin(it * 0.7)) }

    @Test
    fun stylesShapeTheStroke() {
        assertEquals(2, StrokeFilter.apply(wobbly, LineStyle.STRAIGHT)!!.size)
        val snap = StrokeFilter.apply(listOf(P2(0.0, 0.0), P2(1.0, 0.1), P2(2.0, 0.21), P2(3.0, 0.3), P2(4.0, 0.42), P2(5.0, 0.5), P2(6.0, 0.6), P2(7.0, 0.7), P2(8.0, 0.83)), LineStyle.SNAP_90)!!
        assertEquals(snap.first().p.y, snap.last().p.y, 1e-9)
        val fine = StrokeFilter.apply(wobbly, LineStyle.FINE)!!
        assertEquals(wobbly.size - 2 * StrokeFilter.LINE_ENDS, fine.size)
        val smooth = StrokeFilter.apply(wobbly, LineStyle.SMOOTH)!!
        assertTrue(smooth.size < fine.size && smooth.drop(1).all { it.c1 != null && it.c2 != null }, "smooth gives curves")
        val simple = StrokeFilter.apply(wobbly, LineStyle.SIMPLIFIED)!!
        assertTrue(simple.size < fine.size)
        assertEquals(null, StrokeFilter.apply(listOf(P2(1.0, 1.0)), LineStyle.FINE))
    }

    @Test
    fun bezierFollowsACircle() {
        val pts = (0..80).map { val a = it / 80.0 * Math.PI; P2(5 * kotlin.math.cos(a), 5 * kotlin.math.sin(a)) }
        val nodes = StrokeFilter.bezier(pts)
        val path = nodesPath(nodes, false).flatten(0.001).single().points
        for (p in path) assertEquals(5.0, p.length, 0.1)
    }
}

class ItemCodecTest {
    @Test
    fun itemsReadBackExactly() {
        val a = listOf(LegAnchor(41, 0.25, -0.8, 0.7), LegAnchor(42, 1.1, 0.3, 0.3))
        val items = listOf(
            LineItem(7, "pit", Ink(2.0, 0.8, 0xff336699.toInt()), listOf(Node(P2(1.2345, -3.2), anchors = a),
                Node(P2(2.0, 1.0), P2(1.5, 0.0), P2(1.8, 0.9), a)), reversed = true, peak = 4.0),
            AreaItem(8, "water", Ink(1.0), (0..3).map { Node(P2(it.toDouble(), it * 2.0)) }, review = true),
            PointItem(9, "label", Ink(), Node(P2(0.5, 0.5)), 30.0, 1.5, "Big Room = 50% ünder", legAngle = 12.5),
        )
        for (i in items) {
            val n = ItemCodec.normalize(i)
            assertEquals(n, ItemCodec.decode(ItemCodec.encode(n)))
            assertEquals(n, ItemCodec.normalize(n))
        }
        assertEquals("Big Room = 50% ünder", (ItemCodec.normalize(items[2]) as PointItem).text)
    }
}

class SketchStoreTest {
    private fun folder(): File = Files.createTempDirectory("sketch").toFile()
    private fun line(id: Long, y: Double) = LineItem(id, "wall", Ink(), listOf(Node(P2(0.0, y)), Node(P2(3.0, y + 0.5))))

    @Test
    fun changesSurviveReopeningAndUndoIsJournaled() {
        val dir = folder()
        val s = SketchStore.open(dir, SketchView.PLAN)
        val a = line(s.newId(), 0.0)
        val b = line(s.newId(), 1.0)
        s.commit(listOf(SketchOp.Add(a)))
        s.commit(listOf(SketchOp.Add(b)))
        s.commit(listOf(SketchOp.Replace(b.copy(symbol = "pit"))))
        s.undo()                                  // pit back to wall
        s.commit(listOf(SketchOp.Remove(a.id)))
        s.undo()                                  // a back
        val r = SketchStore.open(dir, SketchView.PLAN)
        assertEquals(s.all.toSet(), r.all.toSet())
        assertEquals("wall", r.item(b.id)!!.symbol)
        assertTrue(r.warnings.isEmpty(), r.warnings.toString())
        assertTrue(r.newId() > b.id)
    }

    @Test
    fun snapshotsTrimTheLogAndADamagedSvgFallsBackToItsBackup() {
        val dir = folder()
        val s = SketchStore.open(dir, SketchView.PROFILE)
        val r = SketchRenderer()
        repeat(120) { i ->
            s.commit(listOf(SketchOp.Add(line(s.newId(), i * 0.1))))
            if (s.snapshotDue) s.snapshot(r)
        }
        assertEquals(120, SketchStore.open(dir, SketchView.PROFILE).all.size)
        val logLines = s.logFile.readLines().count { !it.startsWith("#") }
        assertTrue(logLines in 20..100, "log trimmed to two snapshots' worth: $logLines")
        // Cut the SVG short, as a failing storage chip might.
        s.svgFile.writeText(s.svgFile.readText().take(500))
        val reopened = SketchStore.open(dir, SketchView.PROFILE)
        assertEquals(120, reopened.all.size, "backup plus log gave everything back")
        assertTrue(reopened.warnings.any { "backup" in it })
    }

    @Test
    fun aLineCutShortAtTheEndOfTheLogIsIgnored() {
        val dir = folder()
        val s = SketchStore.open(dir, SketchView.PLAN)
        repeat(3) { s.commit(listOf(SketchOp.Add(line(s.newId(), it.toDouble())))) }
        val bytes = s.logFile.readBytes()
        s.logFile.writeBytes(bytes.copyOf(bytes.size - 7))
        val r = SketchStore.open(dir, SketchView.PLAN)
        assertEquals(2, r.all.size)
        assertTrue(r.warnings.isEmpty(), "a torn last line is expected after a crash")
    }

    @Test
    fun aStrokeDrawnAfterACutShortLineIsKept() {
        // A power cut in the middle of writing a line, then more drawing after the app starts again.
        val dir = folder()
        val s = SketchStore.open(dir, SketchView.PLAN)
        repeat(3) { s.commit(listOf(SketchOp.Add(line(s.newId(), it.toDouble())))) }
        val bytes = s.logFile.readBytes()
        s.logFile.writeBytes(bytes.copyOf(bytes.size - 7))
        val r = SketchStore.open(dir, SketchView.PLAN)
        val id = r.newId()
        r.commit(listOf(SketchOp.Add(line(id, 9.0))))
        val again = SketchStore.open(dir, SketchView.PLAN)
        assertEquals(3, again.all.size)
        assertNotNull(again.item(id), "the stroke drawn after the cut was glued to the broken line and lost")
    }

    @Test
    fun svgHoldsRealShapesAndTheAppsRecord() {
        val r = SketchRenderer()
        val pit = LineItem(1, "pit", Ink(2.0), listOf(Node(P2(0.0, 0.0)), Node(P2(5.0, 0.0))))
        val text = SketchSvg.write(SketchView.PLAN, listOf(pit), r, 9, 2, title = "Test")
        val group = text.substringAfter("id=\"item-1\"").substringBefore("</g>")
        assertTrue(Regex("<path ").findAll(group).count() > 10, "pit ticks written as shapes")
        assertTrue("stroke=\"#ffffff\"" !in text && "fill=\"#ffffff\"" !in text.substringAfter("<g"), "white ink written black")
        val back = SketchSvg.read(text)
        assertEquals(listOf(ItemCodec.normalize(pit)), back.items)
        assertEquals(9, back.seq)
    }
}

class RelayoutTest {
    /** A square loop A-B-C-D with legs known by shot ids 1..4. */
    private fun loop(dx: Double = 0.0): LegFrames {
        val a = P2(0.0, 0.0); val b = P2(10.0, 0.0); val c = P2(10.0 + dx, 10.0); val d = P2(0.0, 10.0)
        return LegFrames(listOf(LegFrame(1, a, b), LegFrame(2, b, c), LegFrame(3, c, d), LegFrame(4, d, a)))
    }

    private fun wall(legs: LegFrames): LineItem {
        val pts = (0..40).map { P2(-1.0 + it * 0.3, -1.0 + it * 0.05) }
        return anchorItem(LineItem(1, "wall", Ink(), pts.map { Node(it) }), legs) as LineItem
    }

    @Test
    fun noChangeMovesNothing() {
        val legs = loop()
        val item = ItemCodec.normalize(wall(legs))
        assertTrue(Relayout.compute(listOf(item), legs).isEmpty)
    }

    @Test
    fun strokesFollowTheirLegsWhenALoopCloses() {
        val before = loop()
        val item = ItemCodec.normalize(wall(before)) as LineItem
        val point = ItemCodec.normalize(anchorItem(PointItem(2, "stalactite", Ink(), Node(P2(10.5, 5.0)), angle = 10.0), before)) as PointItem
        // Survex moves C 0.4 m east: legs 2 and 3 change, leg 1 (A-B) does not.
        val after = loop(0.4)
        val res = Relayout.compute(listOf(item, point), after)
        assertEquals(2, res.changes.size)
        assertTrue(res.maxShift > 0.1 && res.needsPreview)
        val moved = res.changes.first { it.first.id == 1L }.second as LineItem
        // Points beside leg A-B, far from the corner, stay put.
        val i0 = item.nodes.indexOfFirst { it.p.x in 3.0..5.0 }
        assertEquals(item.nodes[i0].p.x, moved.nodes[i0].p.x, 0.01)
        assertEquals(item.nodes[i0].p.y, moved.nodes[i0].p.y, 0.01)
        // The symbol beside leg B-C moves east with it, and turns with it.
        val mp = res.changes.first { it.first.id == 2L }.second as PointItem
        assertEquals(10.7, mp.at.p.x, 0.05)
        assertTrue(abs(mp.angle - 10.0) > 0.5 && abs(mp.angle - 10.0) < 5)
        // Applying and undoing gives back the exact original.
        val dir = Files.createTempDirectory("relayout").toFile()
        val s = SketchStore.open(dir, SketchView.PLAN)
        s.commit(listOf(SketchOp.Add(item), SketchOp.Add(point)))
        s.commit(res.changes.map { SketchOp.Replace(it.second) })
        s.undo()
        assertEquals(setOf<SketchItem>(item, point), s.all.toSet())
        assertEquals(setOf<SketchItem>(item, point), SketchStore.open(dir, SketchView.PLAN).all.toSet())
    }

    @Test
    fun aStrokeWhoseLegIsDeletedIsKeptAndMarked() {
        val legs = loop()
        val item = ItemCodec.normalize(anchorItem(LineItem(1, "wall", Ink(), listOf(Node(P2(5.0, -1.0)), Node(P2(6.0, -1.0)))), legs)) as LineItem
        val without = LegFrames(legs.frames.filter { it.shot != 1L })
        val res = Relayout.compute(listOf(item), without)
        val moved = res.changes.single().second as LineItem
        assertTrue(moved.review)
        assertEquals(1, res.retied)
        assertEquals(item.nodes.map { it.p }, moved.nodes.map { it.p }, "kept where it was")
        assertTrue(moved.nodes.all { n -> n.anchors.none { it.shot == 1L } })
    }
}
