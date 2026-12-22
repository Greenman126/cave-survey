// Copied from docs/REUSE.md ("pdf: write a PDF") by ReuseGuideTest. Edit the guide, not this file.
@file:Suppress("UNUSED_VARIABLE", "UNUSED_PARAMETER", "unused", "UnusedImport")

package cavesurvey.core.reuse.examples.example9

import cavesurvey.core.geom.*
import cavesurvey.core.pdf.Pdf
import java.io.File

fun example(dir: java.io.File) {
    val pdf = Pdf()                                       // US Letter, in points, y down
    val page = pdf.page()
    page.text(72.0, 72.0, "Upper Passage", size = 18.0, font = Pdf.Font.BOLD)
    val wall = Path2(listOf(Seg.MoveTo(P2(72.0, 120.0)), Seg.CubicTo(P2(150.0, 100.0), P2(250.0, 200.0), P2(320.0, 140.0))))
    page.path(wall, stroke = Pdf.Colour(0.0, 0.0, 0.0), width = 1.0)
    File(dir, "test.pdf").writeBytes(pdf.bytes(title = "Test", producer = "my app"))
}
