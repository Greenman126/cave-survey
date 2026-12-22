package cavesurvey.core.store

import java.io.File
import java.nio.file.Files
import java.time.Instant
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import cavesurvey.core.LineCodec
import cavesurvey.core.LogEntry
import cavesurvey.core.ShotKind
import cavesurvey.core.ShotReducer
import cavesurvey.core.durable.Durable

class ShotLogTest {
    private val t0 = Instant.parse("2026-12-21T14:03:12Z")

    private fun reading(seq: Long, comment: String? = null) = LogEntry.Reading(
        seq, t0.plusSeconds(seq), ShotKind.SHOT, Math.round((4.312 + seq) * 1000) / 1000.0, 231.4, -12.6,
        from = "${seq}", to = "${seq + 1}", source = "bric4-1234", index = seq, roll = 88.0, comment = comment,
    )

    private fun tempLog(): ShotLog {
        val dir = Files.createTempDirectory("log").toFile()
        return ShotLog(File(dir, "shots.log")).also { it.create() }
    }

    @Test
    fun valuesWithAwkwardCharactersRoundTrip() {
        val odd = "pit on left = 3 m, 50% wet\tcold\nÅrsta grotta ☃"
        assertEquals(odd, LineCodec.decodeValue(LineCodec.encodeValue(odd)))
        val e = reading(7, comment = odd)
        val line = LineCodec.seal(e.body())
        assertFalse('\n' in line)
        val body = LineCodec.unseal(line.toByteArray())
        assertNotNull(body)
        assertEquals(e, LogEntry.parse(body))
    }

    @Test
    fun aChangedByteIsCaught() {
        val line = LineCodec.seal(reading(3).body()).toByteArray()
        for (i in line.indices) {
            val bad = line.copyOf()
            bad[i] = (bad[i].toInt() xor 0x04).toByte()
            assertNull(LineCodec.unseal(bad), "flip at byte $i went unnoticed")
        }
    }

    @Test
    fun appendAndReadBack() {
        val log = tempLog()
        val written = (1L..50L).map { reading(it) }
        written.forEach { log.append(it) }
        log.append(LogEntry.Edit(51, t0, 3, mapOf("to" to "3a", "comment" to null)))
        log.append(LogEntry.Delete(52, t0, 4))
        log.append(LogEntry.Restore(53, t0, 4))
        val r = log.read()
        assertEquals(53, r.entries.size)
        assertEquals(written, r.entries.take(50))
        assertTrue(r.damaged.isEmpty())
        assertFalse(r.endsMidLine)
        assertTrue(log.file.readText().startsWith(ShotLog.HEADER))
    }

    @Test
    fun aDamagedLineIsSkippedAndTheRestIsRead() {
        val log = tempLog()
        (1L..10L).forEach { log.append(reading(it)) }
        val lines = log.file.readLines().toMutableList()
        lines[5] = lines[5].replace("dist=", "dist=9") // line 6 holds reading 5
        log.file.writeText(lines.joinToString("\n", postfix = "\n"))
        val r = log.read()
        assertEquals(9, r.entries.size)
        assertEquals(1, r.damaged.size)
        assertEquals(6, r.damaged[0].lineNumber)
        assertFalse(r.entries.any { it.seq == 5L })
    }

    /**
     * A power cut can leave any number of bytes of the last write on disk. Cut the file at
     * every byte of its last three lines and check that every complete line is still read,
     * and that the next append lands on a clean line of its own.
     */
    @Test
    fun aFileCutAtAnyByteKeepsEveryCompleteLine() {
        val log = tempLog()
        (1L..20L).forEach { log.append(reading(it, comment = "line $it")) }
        val full = log.file.readBytes()
        val lineStarts = full.indices.filter { it == 0 || full[it - 1] == '\n'.code.toByte() }
        val cutFrom = lineStarts[lineStarts.size - 3]
        for (cut in cutFrom..full.size) {
            log.file.writeBytes(full.copyOf(cut))
            val r = log.read()
            val completeLines = full.copyOf(cut).count { it == '\n'.code.toByte() }
            // The header is line 1, so complete readings = complete lines - 1, plus a last line
            // that happens to be whole apart from its line break.
            val minEntries = completeLines - 1
            assertTrue(r.entries.size >= minEntries, "cut at $cut lost a complete line")
            assertTrue(r.entries.all { it == reading(it.seq, "line ${it.seq}") })
            log.append(reading(99, comment = "after cut"))
            val after = log.read()
            assertTrue(after.entries.any { it.seq == 99L }, "append after cut at $cut was not readable")
            assertTrue(after.entries.size >= minEntries + 1)
        }
    }

    @Test
    fun randomGarbageNeverStopsTheReader() {
        val log = tempLog()
        (1L..30L).forEach { log.append(reading(it)) }
        val good = log.file.readBytes()
        val rnd = Random(42)
        repeat(300) {
            val bytes = good.copyOf()
            repeat(1 + rnd.nextInt(5)) { bytes[rnd.nextInt(bytes.size)] = rnd.nextInt(256).toByte() }
            log.file.writeBytes(bytes)
            val r = log.read()
            // Every entry it does return must be exactly one that was written.
            assertTrue(r.entries.all { it == reading(it.seq) })
            assertTrue(r.entries.size + r.damaged.size >= 25)
        }
    }

    @Test
    fun replacingAFileLeavesNoTemporaryFiles() {
        val dir = Files.createTempDirectory("rep").toFile()
        val f = File(dir, "survey.svx")
        val backups = File(dir, "backups")
        repeat(25) { Durable.replace(f, "version $it".toByteArray(), backups, keepBackups = 20) }
        assertEquals("version 24", f.readText())
        assertEquals(listOf("backups", "survey.svx"), dir.list()!!.sorted())
        assertEquals(20, Durable.backupsOf("survey.svx", backups).size)
        assertEquals("version 23", Durable.backupsOf("survey.svx", backups).last().readText())
    }

    @Test
    fun readingThousandsOfShotsIsQuick() {
        val log = tempLog()
        val text = StringBuilder(ShotLog.HEADER).append('\n')
        for (i in 1L..20_000L) text.append(LineCodec.seal(reading(i).body())).append('\n')
        log.file.writeText(text.toString())
        val start = System.nanoTime()
        val r = log.read()
        val shots = ShotReducer.reduce(r.entries).shots
        val ms = (System.nanoTime() - start) / 1_000_000
        assertEquals(20_000, shots.size)
        println("read and reduced 20,000 shots in $ms ms")
        assertTrue(ms < 5_000, "took $ms ms")
    }
}
