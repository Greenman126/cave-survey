package cavesurvey.core.export

import cavesurvey.core.store.RecordResult
import cavesurvey.core.ShotKind
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyLibrary
import cavesurvey.core.sketch.AreaItem
import cavesurvey.core.sketch.DrawingScale
import cavesurvey.core.sketch.Ink
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.Node
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.PointItem
import cavesurvey.core.sketch.SketchItem
import cavesurvey.core.sketch.SketchOp
import cavesurvey.core.sketch.SketchPlacement
import cavesurvey.core.sketch.SketchRenderer
import cavesurvey.core.sketch.ScrapIndex
import cavesurvey.core.sketch.SketchStore
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.sketch.anchorItem
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Sketch export: PDF pages and SVG at the drawing scale. The sample survey is long enough that
 * its plan needs several sheets; sample files are written to `sketch.samples` for a look.
 */
class SketchExportTest {
    private val out = File(System.getProperty("sketch.samples") ?: "build/sketch-samples")

    private val main = (0..16).map { "A$it" }

    private fun survey(unit: String): SurveyFolder {
        val library = SurveyLibrary(Files.createTempDirectory("sketch-export").toFile())
        val s = library.create(SurveyInfo("Upper Passage", LocalDate.of(2026, 12, 21), team = "Sam Ortiz, Lee Park",
            lengthUnit = unit, declination = 2.5, instrument = "BRIC4"))
        val k = if (unit == "feet") 1.0 else 0.3048
        fun leg(from: String, to: String, d: Double, az: Double, inc: Double) =
            assertTrue(s.record(ShotKind.SHOT, d * k, ((az % 360) + 360) % 360, inc, from = from, to = to) is RecordResult.Saved)
        fun splay(at: String, d: Double, az: Double, inc: Double) =
            assertTrue(s.record(ShotKind.SCAN, d * k, ((az % 360) + 360) % 360, inc, from = at, to = null) is RecordResult.Saved)
        val dirs = listOf(40.0, 80.0, 120.0, 150.0, 120.0, 95.0, 70.0, 60.0, 85.0, 110.0, 140.0, 165.0, 150.0, 120.0, 100.0, 80.0)
        for (i in 0 until 16) {
            leg(main[i], main[i + 1], 22.0 + (i % 4) * 4, dirs[i], if (i % 3 == 0) -8.0 else 4.0)
            splay(main[i], 6.0 + i % 3, dirs[i] - 90, 0.0)
            splay(main[i], 5.0 + i % 2, dirs[i] + 90, 0.0)
        }
        leg("A4", "B1", 18.0, 20.0, 10.0)
        leg("B1", "B2", 20.0, 350.0, 6.0)
        return s
    }

