package cavesurvey.core

import java.util.zip.CRC32

/**
 * One line of a readable record file: space-separated tokens, values written as
 * `key=value`, and a checksum at the end:
 *
 *     57 2026-12-21T14:03:12.345Z reading src=bric4-1234 idx=57 dist=4.312 az=231.4 inc=-12.6 crc=7f3a91c2
 *
 * The checksum is the CRC-32 of every byte before ` crc=`. A line whose checksum does not
 * match is damaged: readers skip it and report it, and read the rest of the file normally.
 *
 * Values are percent-encoded for the few characters that would break the layout
 * (space, `%`, `=`, tab, line breaks and other control characters). Everything else,
 * including accented letters, is written as UTF-8 so the file stays readable.
 */
object LineCodec {
    const val CRC_MARK = " crc="

    fun crcHex(bytes: ByteArray, length: Int = bytes.size): String {
        val crc = CRC32()
        crc.update(bytes, 0, length)
        return hex(crc.value, 8)
    }

    fun encodeValue(value: String): String {
        val sb = StringBuilder(value.length + 8)
        for (ch in value) {
            if (ch == ' ' || ch == '%' || ch == '=' || ch.code < 0x20 || ch.code == 0x7f) {
                for (b in ch.toString().toByteArray(Charsets.UTF_8)) {
                    val v = b.toInt() and 0xff
                    sb.append('%').append(UPPER_HEX[v shr 4]).append(UPPER_HEX[v and 0xf])
                }
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun decodeValue(text: String): String {
        if ('%' !in text) return text
        val out = java.io.ByteArrayOutputStream(text.length)
        var i = 0
        val bytes = text.toByteArray(Charsets.UTF_8)
        while (i < bytes.size) {
            val b = bytes[i]
            if (b == '%'.code.toByte() && i + 2 < bytes.size) {
                val hi = Character.digit(bytes[i + 1].toInt(), 16)
                val lo = Character.digit(bytes[i + 2].toInt(), 16)
                // Two hex digits exactly: "%-1" or "%+F" is damage, not an escape.
                if (hi < 0 || lo < 0) throw FormatException("bad escape %${String(bytes, i + 1, 2, Charsets.UTF_8)}")
                val v = hi * 16 + lo
                out.write(v)
                i += 3
            } else if (b == '%'.code.toByte()) {
                throw FormatException("truncated escape")
            } else {
                out.write(b.toInt())
                i++
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    /** Builds the full line, without the line break, with its checksum appended. */
    fun seal(body: String): String {
        val bytes = body.toByteArray(Charsets.UTF_8)
        return body + CRC_MARK + crcHex(bytes)
    }

    /**
     * Checks a line's checksum and returns its body (the text before ` crc=`), or null if
     * the line is damaged.
     */
    fun unseal(line: ByteArray): String? {
        val mark = CRC_MARK.toByteArray(Charsets.US_ASCII)
        val at = lastIndexOf(line, mark)
        if (at < 0) return null
        val given = String(line, at + mark.size, line.size - at - mark.size, Charsets.US_ASCII).trim()
        if (given.length != 8) return null
        if (crcHex(line, at) != given.lowercase()) return null
        return String(line, 0, at, Charsets.UTF_8)
    }

    private fun lastIndexOf(hay: ByteArray, needle: ByteArray): Int {
        var i = hay.size - needle.size
        while (i >= 0) {
            var ok = true
            for (j in needle.indices) if (hay[i + j] != needle[j]) { ok = false; break }
            if (ok) return i
            i--
        }
        return -1
    }

    /** Formats a number with up to [decimals] places and no trailing zeros. */
    fun num(value: Double, decimals: Int = 4): String {
        require(value.isFinite()) { "not a finite number: $value" }
        return Decimals.trimmed(value, decimals)
    }

    private val UPPER_HEX = "0123456789ABCDEF".toCharArray()
    private val LOWER_HEX = "0123456789abcdef".toCharArray()

    /** [value] as lowercase hex, zero-padded to [width] digits, as `"%0${width}x".format(value)`. */
    fun hex(value: Long, width: Int): String {
        val sb = CharArray(width)
        var v = value
        for (i in width - 1 downTo 0) { sb[i] = LOWER_HEX[(v and 0xf).toInt()]; v = v ushr 4 }
        return if (v == 0L) String(sb) else java.lang.Long.toHexString(value).padStart(width, '0')
    }
}

class FormatException(message: String) : Exception(message)
