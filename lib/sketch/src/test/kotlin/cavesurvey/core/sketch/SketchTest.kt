package cavesurvey.core.sketch

import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import cavesurvey.core.geom.P2
import cavesurvey.core.geom.segmentDistance

class SymbolTest {
    private val lib = SymbolLibrary.default

    /** Every symbol name sketches were saved with before the app drew its own symbols. Each must still open. */
    private val savedNames = mapOf(
        SymbolKind.POINT to """air-draught anastomosis anchor angular-block anthodites aragonite archeo-excavation audio
            bat-skeleton u:bedding-attitude bedding-slab bedrock blocks bones boulder boxwork broken-formation calcite-crust
            calcite-rafts calcite-spar cave-pearl u:caver chert clay column continuation conulite corrosion-residue curtain
            debris:small folia frostwork guano gypsum-chandelier gypsum-crystals gypsum-dripholes gypsum-flower gypsum-hair
            gypsum-needles gypsum-rim-vent helictite invertebrate-fossils leaf-litter-organic mammalaries-cave-clouds midden
            moonmilk mudcrack passage-height pebbles photo u:pit-depth pool-spar popcorn raft-cone rusticles sand
            sediment-cone slope soda-straw stalactite stalactite:alternate stalagmite stalagmite:alternate
            subaqueous-helictites u:title-legend vegetation water-flow label station""",
        SymbolKind.LINE to """ceiling-meander chimney crossbar-line crossbar-line-dashed dashed u:dashed-line-with-arrow dogtooth-spar
            dotted dripline floor-meander flowstone gypsum-wall-crust u:intermittent-dotted-arrow joint u:line-with-arrow pit
            pool-fingers reverse-fault section shelfstone slope u:slope-fan talus thrust u:user wall water-flow""",
        SymbolKind.AREA to "bedrock clay sump water",
    ).mapValues { (_, v) -> v.split(Regex("\\s+")).filter { it.isNotEmpty() } }

    @Test
    fun everySavedSymbolNameStillHasASymbol() {
        for ((kind, names) in savedNames) for (n in names) assertNotNull(lib.get(kind, n), "${kind.word} $n")
        assertEquals(69 + 2, lib.points.size, "69 points (one retired) plus label and station")
        assertEquals(27, lib.lines.size)
        assertEquals(4, lib.areas.size)
        assertEquals(lib.all.size, lib.all.map { it.kind to it.thName }.toSet().size, "names are unique")
        for (s in lib.all) assertTrue(s.name.isNotEmpty() && s.thName.isNotEmpty() && SymbolLibrary.CATEGORIES.any { it.first == s.category }, s.thName)
        for (slot in Toolbar.DEFAULT.rows.flatten() + Toolbar.DEFAULT.quick) {
            assertNotNull(lib.get(slot.kind, slot.thName), "default toolbar slot ${slot.key} has no symbol")
        }
    }

    @Test
    fun pointShapesAreDrawnAndSmall() {
        for (p in lib.points) {
            if (p.thName == SymbolLibrary.LABEL) { assertTrue(p.isEmpty); continue }
            if (p.frame != null) continue
            assertTrue(!p.isEmpty, "${p.thName} has a shape")
            val b = listOfNotNull(p.outline.bounds(), p.solid.bounds()).reduce { x, y -> x.union(y) }
            assertTrue(b.left >= -9 && b.right <= 9 && b.top >= -9 && b.bottom <= 9, "${p.thName} is ${b}")
            assertTrue(b.width >= 2 || b.height >= 2, "${p.thName} is too small: $b")
        }
    }

    @Test
    fun pitTicksAreDrawnAlongTheLine() {
        val r = SketchRenderer(lib)
        val line = LineItem(1, "pit", Ink(2.0), listOf(Node(P2(0.0, 0.0)), Node(P2(10.0, 0.0))))
        val marks = r.render(line)
        val w = 2.0 * r.inkUnit
        assertTrue(marks.first() is Mark.Stroke, "the line itself")
        val ticks = marks.drop(1)
        assertTrue(ticks.all { it is Mark.Fill })
        assertEquals(((10.0 - 2.25 * w) / (4.5 * w)).toInt() + 1, ticks.size, "a tick every 4.5 line widths")
        // Ticks stand on the left of the drawing direction; reversing the line puts them on the other side.
        val side = ticks.map { (it as Mark.Fill).path.bounds()!!.top }.average()
        val rev = r.render(line.copy(reversed = true)).drop(1).map { (it as Mark.Fill).path.bounds()!!.bottom }.average()
        assertTrue(side < 0 && rev > 0, "ticks on opposite sides: $side, $rev")
        // A thicker weight means bigger, fewer ticks.
        assertTrue(r.render(line.copy(ink = Ink(5.0))).size < marks.size)
        // A line too short for one tick still shows one.
        assertEquals(2, r.render(line.copy(nodes = listOf(Node(P2(0.0, 0.0)), Node(P2(0.05, 0.0))))).size)
    }

