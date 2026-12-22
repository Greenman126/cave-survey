package cavesurvey.core

import java.time.Instant
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Random and awkward inputs for the survey model: nothing may crash or come back changed. */
class ModelFuzzTest {
    private val r = Random(2026)
    private val awkward = listOf("", " ", "A 1", "100%", "a=b", "%41", "tab\there", "line\nbreak", "ünïcödé", "洞窟",
        "emoji🦇", "\u0000nul", "\u007f", "-", "--", "=", "%", "  padded  ", "x".repeat(500), "crc=deadbeef", " crc=12345678")

    private val ALPHABET = listOf("a", "Z", "0", "9", " ", "%", "=", "\t", "\n", "-", ".", "_", "ü", "é", "洞", "🦇", "\u0001")

    private fun randomText(): String = if (r.nextInt(3) == 0) awkward.random(r) else
        (0 until r.nextInt(0, 20)).map { ALPHABET.random(r) }.joinToString("")

    @Test
    fun valuesSurviveEncoding() {
        repeat(20_000) {
            val v = randomText()
            val e = LineCodec.encodeValue(v)
            assertFalse(' ' in e || '\n' in e || '=' in e, "encoded value has a separator: $e")
            assertEquals(v, LineCodec.decodeValue(e))
        }
    }

    @Test
    fun badEscapesAreDamageNotGuesses() {
        for (bad in listOf("%", "%4", "%G1", "%-1", "%+F", "abc%")) assertFailsWith<FormatException>(bad) { LineCodec.decodeValue(bad) }
    }

    @Test
    fun sealedLinesCatchEveryOneByteChange() {
        repeat(2_000) {
            val body = "7 2026-12-21T14:03:12.345Z reading kind=manual from=${LineCodec.encodeValue(randomText())} dist=4.3"
            val line = LineCodec.seal(body).toByteArray(Charsets.UTF_8)
            assertEquals(body, LineCodec.unseal(line))
            val i = r.nextInt(line.size)
            val damaged = line.copyOf().also { it[i] = (it[i].toInt() xor (1 shl r.nextInt(8))).toByte() }
            val back = LineCodec.unseal(damaged)
            // A change in the checksum's own letters can only make it fail; anywhere else it must be caught.
            assertTrue(back == null || back == body && String(damaged, Charsets.UTF_8).lowercase() == String(line, Charsets.UTF_8).lowercase(),
                "damage at $i not caught")
        }
    }

    private fun randomEntry(seq: Long): LogEntry {
        val t = Instant.parse("2026-12-21T10:00:00Z").plusMillis(r.nextLong(0, 1_000_000_000))
        fun name() = if (r.nextInt(5) == 0) null else randomText().ifEmpty { "1" }
        fun num() = when (r.nextInt(6)) { 0 -> 0.0; 1 -> -0.0; 2 -> 359.99996; 3 -> r.nextDouble(-1e6, 1e6); else -> r.nextDouble(-90.0, 360.0) }
        return when (r.nextInt(5)) {
            0, 1 -> LogEntry.Reading(seq, t, ShotKind.entries.random(r), Math.abs(num()), num(), num(), name(), name(),
                source = if (r.nextBoolean()) "bric4-${r.nextInt(99)}" else null, index = if (r.nextBoolean()) r.nextLong(0, 1L shl 40) else null,
                roll = if (r.nextBoolean()) num() else null, comment = if (r.nextBoolean()) randomText() else null)
            2 -> LogEntry.Edit(seq, t, r.nextLong(1, seq + 3), mapOf("to" to name(), "comment" to randomText().ifEmpty { null },
                "flags" to listOf("duplicate", "surface", "excluded", null).random(r)))
            3 -> if (r.nextBoolean()) LogEntry.Delete(seq, t, r.nextLong(1, seq + 3)) else LogEntry.Restore(seq, t, r.nextLong(1, seq + 3))
            else -> LogEntry.StationLrud(seq, t, randomText().ifEmpty { "A1" },
                Lrud(r.nextDouble(0.0, 9.0), null, if (r.nextBoolean()) 0.0 else null, r.nextDouble(0.0, 50.0)))
        }
    }

    @Test
    fun logEntriesReadBackAsWritten() {
        repeat(20_000) {
            val e = randomEntry(it + 1L)
            val back = LogEntry.parse(LineCodec.unseal(LineCodec.seal(e.body()).toByteArray(Charsets.UTF_8))!!)
            // Numbers are kept to 4 places, so compare the written form.
            assertEquals(e.body(), back.body())
        }
    }