    /** Walls along the main passage and the side branch, a few boulders, a pool, a pit and a label. */
    private fun draw(s: SurveyFolder, view: SketchView) {
        val placed = SketchPlacement.place(view, s.info, s.shots, null,
            if (view == SketchView.PROJECTED) cavesurvey.core.sketch.ProjectedFacing.load(s.folder) else null)
        val at = placed.centreline.stations.toMap()
        val items = ArrayList<SketchItem>()
        val m = if (s.info.lengthUnit == "feet") 0.3048 else 1.0
        fun walls(chain: List<String>, w1: Double, w2: Double) {
            val pts = chain.map { at.getValue(it) }
            val left = ArrayList<Node>(); val right = ArrayList<Node>()
            for ((i, p) in pts.withIndex()) {
                val a = pts[maxOf(0, i - 1)]; val b = pts[minOf(pts.lastIndex, i + 1)]
                val d = (b - a).normalized()
                val n = if (view == SketchView.PLAN) P2(-d.y, d.x) else P2(0.0, 1.0)
                val wl = (w1 + 1.5 * sin(i * 1.3)) * m
                val wr = (w2 + 1.2 * cos(i * 0.9)) * m
                left += Node(p + n * wl); right += Node(p - n * wr)
            }
            items += LineItem(0, "wall", Ink(2.0), left)
            items += LineItem(0, "wall", Ink(2.0), right)
        }
        walls(main, 6.0, 5.0)
        walls(listOf("A4", "B1", "B2"), 3.0, 3.0)
        for (i in listOf(2, 6, 9, 13)) {
            val p = at.getValue(main[i]); val q = at.getValue(main[i + 1])
            items += PointItem(0, "boulder", Ink(2.0), Node((p + q) * 0.5 + P2(1.5 * m, 1.0 * m)))
        }
        val c = (at.getValue("A7") + at.getValue("A8")) * 0.5
        items += AreaItem(0, "water", Ink(2.0), listOf(P2(-3.0, -1.5), P2(3.0, -2.0), P2(3.5, 1.5), P2(-2.5, 2.0)).map { Node(c + it * m) })
        val pc = at.getValue("A11")
        items += LineItem(0, "pit", Ink(2.0), listOf(Node(pc + P2(-2.0 * m, 3.0 * m)), Node(pc + P2(2.0 * m, 3.0 * m))), closed = false)
        items += PointItem(0, "label", Ink(2.0), Node(at.getValue("A3") + P2(0.0, -12.0 * m)), text = "Mud Room")

        val store = SketchStore.open(s.folder, view)
        store.commit(items.map { SketchOp.Add(anchorItem(it.withId(store.newId()), placed.frames)) })
        store.snapshot(SketchRenderer(paperRatio = DrawingScale.load(s.folder, s.info.lengthUnit)), placed.centreline, s.info.name)
    }

    @Test
    fun aViewNeverDrawnOnExportsNothing() {
        val s = survey("feet")
        assertNull(SketchDrawing.load(s.folder, SketchView.PLAN, s.info, s.shots, null))
        assertTrue(SurveyExport.sketchFiles(ExportFormat.SKETCH_PDF, s.info, emptyList(), "test").isEmpty())
        // Reading for export creates nothing in the survey folder.
        assertTrue(!File(s.folder, SketchStore.DIR).exists())
    }

    @Test
    fun pdfPagesAreAtTheDrawingScaleAndSplitOnBoldGridLines() {
        val dir = File(out, "feet").apply { deleteRecursively(); mkdirs() }
        val s = survey("feet")
        draw(s, SketchView.PLAN)
        draw(s, SketchView.PROFILE)
        val plan = assertNotNull(SketchDrawing.load(s.folder, SketchView.PLAN, s.info, s.shots, null))
        val profile = assertNotNull(SketchDrawing.load(s.folder, SketchView.PROFILE, s.info, s.shots, null))
        assertNull(plan.note)
        assertEquals(240, plan.ratio)
        assertEquals("20 ft to 1 in (1:240)", plan.scaleLabel)

        // 20 ft is one inch, 72 points, of paper.
        assertEquals(72.0, SketchPdf.pointsPerMetre(240) * 20 * 0.3048, 1e-9)
        // The graph paper: 2 ft squares (a tenth of an inch), bold every 20 ft (an inch).
        assertEquals(2 * 0.3048, plan.fineSquare, 1e-9)
        assertEquals(20 * 0.3048, plan.boldSquare, 1e-9)

        val layout = SketchPdf.layout(plan)
        val t = layout.tiling
        assertTrue(t.sheets.size > 1, "the plan needs more than one sheet: ${t.sheets.size}")
        for (sh in t.sheets) {
            // Whole inches, starting on a bold line.
            assertEquals(0.0, frac(sh.area.width / plan.boldSquare), 1e-6)
            assertEquals(0.0, frac(sh.area.left / plan.boldSquare), 1e-6)
            assertEquals(0.0, frac(sh.area.top / plan.boldSquare), 1e-6)
        }
        // Every station is on some sheet.
        for ((name, p) in plan.centreline.stations) assertTrue(t.sheets.any { it.area.contains(p) }, "$name is on no sheet")
        // The drawing area fits on letter paper with its margins.
        val ptPerM = SketchPdf.pointsPerMetre(240)
        assertTrue(t.tileW * ptPerM <= layout.pageW - 72 + 1e-6 && t.tileH * ptPerM <= layout.pageH - 40 - 76 + 1e-6)

        val files = SurveyExport.writeAll(dir, listOf(ExportFormat.SKETCH_PDF, ExportFormat.SKETCH_SVG), s.info, s.shots, "test", listOf(plan, profile))
        assertEquals(listOf("Upper Passage 2026-12-21 sketches.pdf", "Upper Passage 2026-12-21 plan.svg", "Upper Passage 2026-12-21 profile.svg"),
            files.map { it.name })
        val pdf = String(files[0].readBytes(), Charsets.ISO_8859_1)
        assertTrue(pdf.startsWith("%PDF-1.4"))
        val pages = layout.pages + SketchPdf.layout(profile).pages
        assertTrue(pdf.contains("/Count $pages"), "expected $pages pages")
        assertTrue(pdf.contains("continues on sheet"))
        assertTrue(pdf.contains("Index to ${t.sheets.size} sheets"))
    }

