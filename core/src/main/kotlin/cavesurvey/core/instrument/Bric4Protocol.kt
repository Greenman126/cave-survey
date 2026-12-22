package cavesurvey.core.instrument

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDateTime

/**
 * The BRIC4's Bluetooth protocol. Taken from TopoDroid's dev/bric code (BricConst, BricProto,
 * BricComm; GPL-3.0-or-later, Marco Corvi) and checked against SexyTopo's Bric4Manager
 * (GPL-3.0). All numbers are little-endian.
 *
 * A measurement arrives as three notifications, in this order:
 *  - primary (58d1, 20 bytes): time (8 bytes), distance, azimuth, clino (floats at 8, 12, 16)
 *  - metadata (58d2): shot number (int at 0), dip (4), roll (8), temperature (12),
 *    samples (short at 16), type (byte at 18: 0 normal shot, 1 scan shot)
 *  - errors (58d3): two error slots of 9 bytes: code (byte), two float values
 *
 * Commands are plain text written to 58e1. Writing a time to 58d4 makes the BRIC4 send again
 * every measurement in its memory taken after that time.
 */
object Bric4 {
    val MEAS_SERVICE = bleUuid(0x58d0)
    val PRIMARY = bleUuid(0x58d1)
    val METADATA = bleUuid(0x58d2)
    val ERRORS = bleUuid(0x58d3)
    val LAST_TIME = bleUuid(0x58d4)
    val CTRL_SERVICE = bleUuid(0x58e0)
    val CTRL = bleUuid(0x58e1)

    const val NAME_PREFIX = "BRIC4_"

    fun commandBytes(c: Command): ByteArray = when (c) {
        Command.SHOT -> "shot"
        Command.SCAN -> "scan"
        Command.LASER -> "laser"
        Command.POWER_OFF -> "power off"
    }.toByteArray(Charsets.US_ASCII)

    /** "clear memory" exists too. The app never sends it: the memory is the backup of missed shots. */
    val CLEAR_MEMORY_FOR_TESTS: ByteArray = "clear memory".toByteArray(Charsets.US_ASCII)

    /**
     * What goes to 58d4 to ask for memory after a time: the 8 time bytes and four ASCII '0'
     * bytes, as TopoDroid's MemoryBricTask writes it.
     */
    fun lastTimeRequest(time: ByteArray): ByteArray {
        val out = ByteArray(12) { 0x30 }
        time.copyInto(out, 0, 0, minOf(8, time.size))
        return out
    }

    private fun le(b: ByteArray) = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
    private fun f32(b: ByteArray, at: Int) = if (at + 4 <= b.size) le(b).getFloat(at).toDouble() else Double.NaN
    private fun i32(b: ByteArray, at: Int) = if (at + 4 <= b.size) le(b).getInt(at).toLong() and 0xffffffffL else -1L
    private fun u16(b: ByteArray, at: Int) = if (at + 2 <= b.size) le(b).getShort(at).toInt() and 0xffff else 0
    private fun u8(b: ByteArray, at: Int) = if (at < b.size) b[at].toInt() and 0xff else 0

    /** The packet's clock time. Months count from 1 (SexyTopo reads them so). Null if invalid. */
    fun time(prim: ByteArray): LocalDateTime? = try {
        LocalDateTime.of(u16(prim, 0), u8(prim, 2), u8(prim, 3), u8(prim, 4), u8(prim, 5), u8(prim, 6),
            u8(prim, 7) * 10_000_000)
    } catch (_: Exception) { null }

    fun timeBytes(prim: ByteArray): ByteArray = prim.copyOfRange(0, minOf(8, prim.size))

    data class Primary(val time: LocalDateTime?, val distance: Double, val azimuth: Double, val clino: Double)
    data class Meta(val index: Long, val dip: Double, val roll: Double, val samples: Int, val scan: Boolean)
    data class Problem(val code: Int, val text: String) {
        /** A laser failure: the distance is not a real measurement. */
        val laserFailed: Boolean get() = code in 7..13
    }

    fun primary(b: ByteArray) = Primary(time(b), f32(b, 8), f32(b, 12), f32(b, 16))
    fun meta(b: ByteArray) = Meta(i32(b, 0), f32(b, 4), f32(b, 8), u16(b, 16), u8(b, 18) == 1)

    fun problems(b: ByteArray): List<Problem> = listOf(0, 9).mapNotNull { at ->
        val code = u8(b, at)
        if (code == 0 || at >= b.size) null else Problem(code, errorText(code, f32(b, at + 1)))
    }

    /** Words for the BRIC4's error codes (from TopoDroid's BricConst and SexyTopo's Bric4Error). */
    fun errorText(code: Int, value: Double = Double.NaN): String {
        fun v() = if (value.isFinite()) " (%.2f)".format(java.util.Locale.ROOT, value) else ""
        return when (code) {
            1 -> "accelerometer 1 reading too high${v()}"
            2 -> "accelerometer 2 reading too high${v()}"
            3 -> "magnetometer 1 reading too high${v()}"
            4 -> "magnetometer 2 reading too high${v()}"
            5 -> "accelerometers disagree${v()}"
            6 -> "magnetometers disagree${v()}"
            7 -> "target moved"
            8 -> "laser signal too weak"
            9 -> "laser signal too strong"
            10 -> "laser pattern error"
            11 -> "laser timed out"
            12 -> "laser error"
            13 -> "laser message error"
            14 -> "clino check failed${v()}"
            15 -> "azimuth check failed${v()}"
            else -> "error code $code"
        }
    }

