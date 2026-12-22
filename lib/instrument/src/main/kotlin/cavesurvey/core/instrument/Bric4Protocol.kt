package cavesurvey.core.instrument

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDateTime
import java.util.Locale

/**
 * The BRIC4's Bluetooth Low Energy interface, written from the wire format in
 * docs/INSTRUMENTS.md ("The BRIC4 protocol"). Every number on the wire is little-endian.
 *
 * A measurement comes as three notifications from the measurement service (58d0):
 * the primary packet (58d1), the metadata packet (58d2) and the error packet (58d3).
 * Commands are ASCII words written to 58e1. Writing a clock time to 58d4 asks the BRIC4 to
 * send again every measurement in its memory taken after that time.
 */
object Bric4 {
    val MEAS_SERVICE = bleUuid(0x58d0)
    val PRIMARY = bleUuid(0x58d1)
    val METADATA = bleUuid(0x58d2)
    val ERRORS = bleUuid(0x58d3)
    val LAST_TIME = bleUuid(0x58d4)
    val CTRL_SERVICE = bleUuid(0x58e0)
    val CTRL = bleUuid(0x58e1)

    /** BRIC4s advertise names like "BRIC4_0123". */
    const val NAME_PREFIX = "BRIC4_"

    /** Length of the clock stamp that opens every primary packet. */
    const val CLOCK_BYTES = 8

    private val COMMAND_WORDS = mapOf(
        Command.SHOT to "shot",
        Command.SCAN to "scan",
        Command.LASER to "laser",
        Command.POWER_OFF to "power off",
    )

    fun commandBytes(c: Command): ByteArray = ascii(COMMAND_WORDS.getValue(c))

    /** The BRIC4 also takes "clear memory". The app never sends it: the memory is the backup of missed shots. */
    val CLEAR_MEMORY_FOR_TESTS: ByteArray = ascii("clear memory")

    /**
     * The memory request written to 58d4: a 12-byte value, the 8-byte clock stamp of the
     * newest shot already held, padded with ASCII '0'.
     */
    fun lastTimeRequest(time: ByteArray): ByteArray {
        val request = ascii("0".repeat(12))
        System.arraycopy(time, 0, request, 0, minOf(CLOCK_BYTES, time.size))
        return request
    }

    private fun ascii(s: String) = s.toByteArray(Charsets.US_ASCII)

    // ------------------------------------------------------------------ the clock stamp

    /**
     * Reads the 8-byte clock stamp: year (2 bytes), month (1 to 12), day, hour, minute,
     * second, hundredths. Null when the bytes are not a real date and time.
     */
    fun time(bytes: ByteArray): LocalDateTime? {
        if (bytes.size < CLOCK_BYTES) return null
        val r = Fields(bytes)
        return runCatching {
            LocalDateTime.of(r.u16(0), r.u8(2), r.u8(3), r.u8(4), r.u8(5), r.u8(6), r.u8(7) * 10_000_000)
        }.getOrNull()
    }

    fun timeBytes(prim: ByteArray): ByteArray = prim.copyOf(minOf(CLOCK_BYTES, prim.size))

    private fun writeClock(out: ByteBuffer, t: LocalDateTime) {
        out.putShort(0, t.year.toShort())
        val parts = intArrayOf(t.monthValue, t.dayOfMonth, t.hour, t.minute, t.second, t.nano / 10_000_000)
        parts.forEachIndexed { i, v -> out.put(2 + i, v.toByte()) }
    }

    /** Orders two clock stamps by the time they hold; a stamp that can't be read comes first. */
    fun compareTimes(a: ByteArray, b: ByteArray): Int =
        compareValues(time(a), time(b))

    // ------------------------------------------------------------------ packets

    /** Primary packet: clock stamp, then distance (m), azimuth and inclination (degrees) as floats at 8, 12, 16. */
    data class Primary(val time: LocalDateTime?, val distance: Double, val azimuth: Double, val clino: Double)

    /** Metadata packet: shot number (int at 0), dip (4), roll (8), temperature (12), samples (short at 16), type (byte at 18). */
    data class Meta(val index: Long, val dip: Double, val roll: Double, val samples: Int, val scan: Boolean)

    /** One filled error slot. */
    data class Problem(val code: Int, val text: String) {
        /** The laser could not measure: the distance is not a real measurement. */
        val laserFailed: Boolean get() = faultOf(code)?.laser == true
    }

    fun primary(b: ByteArray): Primary {
        val r = Fields(b)
        return Primary(time(b), r.f32(8), r.f32(12), r.f32(16))
    }

