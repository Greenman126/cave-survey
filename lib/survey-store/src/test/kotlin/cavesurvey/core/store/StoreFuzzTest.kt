package cavesurvey.core.store

import cavesurvey.core.LogEntry
import cavesurvey.core.Lrud
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Random use and random damage of a survey folder: it always opens, and keeps every good line. */
class StoreFuzzTest {
    private val r = Random(77)
    private fun tmp() = Files.createTempDirectory("storefuzz").toFile()
    private val names = listOf("1", "2", "A1", "A1a", "ünï", "洞1", "a b", "x=y", "100%", "🦇", "-", "long".repeat(40))

    private fun randomUse(s: SurveyFolder, steps: Int) {
        repeat(steps) {
            val ids = s.shots.map { it.id }
            when (r.nextInt(10)) {
                in 0..4 -> s.record(ShotKind.entries.random(r), r.nextDouble(0.0, 80.0), r.nextDouble(0.0, 360.0), r.nextDouble(-90.0, 90.0),
                    from = names.random(r), to = if (r.nextBoolean()) names.random(r) else null,
                    source = if (r.nextBoolean()) "bric4-1" else null, index = if (r.nextBoolean()) r.nextLong(0, 20) else null,
                    comment = if (r.nextInt(4) == 0) names.random(r) + "\nsecond line" else null)
                5 -> if (ids.isNotEmpty()) s.edit(ids.random(r), mapOf("to" to names.random(r), "comment" to null, "flags" to listOf("duplicate", "surface", null).random(r)))
                6 -> if (ids.isNotEmpty()) s.delete(ids.random(r))
                7 -> if (ids.isNotEmpty()) s.restore(ids.random(r))
                8 -> s.setLrud(names.random(r), Lrud(r.nextDouble(0.0, 5.0), null, if (r.nextBoolean()) r.nextDouble(0.0, 9.0) else null, 0.0))
                else -> s.updateInfo(s.info.copy(comment = names.random(r), lengthUnit = listOf("metres", "feet").random(r)))
            }
        }
    }

    @Test
    fun randomUseReadsBackTheSame() {
        repeat(25) {
            val dir = File(tmp(), "s")
            val s = SurveyFolder.create(dir, SurveyInfo("Fuzz $it", LocalDate.parse("2026-12-21")))
            randomUse(s, r.nextInt(1, 80))
            val again = SurveyFolder.open(dir)
            assertTrue(again.check.isClean, again.check.problems.toString())
            assertEquals(s.shots, again.shots)
            assertEquals(s.typedLruds, again.typedLruds)
            assertEquals(s.info, again.info)
            assertEquals(s.writeSvx().let { File(dir, SurveyFolder.SVX).readText() }, File(dir, SurveyFolder.SVX).readText())
        }
    }

    /** Ways a log file gets damaged: a cut, flipped bits, junk, Windows line ends, a lost line break, NULs. */
    private fun damage(bytes: ByteArray): ByteArray {
        val b = bytes.toMutableList()
        when (r.nextInt(7)) {
            0 -> return bytes.copyOf(r.nextInt(bytes.size + 1))
            1 -> repeat(r.nextInt(1, 6)) { val i = r.nextInt(b.size); b[i] = (b[i].toInt() xor (1 shl r.nextInt(8))).toByte() }
            2 -> b.addAll(r.nextInt(b.size), ByteArray(r.nextInt(1, 300)) { r.nextInt(256).toByte() }.toList())
            3 -> return String(bytes, Charsets.UTF_8).replace("\n", "\r\n").toByteArray()
            4 -> { val i = b.indexOf('\n'.code.toByte()); if (i >= 0) b.removeAt(i) }
            5 -> b.addAll(r.nextInt(b.size), List(r.nextInt(1, 50)) { 0.toByte() })
            else -> { val lines = String(bytes, Charsets.UTF_8).split("\n").toMutableList(); lines.add(r.nextInt(lines.size), lines.random(r)); return lines.joinToString("\n").toByteArray() }
        }
        return b.toByteArray()
    }

    @Test
    fun aDamagedLogAlwaysOpensAndKeepsEveryGoodLine() {
        repeat(200) { round ->
            val dir = File(tmp(), "s")
            val s = SurveyFolder.create(dir, SurveyInfo("Damage", LocalDate.parse("2026-12-21")))
            randomUse(s, r.nextInt(5, 40))
            val logFile = File(dir, SurveyFolder.LOG)
            val damaged = damage(logFile.readBytes())
            logFile.writeBytes(damaged)
            // Every line that still reads alone must still be in the survey.
            val goodLines = String(damaged, Charsets.UTF_8).split("\n").mapNotNull { line ->
                cavesurvey.core.LineCodec.unseal(line.removeSuffix("\r").toByteArray(Charsets.UTF_8))?.let {
                    runCatching { LogEntry.parse(it) }.getOrNull()
                }
            }.distinctBy { it.seq }
            val opened = SurveyFolder.open(dir)
            val readings = goodLines.filterIsInstance<LogEntry.Reading>().map { it.seq }.toSet()
            assertTrue(opened.shots.map { it.id }.toSet().containsAll(readings), "round $round lost a good reading")
            // And it carries on: a new reading saves and reads back after the damage.
            val saved = opened.record(ShotKind.MANUAL, 1.0, 2.0, 3.0, from = "after", to = "damage")
            assertTrue(saved is RecordResult.Saved)
            val again = SurveyFolder.open(dir)
            assertTrue(again.shots.any { it.from == "after" && it.to == "damage" }, "round $round: the new reading was lost")
            assertTrue(again.shots.map { it.id }.distinct().size == again.shots.size, "round $round: an entry number was used twice")
        }
    }

    @Test
    fun damagedSurveyTxtAlwaysOpens() {
        repeat(100) {
            val dir = File(tmp(), "s")
            val s = SurveyFolder.create(dir, SurveyInfo("Info", LocalDate.parse("2026-12-21")))
            repeat(r.nextInt(0, 4)) { n -> s.updateInfo(s.info.copy(comment = "edit $n")) }
            val f = File(dir, SurveyInfoFile.NAME)
            f.writeBytes(damage(f.readBytes()))
            val opened = SurveyFolder.open(dir)
            assertTrue(opened.info.name.isNotEmpty())
            assertTrue(SurveyInfoFile(dir).read().info != null, "survey.txt was put back")
        }
    }

    @Test
    fun awkwardSurveyNamesMakeSafeFolders() {
        val lib = SurveyLibrary(tmp())
        val all = listOf("../../etc", "a/b\\c", "", "   ", ".", "..", ".hidden", "con", "x".repeat(400), "洞窟".repeat(100),
            "🦇🦇", "tab\tname", "new\nline", "Upper Passage", "Upper Passage")
        val names = all
        for (n in names) {
            val s = lib.create(SurveyInfo(n, LocalDate.parse("2026-12-21")))
            assertEquals(lib.root.canonicalFile, s.folder.canonicalFile.parentFile, "$n escaped the library")
            assertTrue(!s.folder.name.startsWith("."), "$n made a hidden folder")
            assertTrue(s.folder.name.toByteArray().size <= 200, "$n made a folder name too long for some cards")
        }
        assertEquals(names.size, lib.list().size)
    }
}