    @Test
    fun arrowsPointWhereTheLineWasDrawn() {
        val r = SketchRenderer(lib)
        val line = LineItem(1, "u:line-with-arrow", Ink(2.0), listOf(Node(P2(0.0, 0.0)), Node(P2(5.0, 0.0))))
        val head = r.render(line).last() as Mark.Fill
        assertEquals(5.0, head.path.bounds()!!.right, 1e-9)
        val back = r.render(line.copy(reversed = true)).last() as Mark.Fill
        assertEquals(0.0, back.path.bounds()!!.left, 1e-9)
    }

    @Test
    fun aSlopeFanIsLongestInTheMiddle() {
        val r = SketchRenderer(lib)
        val line = LineItem(1, "u:slope-fan", Ink(2.0), listOf(Node(P2(0.0, 0.0)), Node(P2(4.0, 0.0))))
        val lengths = r.render(line).map { (it as Mark.Fill).path.bounds()!!.height }
        val ends = lengths.first()
        val middle = lengths.max()
        assertEquals(3.0, middle / ends, 0.15, "the default peak is 3 times the ends")
        val taller = r.render(line.copy(peak = 6.0)).maxOf { (it as Mark.Fill).path.bounds()!!.height }
        assertTrue(taller > middle * 1.8)
        assertEquals(Fan(3.0, 1.0, 10.0), lib.line("u:slope-fan")!!.fan)
    }

    @Test
    fun aSlopeHasLongerHachuresInTheMiddle() {
        val r = SketchRenderer(lib)
        val line = LineItem(1, "slope", Ink(2.0), listOf(Node(P2(0.0, 0.0)), Node(P2(4.0, 0.0))))
        val lengths = r.render(line).map { (it as Mark.Fill).path.bounds()!!.height }
        assertTrue(lengths.size >= 5)
        val middle = lengths.max()
        assertEquals(2.0, middle / lengths.first(), 0.15, "twice the end length in the middle")
        assertEquals(2.0, middle / lengths.last(), 0.15)
        // Rising to the middle and falling again, not all the same.
        val top = lengths.indexOf(middle)
        assertTrue(top in 1 until lengths.size - 1)
        assertTrue(lengths.subList(0, top + 1).zipWithNext().all { (a, b) -> b >= a - 1e-9 })
        assertTrue(lengths.subList(top, lengths.size).zipWithNext().all { (a, b) -> b <= a + 1e-9 })
        // A slope saved before keeps opening, and can be made longer or shorter like a fan.
        val longer = r.render(line.copy(peak = 4.0)).maxOf { (it as Mark.Fill).path.bounds()!!.height }
        assertTrue(longer > middle * 1.5)
        assertEquals(Fan(2.0, 1.0, 10.0), lib.line("slope")!!.fan)
    }

    @Test
    fun meandersHaveTwoRails() {
        val r = SketchRenderer(lib)
        val line = LineItem(1, "floor-meander", Ink(2.0), listOf(Node(P2(0.0, 0.0)), Node(P2(5.0, 0.0))))
        val rails = r.render(line).filterIsInstance<Mark.Stroke>().filter { it.path.bounds()!!.width > 4.0 }
        assertEquals(2, rails.size)
        val w = 2.0 * r.inkUnit
        assertEquals(setOf(-2.0 * w, 2.0 * w), rails.map { it.path.bounds()!!.top }.map { Math.round(it / w * 10) / 10.0 * w }.toSet())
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
        assertTrue(lib.area("water")!!.closeHorizontal)
        assertEquals(AreaPatternType.BRICKS, lib.area("bedrock")!!.pattern!!.type)
        // A ring-shaped area leaves its hole empty.
        val hole = listOf(P2(1.5, 1.0), P2(2.5, 1.0), P2(2.5, 2.0), P2(1.5, 2.0))
        val rings = listOf(sq.map { it.p }, hole)
        val pattern = r.hatch(rings, lib.area("water")!!.pattern!!, 0xff0000ff.toInt()).single() as Mark.Stroke
        for (c in pattern.path.flatten()) {
            val mid = (c.points.first() + c.points.last()) * 0.5
            assertTrue(!(mid.x > 1.55 && mid.x < 2.45 && mid.y > 1.05 && mid.y < 1.95), "a pattern line inside the hole: $c")
        }
    }

