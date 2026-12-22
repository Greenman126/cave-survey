package cavesurvey.core.survex

import java.io.IOException

/**
 * What Survex's cavern writes to a .3d file (format version 8), read back for the app:
 * station positions, the legs between them and the loop closure figures.
 *
 * Positions are in metres: x east, y north, z up, as in Survex. Adapted from Survex's img.c
 * (GPL-2.0-or-later).
 */
data class Img3d(
    val title: String,
    /** The coordinate system named with `*cs out`, if any. */
    val cs: String?,
    val separator: Char,
    val stations: List<Station>,
    val legs: List<Leg>,
    val errors: List<ErrorInfo>,
) {
    data class Point(val x: Double, val y: Double, val z: Double)

    data class Station(val label: String, val at: Point, val flags: Int) {
        val isSurface get() = flags and SFLAG_SURFACE != 0
        val isUnderground get() = flags and SFLAG_UNDERGROUND != 0
        val isEntrance get() = flags and SFLAG_ENTRANCE != 0
        val isFixed get() = flags and SFLAG_FIXED != 0
        val isAnonymous get() = flags and SFLAG_ANON != 0
    }

    /** One leg as cavern drew it, after loop adjustment. [survey] is the survey it is in. */
    data class Leg(val start: Point, val end: Point, val survey: String, val flags: Int) {
        val isSurface get() = flags and FLAG_SURFACE != 0
        val isDuplicate get() = flags and FLAG_DUPLICATE != 0
        val isSplay get() = flags and FLAG_SPLAY != 0
    }

    /**
     * Figures for one traverse in a loop, in the order cavern found them (the same order as
     * the .err file). [e], [h] and [v] are the misclosure divided by what the instruments'
     * expected errors would explain, overall, across and up and down.
     */
    data class ErrorInfo(val legs: Int, val length: Double, val e: Double, val h: Double, val v: Double)

    companion object {
        const val FLAG_SURFACE = 0x01
        const val FLAG_DUPLICATE = 0x02
        const val FLAG_SPLAY = 0x04
        const val SFLAG_SURFACE = 0x01
        const val SFLAG_UNDERGROUND = 0x02
        const val SFLAG_ENTRANCE = 0x04
        const val SFLAG_EXPORTED = 0x08
        const val SFLAG_FIXED = 0x10
        const val SFLAG_ANON = 0x20
        const val SFLAG_WALL = 0x40

        /** Reads a version 8 .3d file. Anything else, or a damaged file, throws [IOException]. */
        fun read(bytes: ByteArray): Img3d = Reader(bytes).read()
    }
}

private class Reader(private val b: ByteArray) {
    private var pos = 0

    private fun bad(why: String): Nothing = throw IOException("Survex .3d file: $why (at byte $pos)")

    private fun u8(): Int {
        if (pos >= b.size) bad("ended early")
        return b[pos++].toInt() and 0xff
    }

    private fun u16(): Int = u8() or (u8() shl 8)
    private fun s32(): Int = u8() or (u8() shl 8) or (u8() shl 16) or (u8() shl 24)

    private fun line(): ByteArray {
        val start = pos
        while (pos < b.size && b[pos] != '\n'.code.toByte()) pos++
        if (pos >= b.size) bad("header line not ended")
        val out = b.copyOfRange(start, pos)
        pos++
        return out
    }

    private fun coord() = Img3d.Point(s32() / 100.0, s32() / 100.0, s32() / 100.0)

    private var labelBytes = ByteArray(64)
    private var labelLen = 0

    private fun readLabel(common: Boolean) {
        var del: Int
        var add: Int
        if (common) {
            // A line whose label is the same as the last one's.
            return
        }
        val ch = u8()
        if (ch != 0) {
            del = ch shr 4
            add = ch and 0x0f
        } else {
            val d = u8()
            del = if (d != 0xff) d else s32()
            val a = u8()
            add = if (a != 0xff) a else s32()
        }
        if (del < 0 || add < 0 || del > labelLen) bad("damaged station label")
        // Check the label fits in the file before making room for it: a damaged length could
        // otherwise ask for gigabytes.
        if (add.toLong() > b.size - pos) bad("ended inside a label")
        labelLen -= del
        if (labelLen + add > labelBytes.size) labelBytes = labelBytes.copyOf(maxOf(labelBytes.size * 2, labelLen + add))
        System.arraycopy(b, pos, labelBytes, labelLen, add)
        pos += add
        labelLen += add
    }

    private fun currentLabel() = String(labelBytes, 0, labelLen, Charsets.UTF_8)

    fun read(): Img3d {
        val magic = "Survex 3D Image File\n".toByteArray(Charsets.US_ASCII)
        if (b.size < magic.size || !b.copyOfRange(0, magic.size).contentEquals(magic)) bad("not a Survex .3d file")
        pos = magic.size
        val version = String(line(), Charsets.US_ASCII)
        if (version != "v8") bad("format $version; only v8 is read")
        val titleField = line()
        val zero = titleField.indexOf(0)
        val title: String
        var cs: String? = null
        var separator = '.'
        if (zero < 0) {
            title = String(titleField, Charsets.UTF_8)
        } else {
            title = String(titleField, 0, zero, Charsets.UTF_8)
            val rest = titleField.copyOfRange(zero + 1, titleField.size)
            val z2 = rest.indexOf(0)
            val csBytes = if (z2 < 0) rest else rest.copyOfRange(0, z2)
            if (csBytes.isNotEmpty()) cs = String(csBytes, Charsets.UTF_8)
            if (z2 >= 0 && z2 + 1 < rest.size) separator = (rest[z2 + 1].toInt() and 0xff).toChar()
        }
        line() // datestamp
        u8() // file-wide flags (extended elevation)

        val stations = ArrayList<Img3d.Station>()
        val legs = ArrayList<Img3d.Leg>()
        val errors = ArrayList<Img3d.ErrorInfo>()
        var at: Img3d.Point? = null
        var style = -1 // unknown until the first style item; a 0 then means "normal", not the end
        while (true) {
            val opt = u8()
            when {
                opt shr 6 == 0 -> when {
                    opt <= 4 -> {
                        if (opt == 0 && style == 0) break // end of data
                        style = opt
                    }
                    opt == 0x0f -> at = coord() // move
                    opt == 0x10 -> {} // no date
                    opt == 0x11 -> u16()
                    opt == 0x12 -> { u16(); u8() }
                    opt == 0x13 -> { u16(); u16() }
                    opt == 0x1f -> errors += Img3d.ErrorInfo(s32(), s32() / 100.0, s32() / 100.0, s32() / 100.0, s32() / 100.0)
                    opt == 0x30 || opt == 0x31 -> { readLabel(false); repeat(4) { u16() } } // LRUD
                    opt == 0x32 || opt == 0x33 -> { readLabel(false); repeat(4) { s32() } }
                    else -> bad("unknown item 0x${opt.toString(16)}")
                }
                opt >= 0x80 -> {
                    readLabel(false)
                    stations += Img3d.Station(currentLabel(), coord(), opt and 0x7f)
                }
                opt shr 6 == 1 -> {
                    readLabel(opt and 0x20 != 0)
                    val end = coord()
                    val start = at ?: bad("a leg with no start")
                    legs += Img3d.Leg(start, end, currentLabel(), opt and 0x1f)
                    at = end
                }
                else -> bad("unknown item 0x${opt.toString(16)}")
            }
        }
        return Img3d(title, cs, separator, stations, legs, errors)
    }
}