    fun meta(b: ByteArray): Meta {
        val r = Fields(b)
        return Meta(r.u32(0), r.f32(4), r.f32(8), r.u16(16), r.u8(18) == TYPE_SCAN)
    }

    /** The error packet holds two 9-byte slots: a code byte (0 for none) and two floats. */
    fun problems(b: ByteArray): List<Problem> {
        val r = Fields(b)
        val out = ArrayList<Problem>(2)
        for (slot in 0 until ERROR_SLOTS) {
            val at = slot * ERROR_SLOT_BYTES
            if (at >= b.size) break
            val code = r.u8(at)
            if (code != 0) out += Problem(code, errorText(code, r.f32(at + 1)))
        }
        return out
    }

    private const val TYPE_SCAN = 1
    private const val ERROR_SLOTS = 2
    private const val ERROR_SLOT_BYTES = 9

    // ------------------------------------------------------------------ error codes

    /** What an error code means; [laser] codes mean the shot has no distance. */
    private class Fault(val words: String, val laser: Boolean = false, val showsValue: Boolean = false)

    private val FAULTS: Map<Int, Fault> = mapOf(
        1 to Fault("first accelerometer over its range", showsValue = true),
        2 to Fault("second accelerometer over its range", showsValue = true),
        3 to Fault("first magnetometer over its range", showsValue = true),
        4 to Fault("second magnetometer over its range", showsValue = true),
        5 to Fault("the two accelerometers disagree", showsValue = true),
        6 to Fault("the two magnetometers disagree", showsValue = true),
        7 to Fault("the target moved while measuring", laser = true),
        8 to Fault("too little laser light came back", laser = true),
        9 to Fault("too much laser light came back", laser = true),
        10 to Fault("the laser reading made no sense", laser = true),
        11 to Fault("the laser took too long", laser = true),
        12 to Fault("the laser reported a fault", laser = true),
        13 to Fault("the laser module did not answer properly", laser = true),
        14 to Fault("inclination self-check failed", showsValue = true),
        15 to Fault("azimuth self-check failed", showsValue = true),
    )

    private fun faultOf(code: Int) = FAULTS[code]

    /** Plain words for an error code, with its value when the BRIC4 sends one that means something. */
    fun errorText(code: Int, value: Double = Double.NaN): String {
        val f = faultOf(code) ?: return "error code $code"
        return if (f.showsValue && value.isFinite()) f.words + " (%.2f)".format(Locale.ROOT, value) else f.words
    }

    // ------------------------------------------------------------------ packet writers (the simulated BRIC4)

    fun encodePrimary(time: LocalDateTime, distance: Double, azimuth: Double, clino: Double): ByteArray {
        val b = buffer(20)
        writeClock(b, time)
        b.putFloat(8, distance.toFloat()).putFloat(12, azimuth.toFloat()).putFloat(16, clino.toFloat())
        return b.array()
    }

    fun encodeMeta(index: Long, dip: Double, roll: Double, scan: Boolean): ByteArray {
        val b = buffer(20)
        b.putInt(0, index.toInt()).putFloat(4, dip.toFloat()).putFloat(8, roll.toFloat())
        b.putFloat(12, 12.5f).putShort(16, 8.toShort()).put(18, (if (scan) TYPE_SCAN else 0).toByte())
        return b.array()
    }

    fun encodeErrors(vararg codes: Int): ByteArray {
        val b = buffer(ERROR_SLOTS * ERROR_SLOT_BYTES)
        for ((slot, code) in codes.take(ERROR_SLOTS).withIndex()) {
            val at = slot * ERROR_SLOT_BYTES
            b.put(at, code.toByte()).putFloat(at + 1, 1.5f)
        }
        return b.array()
    }

    private fun buffer(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    /** Little-endian fields of a packet that may be shorter than expected: missing fields read as "nothing". */
    private class Fields(private val b: ByteArray) {
        private val buf = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        private fun has(at: Int, n: Int) = at >= 0 && at + n <= b.size
        fun u8(at: Int) = if (has(at, 1)) b[at].toInt() and 0xff else 0
        fun u16(at: Int) = if (has(at, 2)) buf.getShort(at).toInt() and 0xffff else 0
        fun u32(at: Int) = if (has(at, 4)) buf.getInt(at).toLong() and 0xffffffffL else -1L
        fun f32(at: Int) = if (has(at, 4)) buf.getFloat(at).toDouble() else Double.NaN
    }
}

/**
 * Builds whole measurements out of the BRIC4's three packets.
 *
 * A primary packet opens a measurement; the BRIC4 sometimes sends the same primary bytes
 * twice, and the repeat is dropped. Metadata belongs to the open measurement. The error packet
 * closes it. When a new primary packet arrives while one is still open, or the driver's timer
 * runs out ([flush]), the open one is closed with whatever arrived for it.
 *
 * A closed measurement becomes a reading, unless the laser could not measure or there is no
 * usable distance, in which case the screen is told the shot failed and nothing is stored.
 */
class Bric4Assembler(private val source: String) {