    @Test
    fun unknownSymbolsAreStillDrawn() {
        val r = SketchRenderer(lib)
        assertEquals(1, r.render(PointItem(1, "not-a-symbol", Ink(), Node(P2.ZERO))).size)
        assertEquals(1, r.render(LineItem(1, "not-a-line", Ink(), listOf(Node(P2.ZERO), Node(P2(1.0, 0.0))))).size)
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
        assertEquals(wobbly.size, fine.size, "a stroke with no hook keeps every point")
        val smooth = StrokeFilter.apply(wobbly, LineStyle.SMOOTH)!!
        assertTrue(smooth.size < fine.size && smooth.drop(1).all { it.c1 != null && it.c2 != null }, "smooth gives curves")
        val simple = StrokeFilter.apply(wobbly, LineStyle.SIMPLIFIED)!!
        assertTrue(simple.size < fine.size)
        assertEquals(null, StrokeFilter.apply(listOf(P2(1.0, 1.0)), LineStyle.FINE))
    }

    @Test
    fun smoothFollowsACircle() {
        val pts = (0..80).map { val a = it / 80.0 * Math.PI; P2(5 * kotlin.math.cos(a), 5 * kotlin.math.sin(a)) }
        val nodes = StrokeFilter.smooth(pts)
        assertTrue(nodes.size in 2..12, "a half circle needs few curves: ${nodes.size}")
        val path = nodesPath(nodes, false).flatten(0.001).single().points
        for (p in path) assertEquals(5.0, p.length, StrokeFilter.SMOOTH_TOLERANCE_M * 2)
        assertEquals(pts.first(), nodes.first().p)
        assertEquals(pts.last(), nodes.last().p)
    }

    @Test
    fun smoothKeepsCornersSharp() {
        // An L: 3 m east, then 3 m south, sampled every 5 cm.
        val pts = (0..60).map { P2(it * 0.05, 0.0) } + (1..60).map { P2(3.0, it * 0.05) }
        val nodes = StrokeFilter.smooth(pts)
        assertTrue(nodes.any { it.p.distance(P2(3.0, 0.0)) < 0.06 }, "the corner is a node")
        val path = nodesPath(nodes, false).flatten(0.001).single().points
        for (p in path) assertTrue(minOf(kotlin.math.abs(p.y), kotlin.math.abs(p.x - 3.0)) < 0.1, "stays on the L: $p")
        assertEquals(listOf(0, 60, 120), StrokeFilter.corners(pts))
    }

    @Test
    fun aHookAtEitherEndIsDropped() {
        val straight = (0..30).map { P2(it * 0.1, 0.0) }
        // The pen flicks back and down as it lifts, and lands with a small sideways tick.
        val hooked = listOf(P2(0.0, 0.1)) + straight + listOf(P2(2.95, 0.1), P2(2.9, 0.18))
        val fine = StrokeFilter.apply(hooked, LineStyle.FINE)!!
        assertEquals(straight.map { Node(it) }, fine)
        val gentle = (0..30).map { P2(it * 0.1, 0.002 * it * it) }
        assertEquals(gentle.size, StrokeFilter.apply(gentle, LineStyle.FINE)!!.size, "a curving line is not a hook")
    }

    @Test
    fun simplifyStaysWithinItsTolerance() {
        val pts = (0..200).map { P2(it * 0.02, 0.3 * kotlin.math.sin(it * 0.05)) }
        val kept = StrokeFilter.simplify(pts, 0.05)
        assertTrue(kept.size < 30)
        for (p in pts) {
            val d = kept.zipWithNext().minOf { (a, b) -> segmentDistance(p, a, b).first }
            assertTrue(d <= 0.05 + 1e-9, "$p strays $d")
        }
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