    @Test
    fun svgIsInPaperMillimetresWithATrueScaleBar() {
        for (unit in listOf("feet", "metres")) {
            val s = survey(unit)
            draw(s, SketchView.PLAN)
            val plan = assertNotNull(SketchDrawing.load(s.folder, SketchView.PLAN, s.info, s.shots, null))
            val svg = SketchSvgExport.write(plan, s.info, "test")
            File(out, unit).apply { mkdirs() }.resolve("plan.svg").writeText(svg)
            val root = Regex("<svg\\b[^>]*>").find(svg)!!.value
            val w = Regex("width=\"([0-9.]+)mm\"").find(root)!!.groupValues[1].toDouble()
            val vb = Regex("viewBox=\"0 0 ([0-9.]+) ").find(root)!!.groupValues[1].toDouble()
            assertEquals(w, vb, 1e-9, "one unit is one millimetre")
            // The bar's outline: its width in millimetres must be its length at the drawing scale.
            val label = Regex("inkscape:label=\"Scale bar ([^\"]+)\"").find(svg)!!.groupValues[1]
            val barW = Regex("<g id=\"scale-bar\"[\\s\\S]*?<rect [^>]*width=\"([0-9.]+)\"[^>]*fill=\"none\"").find(svg)!!.groupValues[1].toDouble()
            val metres = if (unit == "feet") label.removeSuffix(" ft").toDouble() * 0.3048 else label.removeSuffix(" m").toDouble()
            assertEquals(metres * 1000 / plan.ratio, barW, 0.002, "$unit bar $label")
            for (l in listOf("Grid", "Splays", "Centreline", "Stations", "Sketch", "Title and scale")) {
                assertTrue(svg.contains("inkscape:groupmode=\"layer\" inkscape:label=\"$l\""), "layer $l")
            }
            assertTrue(svg.contains("inkscape:label=\"wall\""))
            assertTrue(svg.contains(">Mud Room</text>"))
            if (unit == "metres") assertTrue(svg.contains("1:200 · grid 20 cm, bold 2 m"), "metres scale line")
        }
    }

