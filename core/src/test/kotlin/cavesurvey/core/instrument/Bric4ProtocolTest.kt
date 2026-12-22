package cavesurvey.core.instrument

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The BRIC4 packet reader checked against bytes written out by hand from the wire format in
 * docs/INSTRUMENTS.md, not against the app's own packet writers.
 */
class Bric4ProtocolTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    /** 2026-12-22 14:03:12.34, then 10.0 m, 90.0°, -45.0° as little-endian floats. */
    private val primary = bytes(
        0xEA, 0x07, 12, 22, 14, 3, 12, 34,
        0x00, 0x00, 0x20, 0x41,
        0x00, 0x00, 0xB4, 0x42,
        0x00, 0x00, 0x34, 0xC2,
        // trailing byte the BRIC4 may pad with
    )

    /** Shot 300, dip -60, roll 12, 12.5 °C, 8 samples, scan. */
    private val meta = bytes(
        0x2C, 0x01, 0x00, 0x00,
        0x00, 0x00, 0x70, 0xC2,
        0x00, 0x00, 0x40, 0x41,
        0x00, 0x00, 0x48, 0x41,
        0x08, 0x00,
        0x01, 0x00,
    )

    @Test
    fun primaryPacketFromTheWireFormat() {
        val p = Bric4.primary(primary)
        assertEquals(LocalDateTime.of(2026, 12, 22, 14, 3, 12, 340_000_000), p.time)
        assertEquals(10.0, p.distance, 1e-9)
        assertEquals(90.0, p.azimuth, 1e-9)
        assertEquals(-45.0, p.clino, 1e-9)
        assertContentEquals(primary.copyOf(8), Bric4.timeBytes(primary))
    }

    @Test
    fun metadataPacketFromTheWireFormat() {
        val m = Bric4.meta(meta)
        assertEquals(300L, m.index)
        assertEquals(-60.0, m.dip, 1e-9)
        assertEquals(12.0, m.roll, 1e-9)
        assertEquals(8, m.samples)
        assertTrue(m.scan)
        assertFalse(Bric4.meta(meta.copyOf().also { it[18] = 0 }).scan)
    }

    @Test
    fun errorSlotsFromTheWireFormat() {
        val err = ByteArray(18)
        err[0] = 6; err[3] = 0xC0.toByte(); err[4] = 0x3F  // code 6, value 1.5
        err[9] = 8
        val ps = Bric4.problems(err)
        assertEquals(listOf(6, 8), ps.map { it.code })
        assertEquals("the two magnetometers disagree (1.50)", ps[0].text)
        assertFalse(ps[0].laserFailed)
        assertTrue(ps[1].laserFailed)
        assertTrue(Bric4.problems(ByteArray(18)).isEmpty())
        assertEquals(listOf(6), Bric4.problems(err.copyOf(9)).map { it.code }, "a short packet holds one slot")
        assertEquals("error code 99", Bric4.errorText(99))
        assertTrue((7..13).all { Bric4.Problem(it, "").laserFailed })
        assertTrue((listOf(1, 2, 3, 4, 5, 6, 14, 15)).none { Bric4.Problem(it, "").laserFailed })
    }

    @Test
    fun shortOrBadPacketsReadAsNothing() {
        assertNull(Bric4.time(bytes(0xEA, 0x07, 13, 1, 0, 0, 0, 0)), "month 13")
        assertNull(Bric4.time(bytes(1, 2, 3)))
        val p = Bric4.primary(primary.copyOf(12))
        assertEquals(10.0, p.distance, 1e-9)
        assertTrue(p.azimuth.isNaN())
        assertEquals(-1L, Bric4.meta(ByteArray(2)).index)
    }

    @Test
    fun commandsAndMemoryRequest() {
        assertEquals("shot", String(Bric4.commandBytes(Command.SHOT), Charsets.US_ASCII))
        assertEquals("scan", String(Bric4.commandBytes(Command.SCAN), Charsets.US_ASCII))
        assertEquals("laser", String(Bric4.commandBytes(Command.LASER), Charsets.US_ASCII))
        assertEquals("power off", String(Bric4.commandBytes(Command.POWER_OFF), Charsets.US_ASCII))
        val ask = Bric4.lastTimeRequest(primary.copyOf(8))
        assertEquals(12, ask.size)
        assertContentEquals(primary.copyOf(8), ask.copyOf(8))
        assertEquals("0000", String(ask.copyOfRange(8, 12), Charsets.US_ASCII))
    }

    @Test
    fun assemblyOfTheThreePackets() {
        val a = Bric4Assembler("bric4-1")
        assertNull(a.primary(primary).reading)
        assertTrue(a.waiting)
        assertNull(a.primary(primary).reading, "a repeated primary packet is dropped")
        a.metadata(meta)
        val r = a.errors(ByteArray(18)).reading
        assertNotNull(r)
        assertEquals(300L, r.index)
        assertTrue(r.scan)
        assertEquals(Bric4Assembler.hex(primary) + "." + Bric4Assembler.hex(meta) + "." + "00".repeat(18), r.raw)
        assertContentEquals(primary.copyOf(8), Bric4Assembler.timeFromRaw(r.raw))
        assertFalse(a.waiting)
    }

    @Test
    fun aNewPrimaryClosesTheOpenMeasurement() {
        val a = Bric4Assembler("bric4-1")
        a.primary(primary)
        val second = primary.copyOf().also { it[7] = 35 }
        val out = a.primary(second)
        assertNotNull(out.reading, "the first is closed without metadata")
        assertNull(out.reading.index)
        assertNotNull(a.flush().reading)
        assertNull(a.flush().reading)
    }

    @Test
    fun failedShotsAreNotReadings() {
        val a = Bric4Assembler("bric4-1")
        a.primary(primary); a.metadata(meta)
        val err = ByteArray(18).also { it[0] = 11 }
        val out = a.errors(err)
        assertNull(out.reading)
        assertEquals("BRIC4 shot 300 failed: the laser took too long. Take it again.", out.failed)

        val zero = primary.copyOf().also { for (i in 8..11) it[i] = 0; it[7] = 1 }
        a.primary(zero)
        assertEquals("A BRIC4 shot gave no distance. Take it again.", a.flush().failed)
    }

    @Test
    fun hexRoundTrip() {
        val b = bytes(0, 1, 0x7f, 0x80, 0xff)
        assertEquals("00017f80ff", Bric4Assembler.hex(b))
        assertContentEquals(b, Bric4Assembler.unhex("00017F80ff"))
        assertNull(Bric4Assembler.unhex("abc"))
        assertNull(Bric4Assembler.unhex("zz"))
    }
}
