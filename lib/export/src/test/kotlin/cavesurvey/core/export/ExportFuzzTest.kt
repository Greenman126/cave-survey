package cavesurvey.core.export

import cavesurvey.core.SurveyInfo
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.Ink
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.Node
import cavesurvey.core.sketch.PointItem
import cavesurvey.core.sketch.SketchItem
import cavesurvey.core.sketch.SketchSvg
import cavesurvey.core.sketch.SketchView
import java.io.IOException
import java.time.Duration
import java.time.LocalDate
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/** Sketch exports of odd names, odd text and odd sizes: valid files or a plain refusal, quickly. */
class ExportFuzzTest {
    private val r = Random(8)
    private val names = listOf("Pit -- lower", "a<b>&\"c'", "--> end", "tab\there", "洞窟", "🦇 bats", "\u0001ctl", "-", "x".repeat(300), "Ünïcödé")
    private val none = SketchSvg.Centreline(emptyList(), emptyList(), emptyList())

    private fun drawing(items: List<SketchItem>, line: SketchSvg.Centreline = none, ratio: Int = 200, view: SketchView = SketchView.PLAN) =
        SketchDrawing(view, items, line, ratio, if (ratio == 240) "feet" else "metres", facing = if (view == SketchView.PROJECTED) 45.0 else null)

    private fun wall(id: Long, from: P2, to: P2) = LineItem(id, "wall", Ink(), listOf(Node(from), Node(to)))

    private fun validXml(svg: String) = try {
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(svg.byteInputStream())
    } catch (e: Exception) { fail("not valid XML: ${e.message}\n${svg.take(600)}", e) }

    @Test
    fun svgExportsAreValidXmlWhateverTheNames() {
        for (n in names) {
            val info = SurveyInfo(n, LocalDate.parse("2026-12-21"), cave = names.random(r), sketcher = names.random(r))
            val items = listOf(wall(1, P2(0.0, 0.0), P2(5.0, 2.0)), PointItem(2, "label", Ink(), Node(P2(1.0, 1.0)), text = names.random(r)))
            val line = SketchSvg.Centreline(listOf(P2(0.0, 0.0) to P2(3.0, 0.0)), emptyList(), listOf(names.random(r) to P2(0.0, 0.0)))
            for (view in SketchView.entries) validXml(SketchSvgExport.write(drawing(items, line, view = view), info, "t"))
        }
    }

    @Test
    fun pdfExportsOfOddTextAndEmptyDrawings() {
        for (n in names) {
            val info = SurveyInfo(n, LocalDate.parse("2026-12-21"), team = names.random(r))
            val items = listOf(PointItem(2, "label", Ink(), Node(P2(1.0, 1.0)), text = n))
            for (d in listOf(drawing(items), drawing(emptyList()), drawing(items, ratio = 240))) {
                val pdf = String(SketchPdf.write(listOf(d), info, "t"), Charsets.ISO_8859_1)
                assertTrue(pdf.startsWith("%PDF") && pdf.trimEnd().endsWith("%%EOF"))
            }
            val sheet = String(cavesurvey.core.sheet.SurveySheet.write(cavesurvey.core.formats.ExportData(info, emptyList()), "t"), Charsets.ISO_8859_1)
            assertTrue(sheet.startsWith("%PDF"))
        }
    }

    @Test
    fun aBigRealCaveStillPrints() {
        // 3 km of passage over a kilometre square at 1:500.
        val items = (0 until 300).map { i -> wall(i + 1L, P2(i * 3.3, (i % 40) * 25.0), P2(i * 3.3 + 3.0, (i % 40) * 25.0 + 2.0)) }
        val pdf = SketchPdf.write(listOf(drawing(items, ratio = 500)), SurveyInfo("Big", LocalDate.parse("2026-12-21")), "t")
        assertTrue(pdf.size > 1000)
        validXml(SketchSvgExport.write(drawing(items, ratio = 500), SurveyInfo("Big", LocalDate.parse("2026-12-21")), "t"))
    }

    @Test
    fun aHugeDrawingIsRefusedOrPrintedQuicklyNeverHangs() {
        // A stroke drawn far off (or a survey with a mistyped leg) spreads the drawing over kilometres.
        for (far in listOf(2_000.0, 50_000.0, 1e7, 1e12)) {
            val items = listOf(wall(1, P2(0.0, 0.0), P2(1.0, 1.0)), wall(2, P2(far, far), P2(far + 1, far + 1)), wall(3, P2(0.0, far), P2(far, 0.0)))
            try {
                org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofSeconds(30)) {
                    SketchPdf.write(listOf(drawing(items)), SurveyInfo("Far", LocalDate.parse("2026-12-21")), "t")
                }
            } catch (e: IOException) {
                assertTrue(!e.message.isNullOrBlank())
            }
            try {
                org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofSeconds(30)) {
                    validXml(SketchSvgExport.write(drawing(items), SurveyInfo("Far", LocalDate.parse("2026-12-21")), "t"))
                }
            } catch (e: IOException) {
                assertTrue(!e.message.isNullOrBlank())
            }
        }
    }
}
