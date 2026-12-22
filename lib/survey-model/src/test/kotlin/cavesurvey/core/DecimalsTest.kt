package cavesurvey.core

import java.util.Locale
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class DecimalsTest {
    private fun java(v: Double, d: Int) = String.format(Locale.ROOT, "%.${d}f", v)

    private fun check(v: Double) {
        for (d in 0..8) assertEquals(java(v, d), Decimals.fixed(v, d), "value $v with $d places")
    }

    @Test
    fun sameAsStringFormatForAwkwardValues() {
        val awkward = listOf(0.0, -0.0, 1.0, -1.0, 0.5, 1.5, 2.5, -2.5, 0.125, 1.005, 2.675, 9.995, 99.995, 999.9995,
            0.0004, 0.00049, 0.00051, 1e-7, 1.234e-5, 5e-324, 1e7, 1.23456789e7, 1e15, 9.999999999999999e22,
            123456789.987654321, 0.1 + 0.2, 359.99995, -359.99995, 0.045, 0.055, 1e21, 4.35, 8.675, 1.0E-3)
        for (v in awkward) { check(v); check(-v) }
    }

    @Test
    fun sameAsStringFormatForRandomValues() {
        val r = Random(42)
        repeat(200_000) {
            val v = when (it % 8) {
                6 -> r.nextLong(-100_000_000, 100_000_000) / 1000.0
                7 -> r.nextLong(-1_000_000_000_000, 1_000_000_000_000) / Math.pow(10.0, r.nextInt(0, 10).toDouble())
                0 -> r.nextDouble(-1000.0, 1000.0)
                1 -> r.nextDouble(-1.0, 1.0)
                2 -> Math.round(r.nextDouble(-500.0, 500.0) * 1000) / 1000.0 + 0.0005   // exact half-way-looking values
                3 -> r.nextDouble() * Math.pow(10.0, r.nextInt(-12, 22).toDouble())
                4 -> Double.fromBits(r.nextLong()).let { d -> if (d.isFinite()) d else 1.0 }
                else -> r.nextInt(-100000, 100000) / 100.0
            }
            val d = r.nextInt(0, 9)
            assertEquals(java(v, d), Decimals.fixed(v, d), "value $v with $d places")
        }
    }

    @Test
    fun trimmedLikeTheShotLog() {
        assertEquals("4.312", Decimals.trimmed(4.312, 4))
        assertEquals("0", Decimals.trimmed(-0.00001, 4))
        assertEquals("12", Decimals.trimmed(12.00004, 4))
        assertEquals("-3.5", Decimals.trimmed(-3.5, 2))
    }
}

class FastDoubleTest {
    @Test
    fun sameAsToDoubleOrNull() {
        val fixed = listOf("", " ", "1", "-1", "+1", "1.", ".5", "1e5", "1E-5", "1e", "e5", "NaN", "-Infinity", "Infinity",
            "0x1p3", "1.0d", "1.0f", "1.0D", " 4.2 ", "4.2\\n", "1,5", "1..2", "--1", "0.000", "12.345", "1e400", "-0", "abc", "1 2")
        for (s in fixed) kotlin.test.assertEquals(s.toDoubleOrNull(), s.fastDoubleOrNull(), "'$s'")
        val r = kotlin.random.Random(5)
        val chars = "0123456789.-+eExXpPdDfFaNIinfty \\t"
        repeat(100_000) {
            val s = (0 until r.nextInt(0, 9)).map { chars[r.nextInt(chars.length)] }.joinToString("")
            kotlin.test.assertEquals(s.toDoubleOrNull(), s.fastDoubleOrNull(), "'$s'")
        }
    }
}