    /** Results of feeding a packet: a finished measurement and/or a failed shot. */
    data class Out(val reading: InstrumentReading? = null, val failed: String? = null)

    /** The measurement being put together. */
    private class Open(val primary: ByteArray) { var meta: ByteArray? = null }

    private var open: Open? = null
    /** The primary packet seen most recently, to spot a repeat of it. */
    private var previousPrimary: ByteArray? = null

    val waiting: Boolean get() = open != null

    fun primary(bytes: ByteArray): Out {
        if (previousPrimary?.contentEquals(bytes) == true) return Out()
        val closed = close(problems = emptyList(), errorBytes = null)
        previousPrimary = bytes.copyOf()
        open = Open(bytes.copyOf())
        return closed
    }

    fun metadata(bytes: ByteArray) {
        open?.meta = bytes.copyOf()
    }

    fun errors(bytes: ByteArray): Out = close(Bric4.problems(bytes), bytes)

    /** Closes a measurement still waiting for its other packets. */
    fun flush(): Out = close(problems = emptyList(), errorBytes = null)

    private fun close(problems: List<Bric4.Problem>, errorBytes: ByteArray?): Out {
        val m = open ?: return Out()
        open = null
        val prim = Bric4.primary(m.primary)
        val meta = m.meta?.let(Bric4::meta)
        val who = if (meta != null) "BRIC4 shot ${meta.index}" else "A BRIC4 shot"

        problems.firstOrNull { it.laserFailed }?.let { return Out(failed = "$who failed: ${it.text}. Take it again.") }
        val numbers = doubleArrayOf(prim.distance, prim.azimuth, prim.clino)
        if (numbers.any { !it.isFinite() } || prim.distance <= MIN_DISTANCE_M) {
            return Out(failed = "$who gave no distance. Take it again.")
        }
        return Out(reading = InstrumentReading(
            source = source,
            index = meta?.index,
            deviceTime = prim.time,
            distance = prim.distance,
            azimuth = prim.azimuth,
            clino = prim.clino,
            roll = meta?.roll?.takeIf { it.isFinite() },
            dip = meta?.dip?.takeIf { it.isFinite() },
            scan = meta?.scan ?: false,
            problems = problems.map { it.text },
            raw = listOfNotNull(m.primary, m.meta, errorBytes).joinToString(RAW_SEPARATOR) { hex(it) },
        ))
    }

    companion object {
        /** A reading this short (a centimetre) is the laser not finding anything, not a shot. */
        const val MIN_DISTANCE_M = 0.01

        /** Stored readings keep their packets as hex, joined with dots: primary, metadata, errors. */
        const val RAW_SEPARATOR = "."

        private val HEX = "0123456789abcdef".toCharArray()

        fun hex(b: ByteArray): String {
            val out = CharArray(b.size * 2)
            for ((i, v) in b.withIndex()) {
                out[2 * i] = HEX[(v.toInt() shr 4) and 0xf]
                out[2 * i + 1] = HEX[v.toInt() and 0xf]
            }
            return String(out)
        }

        fun unhex(s: String): ByteArray? {
            if (s.length % 2 != 0) return null
            val out = ByteArray(s.length / 2)
            for (i in out.indices) {
                val hi = Character.digit(s[2 * i], 16)
                val lo = Character.digit(s[2 * i + 1], 16)
                if (hi < 0 || lo < 0) return null
                out[i] = ((hi shl 4) or lo).toByte()
            }
            return out
        }

        /** The clock stamp of a stored reading, read back from its `raw` field. */
        fun timeFromRaw(raw: String?): ByteArray? {
            val primaryHex = raw?.substringBefore(RAW_SEPARATOR) ?: return null
            if (primaryHex.length < Bric4.CLOCK_BYTES * 2) return null
            val bytes = unhex(primaryHex.substring(0, Bric4.CLOCK_BYTES * 2)) ?: return null
            return bytes.takeIf { Bric4.time(it) != null }
        }
    }
}
