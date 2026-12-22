package cavesurvey.core.sketch

import cavesurvey.core.FormatException
import cavesurvey.core.geom.P2
import java.io.File
import java.nio.file.Files
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** Random and damaged sketches: everything reads back, nothing crashes, SVGs stay valid XML. */
class SketchFuzzTest {
    private val r = Random(99)
    private val texts = listOf("Sump 1", "a<b>&\"c'", "--> end", "tab\there", "two\nlines", "洞窟", "🦇", "\u0001\u0002ctl", "%41=x", "", " ")
    private val symbols = listOf("wall", "wall:pit", "contour", "rock-border", "slope", "water", "stalactite", "label", "no-such-symbol", "a b%=c")

    private fun node(p: P2, anchors: Boolean) = Node(p,
        if (r.nextBoolean()) P2(p.x + r.nextDouble(-1.0, 1.0), p.y + r.nextDouble(-1.0, 1.0)) else null,
        if (r.nextBoolean()) P2(p.x + r.nextDouble(-1.0, 1.0), p.y + r.nextDouble(-1.0, 1.0)) else null,
        if (anchors) listOf(LegAnchor(r.nextLong(1, 99), r.nextDouble(-0.5, 1.5), r.nextDouble(-3.0, 3.0), 1.0)) else emptyList())

    private fun item(id: Long): SketchItem {
        val ink = Ink(r.nextDouble(0.5, 6.0), listOf(1.0, 0.5, 0.25).random(r), if (r.nextBoolean()) r.nextInt() or (0xff shl 24) else null)
        var p = P2(r.nextDouble(-1e4, 1e4), r.nextDouble(-1e4, 1e4))
        val nodes = (0 until r.nextInt(3, 40)).map { p = P2(p.x + r.nextDouble(-2.0, 2.0), p.y + r.nextDouble(-2.0, 2.0)); node(p, r.nextBoolean()) }
        return when (r.nextInt(3)) {
            0 -> LineItem(id, symbols.random(r), ink, nodes, r.nextBoolean(), r.nextBoolean(), if (r.nextBoolean()) r.nextDouble(0.1, 2.0) else null, r.nextBoolean())
            1 -> AreaItem(id, symbols.random(r), ink, nodes, r.nextBoolean())
            else -> PointItem(id, symbols.random(r), ink, nodes[0], r.nextDouble(-720.0, 720.0), r.nextDouble(0.1, 5.0),
                if (r.nextBoolean()) texts.random(r) else null, r.nextBoolean(), if (r.nextBoolean()) r.nextDouble(-180.0, 180.0) else null)
        }
    }

    @Test
    fun itemsReadBackExactlyOnceRounded() {
        repeat(5_000) {
            val n = ItemCodec.normalize(item(r.nextLong(1, Long.MAX_VALUE / 2)))
            assertEquals(n, ItemCodec.decode(ItemCodec.encode(n)), "normalizing twice changed it")
        }
    }

    @Test
    fun damagedItemLinesAreRefusedCleanly() {
        val good = ItemCodec.encode(item(5))
        repeat(20_000) {
            val bad = buildString {
                append(good)
                val i = r.nextInt(length + 1)
                when (r.nextInt(4)) {
                    0 -> setLength(i)
                    1 -> insert(i, listOf("=", " ", ";", "@", "|", ",", ":", "%", "x", "NaN", "99999999999999999999").random(r))
                    2 -> if (i < length) deleteCharAt(i)
                    else -> if (i < length) setCharAt(i, (r.nextInt(32, 127)).toChar())
                }
            }
            try { ItemCodec.decode(bad) } catch (_: FormatException) {} catch (e: Throwable) { fail("'$bad': ${e::class.simpleName} ${e.message}", e) }
        }
    }

    private fun wellFormed(svg: String) {
        try {
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(svg.substringBefore(SketchSvg.END_MARK).byteInputStream())
        } catch (e: Exception) { fail("not valid XML: ${e.message}", e) }
    }

    @Test
    fun svgSnapshotsAreValidXmlAndReadBack() {
        val renderer = SketchRenderer()
        repeat(60) {
            val items = (1L..r.nextLong(0, 40)).map { ItemCodec.normalize(item(it)) }
            val line = SketchSvg.Centreline(listOf(P2(0.0, 0.0) to P2(1.0, 1.0)), emptyList(), listOf(texts.random(r) to P2(0.0, 0.0)))
            val svg = SketchSvg.write(SketchView.entries.random(r), items, renderer, r.nextLong(0, 1000), 999, line, title = texts.random(r))
            wellFormed(svg)
            val back = SketchSvg.read(svg)
            assertEquals(items, back.items)
        }
    }

    @Test
    fun damagedSvgIsRefusedCleanly() {
        val svg = SketchSvg.write(SketchView.PLAN, (1L..10).map { ItemCodec.normalize(item(it)) }, SketchRenderer(), 3, 11)
        repeat(3_000) {
            val bad = StringBuilder(svg).apply {
                val i = r.nextInt(length)
                when (r.nextInt(3)) { 0 -> setLength(i); 1 -> insert(i, "\"<>&=;"); else -> deleteCharAt(i) }
            }.toString()
            try { SketchSvg.read(bad) } catch (_: FormatException) {} catch (e: Throwable) { fail("${e::class.simpleName} ${e.message}", e) }
        }
    }