    /** Every scrap goes into the export: all together in the PDF, a layer each in the SVG. */
    @Test
    fun everyScrapIsExported() {
        val s = survey("feet")
        draw(s, SketchView.PLAN)
        val placed = SketchPlacement.place(SketchView.PLAN, s.info, s.shots, null)
        val at = placed.centreline.stations.toMap()
        // Scrap 2: a boulder and a wall by A14, numbered from 1 again as every scrap is.
        val two = SketchStore.open(s.folder, SketchView.PLAN, scrap = 2)
        val p = at.getValue("A14")
        two.commit(listOf(
            SketchOp.Add(anchorItem(PointItem(two.newId(), "boulder", Ink(2.0), Node(p + P2(1.0, 1.0))), placed.frames)),
            SketchOp.Add(anchorItem(LineItem(two.newId(), "wall", Ink(2.0), listOf(Node(p + P2(-3.0, 2.0)), Node(p + P2(3.0, 2.5)))), placed.frames)),
        ))
        // Scrap 3 was started and left empty: it is left out.
        SketchStore.open(s.folder, SketchView.PLAN, scrap = 3).let { it.commit(listOf(SketchOp.Add(LineItem(it.newId(), "wall", Ink(), listOf(Node(p), Node(p + P2(1.0, 0.0))))))); it.undo() }
        val one = SketchStore.read(s.folder, SketchView.PLAN, 1)!!
        val plan = assertNotNull(SketchDrawing.load(s.folder, SketchView.PLAN, s.info, s.shots, null))
        assertEquals(listOf(1, 2), plan.scraps.map { it.number })
        assertEquals(one.size + 2, plan.items.size)
        assertEquals(2, plan.scraps[1].items.size)
        val svg = SketchSvgExport.write(plan, s.info, "test")
        assertTrue(svg.contains("id=\"scrap-1\" inkscape:groupmode=\"layer\" inkscape:label=\"Scrap 1\""))
        assertTrue(svg.contains("id=\"scrap-2\" inkscape:groupmode=\"layer\" inkscape:label=\"Scrap 2\""))
        assertTrue(!svg.contains("Scrap 3"))
        // Scrap 2 sits inside the Sketch layer, before the title.
        assertTrue(svg.indexOf("inkscape:label=\"Sketch\"") < svg.indexOf("inkscape:label=\"Scrap 2\""))
        assertTrue(svg.indexOf("inkscape:label=\"Scrap 2\"") < svg.indexOf("inkscape:label=\"Title and scale\""))
        // A named scrap is a layer of that name; a deleted one is left out.
        ScrapIndex.EMPTY.withName(SketchView.PLAN, 2, "Crawl <east>").save(s.folder)
        val named = SketchSvgExport.write(assertNotNull(SketchDrawing.load(s.folder, SketchView.PLAN, s.info, s.shots, null)), s.info, "test")
        assertTrue(named.contains("id=\"scrap-2\" inkscape:groupmode=\"layer\" inkscape:label=\"Crawl &lt;east&gt;\""))
        ScrapIndex.load(s.folder).withDeleted(SketchView.PLAN, 2, true).save(s.folder)
        assertEquals(listOf(1), assertNotNull(SketchDrawing.load(s.folder, SketchView.PLAN, s.info, s.shots, null)).scraps.map { it.number })
        ScrapIndex.EMPTY.save(s.folder)
        // Ids stay unique though both scraps have an item 1.
        val ids = Regex("<g id=\"([^\"]+)\"").findAll(svg).map { it.groupValues[1] }.toList()
        assertEquals(ids.size, ids.toSet().size, "ids repeat")
        assertTrue("s1-item-1" in ids && "s2-item-1" in ids)
        // The PDF has scrap 2's boulder as well: same sheets drawn, more ink.
        val pdf = SketchPdf.write(listOf(plan), s.info, "test")
        val onlyOne = SketchDrawing(SketchView.PLAN, one, placed.centreline, plan.ratio, plan.lengthUnit)
        assertTrue(pdf.size > SketchPdf.write(listOf(onlyOne), s.info, "test").size)
    }

