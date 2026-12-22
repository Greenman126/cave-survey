package cavesurvey.core.sketch

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SketchScaleTest {
    private fun near(a: Double, b: Double) = assertTrue(abs(a - b) < 1e-9 * maxOf(1.0, abs(b)), "$a should be $b")

    @Test
    fun metresGridIsEveryMetreWhenAMetreIsWideEnough() {
        // 40 px per metre, lines at least 10 px apart: every metre, strong every 10 m, fine lines fully on.
        val g = SketchScale.grid(40.0, 1.0, minPx = 10.0, fullPx = 40.0)
        near(g.minor, 1.0); near(g.major, 10.0)
        assertEquals(1f, g.minorAlpha)
        assertEquals("1 m", SketchScale.gridLabel(g, "metres"))
    }

    @Test
    fun zoomingOutStepsUpAPowerOfTenAndFadesTheFineLines() {
        val g = SketchScale.grid(5.0, 1.0, minPx = 10.0, fullPx = 40.0) // 1 m = 5 px: too close
        near(g.minor, 10.0); near(g.major, 100.0)
        assertEquals(1f, g.minorAlpha) // 50 px apart
        // Just past the threshold the fine lines are faint and the strong step is the one named.
        val faint = SketchScale.grid(1.1, 1.0, minPx = 10.0, fullPx = 40.0)
        near(faint.minor, 10.0)
        assertTrue(faint.minorAlpha < 0.05f)
        assertEquals("100 m", SketchScale.gridLabel(faint, "metres"))
    }

    @Test
    fun zoomedInGivesTenthsAndHundredths() {
        near(SketchScale.grid(200.0, 1.0, 10.0, 40.0).minor, 0.1)
        near(SketchScale.grid(2000.0, 1.0, 10.0, 40.0).minor, 0.01)
        assertEquals("10 cm", SketchScale.length(0.1, "metres"))
        assertEquals("5 mm", SketchScale.length(0.005, "metres"))
        assertEquals("2 km", SketchScale.length(2000.0, "metres"))
    }

    @Test
    fun feetSurveysGetAGridInFeet() {
        // 40 px per metre is 12.19 px per foot: every foot, strong every 10 ft.
        val g = SketchScale.grid(40.0, SketchScale.unitMetres("feet"), 10.0, 40.0)
        near(g.minor, 0.3048); near(g.major, 3.048)
        assertEquals("10 ft", SketchScale.gridLabel(g, "feet")) // fine lines still faint
        val closer = SketchScale.grid(200.0, SketchScale.unitMetres("feet"), 10.0, 40.0) // 61 px per foot
        assertEquals("1 ft", SketchScale.gridLabel(closer, "feet"))
        assertEquals("0.1 ft", SketchScale.length(0.03048, "feet"))
        assertEquals("1000 ft", SketchScale.length(304.8, "feet"))
    }

    @Test
    fun scaleBarIsARoundLengthInTheSurveysUnit() {
        val m = SketchScale.bar(40.0, "metres", 120.0) // 3 m wanted
        near(m.metres, 2.0); assertEquals("2 m", m.label)
        val ft = SketchScale.bar(40.0, "feet", 120.0) // 9.8 ft wanted
        near(ft.metres, 10 * 0.3048); assertEquals("10 ft", ft.label)
        val fine = SketchScale.bar(3000.0, "metres", 120.0) // 4 cm wanted
        assertEquals("5 cm", fine.label)
    }

    @Test
    fun distancesForMessagesUseTheSurveysUnit() {
        assertEquals("29.8 ft", SketchScale.distance(9.07, "feet"))
        assertEquals("9.07 m", SketchScale.distance(9.07, "metres"))
        assertEquals("6 cm", SketchScale.distance(0.06, "metres"))
        assertEquals("1 cm", SketchScale.distance(0.001, "metres"))
    }
}