    @Test
    fun randomDrawingUndoRedoAndDamageAlwaysReopens() {
        repeat(30) { round ->
            val folder = Files.createTempDirectory("sketchfuzz").toFile()
            val s = SketchStore.open(folder, SketchView.PLAN)
            repeat(r.nextInt(1, 120)) {
                val ids = s.all.map { it.id }
                when (r.nextInt(8)) {
                    in 0..3 -> s.commit(listOf(SketchOp.Add(ItemCodec.normalize(item(s.newId())))))
                    4 -> if (ids.isNotEmpty()) s.commit(listOf(SketchOp.Remove(ids.random(r))))
                    5 -> if (ids.isNotEmpty()) s.commit(listOf(SketchOp.Replace(ItemCodec.normalize(item(ids.random(r))))))
                    6 -> s.undo()
                    else -> s.redo()
                }
                if (r.nextInt(30) == 0) s.snapshot(SketchRenderer())
            }
            val again = SketchStore.open(folder, SketchView.PLAN)
            assertEquals(s.all.toSet(), again.all.toSet(), "round $round")
            // Now damage the files and open once more: it must open, with what it can read.
            val log = again.logFile
            if (log.exists() && log.length() > 0) {
                val b = log.readBytes()
                val damaged = when (r.nextInt(3)) {
                    0 -> b.copyOf(r.nextInt(b.size))
                    1 -> b.copyOf().also { x -> repeat(3) { val i = r.nextInt(x.size); x[i] = (x[i] + 1).toByte() } }
                    else -> String(b, Charsets.UTF_8).replace("\n", "\r\n").toByteArray()
                }
                log.writeBytes(damaged)
            }
            if (again.svgFile.exists() && r.nextBoolean()) again.svgFile.writeText("<svg broken")
            assertNotNull(SketchStore.open(folder, SketchView.PLAN))
            assertNotNull(SketchStore.read(folder, SketchView.PLAN) ?: emptyList<SketchItem>())
        }
    }

    @Test
    fun windowsLineEndsInTheStrokeLogStillRead() {
        val folder = Files.createTempDirectory("sketchcrlf").toFile()
        val s = SketchStore.open(folder, SketchView.PLAN)
        repeat(5) { s.commit(listOf(SketchOp.Add(ItemCodec.normalize(item(s.newId()))))) }
        val want = s.all.toSet()
        s.logFile.writeText(s.logFile.readText().replace("\n", "\r\n"))
        val again = SketchStore.open(folder, SketchView.PLAN)
        assertEquals(want, again.all.toSet())
        assertTrue(again.warnings.isEmpty(), again.warnings.toString())
    }

    @Test
    fun awkwardStrokes() {
        val strokes = listOf(emptyList(), listOf(P2(1.0, 1.0)), List(50) { P2(2.0, 2.0) }, List(3) { P2(it * 1e-9, 0.0) },
            listOf(P2(0.0, 0.0), P2(Double.NaN, 1.0), P2(1.0, 1.0)), List(200) { P2(it * 1e12, (it % 2) * 1e12) },
            List(500) { P2(it * 0.01, if (it % 2 == 0) 0.0 else 0.01) }, List(5000) { P2(r.nextDouble(), r.nextDouble()) },
            listOf(P2(0.0, 0.0), P2(1.0, 0.0), P2(0.0, 0.0), P2(1.0, 0.0)))
        for (st in strokes) for (style in LineStyle.entries) for (closed in listOf(false, true)) {
            val nodes = StrokeFilter.apply(st, style, closed)
            nodes?.forEach { assertTrue(it.p.x.isFinite() && it.p.y.isFinite(), "$style made a point that isn't a number") }
            StrokeFilter.applyArea(st, style)?.forEach { assertTrue(it.p.x.isFinite() && it.p.y.isFinite()) }
        }
    }

    @Test
    fun randomPointEditsKeepLinesWhole() {
        repeat(2_000) {
            var it0: SketchItem = ItemCodec.normalize(item(1)).let { if (it is PointItem) LineItem(1, "wall", Ink(), listOf(it.at, Node(P2(it.at.p.x + 1, it.at.p.y)))) else it }
            repeat(30) {
                val n = LineEdit.nodes(it0).size
                val i = r.nextInt(n)
                it0 = when (r.nextInt(7)) {
                    0 -> LineEdit.move(it0, i, P2(r.nextDouble(-1.0, 1.0), r.nextDouble(-1.0, 1.0)), r.nextDouble(0.0, 3.0))
                    1 -> LineEdit.insertAfter(it0, i).first
                    2 -> if (LineEdit.canDelete(it0)) LineEdit.delete(it0, i) else it0
                    3 -> LineEdit.sharpen(it0, i)
                    4 -> LineEdit.smooth(it0, i)
                    5 -> LineEdit.nearestOnLine(it0, P2(r.nextDouble(-1e4, 1e4), r.nextDouble(-1e4, 1e4)))?.let { o -> LineEdit.insert(it0, o.seg, o.t).first } ?: it0
                    else -> if (it0 is LineItem && LineEdit.canSplit(it0, i)) LineEdit.split(it0 as LineItem, i).first() else it0
                }
                assertTrue(LineEdit.nodes(it0).size >= LineEdit.minPoints(it0), "an edit left too few points")
                ItemCodec.normalize(it0)
            }
        }
    }

    @Test
    fun damagedScrapListsAreReadAsFarAsTheyGo() {
        repeat(5_000) {
            val text = (0 until r.nextInt(0, 8)).joinToString("\n") {
                listOf("plan 1 name=Main", "plan 2 deleted", "profile 3 into=2", "plan -1", "plan 0 name=x", "plan 99999999999 name=y",
                    "nope 1", "plan 2 name=${texts.random(r)}", "plan 3 deleted into=99999999999999", "\r", "").random(r)
            }
            ScrapIndex.parse(text).text()
        }
    }
}