    // Packet writers, used by the simulated BRIC4.

    fun encodePrimary(time: LocalDateTime, distance: Double, azimuth: Double, clino: Double): ByteArray {
        val b = le(ByteArray(20))
        b.putShort(0, time.year.toShort())
        b.put(2, time.monthValue.toByte()); b.put(3, time.dayOfMonth.toByte())
        b.put(4, time.hour.toByte()); b.put(5, time.minute.toByte()); b.put(6, time.second.toByte())
        b.put(7, (time.nano / 10_000_000).toByte())
        b.putFloat(8, distance.toFloat()); b.putFloat(12, azimuth.toFloat()); b.putFloat(16, clino.toFloat())
        return b.array()
    }

    fun encodeMeta(index: Long, dip: Double, roll: Double, scan: Boolean): ByteArray {
        val b = le(ByteArray(20))
        b.putInt(0, index.toInt()); b.putFloat(4, dip.toFloat()); b.putFloat(8, roll.toFloat())
        b.putFloat(12, 12.5f); b.putShort(16, 8); b.put(18, if (scan) 1 else 0)
        return b.array()
    }

    fun encodeErrors(vararg codes: Int): ByteArray {
        val b = le(ByteArray(18))
        codes.take(2).forEachIndexed { i, c -> b.put(i * 9, c.toByte()); b.putFloat(i * 9 + 1, 1.5f) }
        return b.array()
    }

    /** Compares two 8-byte packet times as the clock values they hold. */
    fun compareTimes(a: ByteArray, b: ByteArray): Int {
        val ta = time(a); val tb = time(b)
        return when {
            ta != null && tb != null -> ta.compareTo(tb)
            ta == null && tb == null -> 0
            ta == null -> -1
            else -> 1
        }
    }
}

/**
 * Puts the three packets of a BRIC4 measurement back together, as TopoDroid's BricProto does:
 * a primary packet starts a measurement (a repeat of the same bytes is ignored), the metadata
 * adds the shot number and type, and the error packet completes it. If a new primary packet
 * comes before the error packet, or the driver's timer runs out, the measurement is finished
 * with what arrived.
 */
class Bric4Assembler(private val source: String) {
    private var lastPrim: ByteArray? = null
    private var prim: ByteArray? = null
    private var meta: ByteArray? = null

    /** Results of feeding a packet: a finished measurement and/or a failed shot. */
    data class Out(val reading: InstrumentReading? = null, val failed: String? = null)

    fun primary(bytes: ByteArray): Out {
        if (lastPrim?.contentEquals(bytes) == true) return Out()
        val before = if (prim != null) finish(emptyList()) else Out()
        lastPrim = bytes.copyOf()
        prim = bytes.copyOf()
        meta = null
        return before
    }

    fun metadata(bytes: ByteArray) {
        if (prim != null) meta = bytes.copyOf()
    }

    fun errors(bytes: ByteArray): Out =
        if (prim == null) Out() else finish(Bric4.problems(bytes), bytes)

    /** Finishes a measurement still waiting for its other packets. */
    fun flush(): Out = if (prim == null) Out() else finish(emptyList())

    val waiting: Boolean get() = prim != null

    private fun finish(problems: List<Bric4.Problem>, errBytes: ByteArray? = null): Out {
        val p = prim!!
        val m = meta
        prim = null; meta = null
        val pr = Bric4.primary(p)
        val md = m?.let { Bric4.meta(it) }
        val raw = listOfNotNull(p, m, errBytes).joinToString(".") { hex(it) }
        val label = md?.let { "BRIC4 shot ${it.index}" } ?: "A BRIC4 shot"
        val laser = problems.firstOrNull { it.laserFailed }
        if (laser != null) return Out(failed = "$label failed: ${laser.text}. Take it again.")
        val values = listOf(pr.distance, pr.azimuth, pr.clino)
        // TopoDroid skips zero-length readings too (unless set otherwise).
        if (values.any { !it.isFinite() } || pr.distance <= 0.01) {
            return Out(failed = "$label gave no distance. Take it again.")
        }
        return Out(reading = InstrumentReading(
            source = source, index = md?.index, deviceTime = pr.time,
            distance = pr.distance, azimuth = pr.azimuth, clino = pr.clino,
            roll = md?.roll?.takeIf { it.isFinite() }, dip = md?.dip?.takeIf { it.isFinite() },
            scan = md?.scan ?: false, problems = problems.map { it.text }, raw = raw,
        ))
    }

    companion object {
        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        fun unhex(s: String): ByteArray? = try {
            ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        } catch (_: Exception) { null }

        /** The 8 time bytes of a stored reading, read back from its `raw` field. */
        fun timeFromRaw(raw: String?): ByteArray? {
            val first = raw?.substringBefore('.') ?: return null
            if (first.length < 16) return null
            val b = unhex(first) ?: return null
            return if (Bric4.time(b) != null) b.copyOfRange(0, 8) else null
        }
    }
}