    @Test
    fun replayingRandomHistoriesNeverFails() {
        repeat(300) {
            val entries = (1L..r.nextLong(1, 120)).map { randomEntry(it) }.shuffled(r)
            val result = ShotReducer.reduce(entries)
            val readings = entries.filterIsInstance<LogEntry.Reading>().map { it.seq }.toSet()
            assertEquals(readings, result.shots.map { it.id }.toSet(), "every reading stays, deleted or not")
            assertEquals(result.shots.map { it.id }.sorted(), result.shots.map { it.id }, "oldest first")
            ShotRow.of(result.shots)
            Backsights.checks(result.shots, SurveyInfo("x"))
            Stations.next(result.shots)
        }
    }

    @Test
    fun surveyDetailsSurviveTheirFile() {
        repeat(3_000) {
            val info = SurveyInfo(randomText(), LocalDate.of(r.nextInt(1900, 2100), r.nextInt(1, 13), r.nextInt(1, 29)), randomText(),
                listOf("metres", "feet").random(r), listOf("degrees", "grads").random(r), if (r.nextBoolean()) r.nextDouble(-30.0, 30.0) else null,
                randomText(), randomText(), randomText(), randomText(), r.nextBoolean())
            val back = SurveyInfo.parse(info.toText().toByteArray(Charsets.UTF_8))
            assertNotNull(back)
            assertEquals(info.copy(declination = null), back.copy(declination = null))
            assertEquals(info.declination?.let { LineCodec.num(it) }, back.declination?.let { LineCodec.num(it) })
        }
    }

    @Test
    fun damagedSurveyDetailsAreRefusedNotGuessed() {
        val good = SurveyInfo("Cave", LocalDate.parse("2026-12-21")).toText().toByteArray()
        repeat(2_000) {
            val bad = good.copyOf(r.nextInt(good.size))
            if (bad.size < good.size - 1) assertNull(SurveyInfo.parse(bad), "cut file accepted")
            SurveyInfo.parse(ByteArray(r.nextInt(200)) { r.nextInt(256).toByte() })
        }
    }

    @Test
    fun stationNamesCountOnAndNeverRepeat() {
        assertEquals("A08", Stations.nextName("A07", emptyList()))
        assertEquals("A10", Stations.nextName("A09", emptyList()))
        assertEquals("100", Stations.nextName("99", emptyList()))
        assertEquals("1.010", Stations.nextName("1.009", emptyList()))
        assertEquals("123456789012345678902", Stations.nextName("123456789012345678901", emptyList()))
        repeat(3_000) {
            val used = (0 until r.nextInt(0, 30)).map { listOf("A${r.nextInt(30)}", "${r.nextInt(30)}", "A1${('a' + r.nextInt(4))}", randomText()).random(r) }
            val shots = used.mapIndexed { i, n -> Shot(i + 1L, Instant.EPOCH, ShotKind.MANUAL, n, "$n-x", 1.0, 0.0, 0.0, null, null, null, null, emptySet(), null, false) }
            val start = (used + listOf("A07", "", "z", "Ä1", "9" .repeat(25))).random(r)
            val next = Stations.nextName(start, shots)
            assertFalse(next in shots.flatMap { listOfNotNull(it.from, it.to) }, "$start gave $next, already used")
            assertTrue(next.isNotEmpty())
        }
    }

    @Test
    fun backsightsOnAwkwardLegs() {
        fun s(id: Long, f: String, t: String, d: Double, az: Double, inc: Double) =
            Shot(id, Instant.EPOCH, ShotKind.SHOT, f, t, d, az, inc, null, null, null, null, emptySet(), null, false)
        val shots = listOf(s(1, "1", "2", 5.0, 10.0, 90.0), s(2, "2", "1", 5.0, 250.0, -90.0),   // vertical: azimuth means nothing
            s(3, "2", "3", 0.0, 0.0, 0.0), s(4, "3", "2", 0.0, 180.0, 0.0),                       // zero length
            s(5, "3", "3", 1.0, 0.0, 0.0),                                                        // to itself
            s(6, "3", "4", Double.NaN, 0.0, 0.0), s(7, "4", "5", 3.0, 359.9, 0.0), s(8, "5", "4", 3.0, 179.95, 0.0))
        val c = Backsights.checks(shots, SurveyInfo("x"))
        assertTrue(c[2L]!!.agrees, "vertical backsight agrees whatever its azimuth")
        assertTrue(c[8L]!!.agrees, "across north")
        assertNull(c[4L]); assertNull(c[5L])
    }
}