    @Test
    fun sketchTitlesNameTheCaveAndSketcher() {
        val s = survey("feet")
        draw(s, SketchView.PLAN)
        val info = s.info.copy(cave = "Spring Hollow Cave", sketcher = "Lee Park")
        val plan = assertNotNull(SketchDrawing.load(s.folder, SketchView.PLAN, info, s.shots, null))
        assertTrue(SketchSvgExport.write(plan, info, "test").contains("Cave: Spring Hollow Cave · Sketcher: Lee Park · 2026-12-21"))
        val pdf = String(SketchPdf.write(listOf(plan), info, "test"), Charsets.ISO_8859_1)
        assertTrue(pdf.contains("Cave: Spring Hollow Cave"), "sketch PDF title strip")
        assertTrue(pdf.contains("Sketcher: Lee Park"), "sketch PDF title strip")
        // A survey made before the app asked has neither, and the line starts at the date.
        val old = assertNotNull(SketchDrawing.load(s.folder, SketchView.PLAN, s.info, s.shots, null))
        assertTrue(SketchSvgExport.write(old, s.info, "test").contains(">2026-12-21 · Cave Survey test<"))
    }

    /** The projected profile is a third sketch view: its own scraps, drawn and exported facing its saved bearing. */
    @Test
    fun theProjectedProfileExportsFacingItsBearing() {
        val dir = File(out, "feet").apply { mkdirs() }
        val s = survey("feet")
        cavesurvey.core.sketch.ProjectedFacing.save(s.folder, 20.0)
        draw(s, SketchView.PROJECTED)
        assertEquals(listOf(1), SketchStore.scraps(s.folder, SketchView.PROJECTED))
        assertTrue(SketchStore.scraps(s.folder, SketchView.PROFILE).isEmpty(), "the extended profile is untouched")
        val proj = assertNotNull(SketchDrawing.load(s.folder, SketchView.PROJECTED, s.info, s.shots, null))
        assertNull(proj.note)
        assertEquals("Projected profile facing 020° (NNE)", proj.title)
        // Each station sits across the page by its bearing-020 projection, and up the page by its height.
        val layout = cavesurvey.core.plot.SimpleTraverse.layout(s.info, s.shots)
        for ((name, p) in proj.centreline.stations) {
            val at = layout.stations.getValue(name).at
            val across = at.x * cos(Math.toRadians(20.0)) - at.y * sin(Math.toRadians(20.0))
            assertEquals(across, p.x, 1e-6, name)
            assertEquals(-at.z, p.y, 1e-6, name)
        }
        val files = SurveyExport.writeAll(dir, listOf(ExportFormat.SKETCH_PDF, ExportFormat.SKETCH_SVG), s.info, s.shots, "test", listOf(proj))
        assertEquals(listOf("Upper Passage 2026-12-21 sketches.pdf", "Upper Passage 2026-12-21 projected profile.svg"), files.map { it.name })
        assertTrue(files[1].readText().contains("Upper Passage — Projected profile facing 020° (NNE)"))
        assertTrue(String(files[0].readBytes(), Charsets.ISO_8859_1).contains("Projected profile facing 020"))

        // Turning the bearing round moves every station a long way: exported as drawn, with a note.
        cavesurvey.core.sketch.ProjectedFacing.save(s.folder, 200.0)
        val turned = assertNotNull(SketchDrawing.load(s.folder, SketchView.PROJECTED, s.info, s.shots, null))
        assertTrue(turned.note!!.startsWith("The projected profile was exported as drawn"), turned.note)
    }

    @Test
    fun sheetsAreNamedLikeAMapGrid() {
        assertEquals(listOf("A", "B", "Z", "AA", "AB"), listOf(0, 1, 25, 26, 27).map { colName(it) })
        val box = cavesurvey.core.geom.Box(0.0, 0.0, 1.0, 1.0)
        assertTrue(crosses(P2(-1.0, 0.5), P2(2.0, 0.5), box))
        assertTrue(!crosses(P2(-1.0, 2.0), P2(2.0, 1.5), box))
        assertTrue(crosses(P2(0.5, 0.5), P2(0.5, 0.5), box))
    }

    private fun frac(v: Double) = abs(v - Math.round(v))
}
