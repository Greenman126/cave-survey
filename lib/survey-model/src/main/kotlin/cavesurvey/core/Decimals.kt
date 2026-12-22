package cavesurvey.core

import kotlin.math.abs

/**
 * Fast decimal formatting that gives exactly what `String.format(Locale.ROOT, "%.Nf", value)`
 * gives, without parsing a format string for every number. Java's `%.Nf` takes the digits of
 * `Double.toString(value)` and rounds them half up to N places (as its documentation says);
 * this does the same with plain character work, which is many times quicker. Used wherever the
 * libraries write lots of numbers: the shot log, sketch files, SVG, PDF and the text exports.
 */
object Decimals {
    /** [value] with exactly [decimals] places, as `"%.${decimals}f".format(Locale.ROOT, value)`. */
    fun fixed(value: Double, decimals: Int): String {
        require(decimals in 0..30) { "decimals out of range: $decimals" }
        if (value.isNaN()) return "NaN"
        if (value.isInfinite()) return if (value > 0) "Infinity" else "-Infinity"
        val negative = (1.0 / value) < 0 || value < 0   // keeps the sign of -0.0, as Formatter does
        // Quick path for a value that is exactly a whole number of 10^-decimals (as most numbers
        // the libraries write are, having been rounded already): its decimal digits are that
        // whole number's, so no rounding is needed. Only where neighbouring multiples of
        // 10^-decimals are far apart compared with the gap between doubles (the ulp check).
        if (decimals < POW10.size && Math.ulp(abs(value)) * POW10[decimals] < 0.01) {
            val p = POW10[decimals]
            val k = Math.round(abs(value) * p)
            if (k.toDouble() / p == abs(value)) return grid(k, decimals, negative)
        }
        val (intPart, fracPart) = plain(java.lang.Double.toString(abs(value)))
        val sb = StringBuilder(intPart.length + decimals + 2)
        if (negative) sb.append('-')
        if (fracPart.length <= decimals) {
            sb.append(intPart)
            if (decimals > 0) {
                sb.append('.').append(fracPart)
                repeat(decimals - fracPart.length) { sb.append('0') }
            }
            return sb.toString()
        }
        // Round half up on the decimal digits: look only at the first digit dropped.
        val digits = (intPart + fracPart.substring(0, decimals)).toCharArray()
        if (fracPart[decimals] >= '5') {
            var i = digits.size - 1
            while (i >= 0) {
                if (digits[i] == '9') { digits[i] = '0'; i-- } else { digits[i] = digits[i] + 1; break }
            }
            if (i < 0) sb.append('1')
        }
        val intLen = intPart.length
        sb.append(digits, 0, intLen)
        if (decimals > 0) sb.append('.').append(digits, intLen, decimals)
        return sb.toString()
    }

    /**
     * [value] with up to [decimals] places and no trailing zeros, and never "-0": the way the
     * shot log and sketch files write numbers.
     */
    fun trimmed(value: Double, decimals: Int): String {
        var s = fixed(value, decimals)
        if ('.' in s) s = s.trimEnd('0').trimEnd('.')
        return if (s == "-0") "0" else s
    }

    private val POW10 = doubleArrayOf(1.0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9)

    /** [k] / 10^[decimals] written with exactly [decimals] places. */
    private fun grid(k: Long, decimals: Int, negative: Boolean): String {
        val digits = k.toString().padStart(decimals + 1, '0')
        val sb = StringBuilder(digits.length + 2)
        if (negative) sb.append('-')
        sb.append(digits, 0, digits.length - decimals)
        if (decimals > 0) sb.append('.').append(digits, digits.length - decimals, digits.length)
        return sb.toString()
    }

    /** Splits a `Double.toString` result (no sign) into plain integer and fraction digits. */
    private fun plain(s: String): Pair<String, String> {
        val e = s.indexOf('E')
        if (e < 0) {
            val dot = s.indexOf('.')
            return if (dot < 0) s to "" else s.substring(0, dot) to s.substring(dot + 1)
        }
        val mantissa = s.substring(0, e)
        val exp = s.substring(e + 1).toInt()
        val dot = mantissa.indexOf('.')
        val digits = mantissa.replace(".", "")
        val point = (if (dot < 0) mantissa.length else dot) + exp   // where the decimal point falls in digits
        return when {
            point <= 0 -> "0" to ("0".repeat(-point) + digits)
            point >= digits.length -> (digits + "0".repeat(point - digits.length)) to ""
            else -> digits.substring(0, point) to digits.substring(point)
        }.let { (i, f) -> (i.trimStart('0').ifEmpty { "0" }) to f }
    }
}

/**
 * The same as Kotlin's `toDoubleOrNull()` (Java's number syntax, surrounding spaces allowed),
 * without the regular expression Kotlin runs on every string first. Reading a big survey or
 * sketch parses tens of thousands of numbers, and that check was most of the time.
 */
fun String.fastDoubleOrNull(): Double? =
    try { java.lang.Double.parseDouble(this) } catch (_: NumberFormatException) { null }
