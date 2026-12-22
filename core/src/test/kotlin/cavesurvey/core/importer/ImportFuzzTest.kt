package cavesurvey.core.importer

import cavesurvey.core.Shot
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.formats.CompassExport
import cavesurvey.core.formats.CsvExport
import cavesurvey.core.formats.ExportData
import cavesurvey.core.formats.SvxWriter
import cavesurvey.core.formats.WallsExport
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Imports of damaged, odd and hostile files: each one either reads or says in plain words why
 * not (ImportException). Nothing else may escape, hang, or bring in a number that isn't finite.
 */
class ImportFuzzTest {
    private val r = Random(1234)
    private val library = cavesurvey.core.store.SurveyLibrary(java.nio.file.Files.createTempDirectory("importfuzz").toFile())

    private fun survey(n: Int, names: (Int) -> String = { "$it" }): List<Shot> {
        val out = ArrayList<Shot>()
        var id = 1L
        fun add(from: String, to: String?, d: Double, az: Double, inc: Double) {
            out += Shot(id++, Instant.EPOCH, ShotKind.SHOT, from, to, d, az, inc, null, null, null, null, emptySet(), null, false)
        }
        for (i in 0 until n) {
            add(names(i), names(i + 1), r.nextDouble(0.5, 30.0), r.nextDouble(0.0, 360.0), listOf(r.nextDouble(-60.0, 60.0), 90.0, -90.0, 0.0).random(r))
            if (r.nextBoolean()) add(names(i + 1), names(i), r.nextDouble(0.5, 30.0), r.nextDouble(0.0, 360.0), 0.0)
            repeat(r.nextInt(0, 4)) { add(names(i + 1), null, r.nextDouble(0.2, 8.0), r.nextDouble(0.0, 360.0), r.nextDouble(-90.0, 90.0)) }
        }
        return out
    }

    private val handSurvex = """
        *begin cave
        *title "A cave"
        *units tape feet
        *units compass clino grads
        *calibrate tape 0.1
        *declination 2.5 degrees
        *data normal from to tape compass backcompass clino backclino
        1 2 10.0 100 300 10 -10 ; a leg
        2 3 12.0 50 - 0 -
        3 4 5.0 - - up -
        2 - 3.0 90 - 0 -
        *flags duplicate surface
        4 5 8.0 0 200 0 0
        *flags not duplicate
        *data passage station left right up down
        2 1.0 2.0 3.0 -
        3 - - - 4
        *data diving from to tape compass fromdepth todepth
        5 6 3.0 120 10.0 12.0
        *begin side
        1 a 2.0 10 0
        *end side
        *equate 1 side.1
        *end cave
    """.trimIndent()

    private fun topoDroidZip(sqlLines: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("manifest")); z.write("6.2.80 680280\n55\nTrip\n2026.12.21\n".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("survey.sql")); z.write(sqlLines.toByteArray()); z.closeEntry()
        }
        return out.toByteArray()
    }

    private fun topoSql(): String {
        val sql = StringBuilder()
        sql.append(String.format(Locale.US, "INSERT into %s values( %d, \"%s\", \"%s\", \"%s\", %.4f, \"%s\", \"%s\", %d, %d, %d, %d, %d, %d );\n",
            "surveys", 1, "Trip", "2026.12.21", "Team", 2.5, "comment", "0", 0, 0, 1, 1766300000L, 0, 680280))
        for (id in 1..12) sql.append(String.format(Locale.US,
            "INSERT into %s values( %d, %d, \"%s\", \"%s\", %.3f, %.2f, %.2f, %.2f, %.2f, %.2f, %.2f, %d, %d, %d, %d, \"%s\", %d, %d, %d, %.2f, \"%s\", %d, %d, %d, %d, %d, %d, %d, %d );\n",
            "shots", 1, id, if (id % 3 == 0) "" else "${id / 3}", if (id % 2 == 0) "${id / 3 + 1}" else "", 3.0 + id, 10.0 * id, -5.0, 0.0, 1.0, 1.0, 60.0,
            1, 0, id % 4 / 3, 0, "c$id", 0, 1766300000L + id, 0, 0.0, "", 0, 0, 0, 0, 0, 0, id, 1766300000L + id))
        return sql.toString()
    }

    private fun mutate(text: String): String {
        val lines = text.split("\n").toMutableList()
        repeat(r.nextInt(1, 5)) {
            if (lines.isEmpty()) lines += ""
            val i = r.nextInt(lines.size)
            when (r.nextInt(12)) {
                0 -> lines.removeAt(i)
                1 -> lines.add(i, lines[i])
                2 -> lines[i] = lines[i].take(r.nextInt(lines[i].length + 1))
                3 -> lines[i] = lines[i].split(Regex("\\s+")).shuffled(r).joinToString(" ")
                4 -> lines[i] = lines[i].replace(Regex("-?\\d+(\\.\\d+)?")) { listOf("-", "NaN", "1e999", "", "99999999999999999999", "-0", "0x1F", "1,5", "Infinity").random(r) }
                5 -> lines.add(i, listOf("*begin", "*end", "*end nothing", "*begin a b c", "*data", "*data normal", "*data passage station",
                    "*units tape", "*units compass furlongs", "*calibrate", "*include ../../etc/passwd", "*equate", "*flags", "*date 9999.99.99",
                    "SURVEY NAME:", "SURVEY DATE: 99 99 9999", "FORMAT:", "DECLINATION:", "\u000c", "#", ";").random(r))
                6 -> lines[i] = lines[i] + " " + "x".repeat(r.nextInt(1, 10_000))
                7 -> lines.add(i, String(CharArray(r.nextInt(1, 40)) { (r.nextInt(1, 0x2FF)).toChar() }))
                8 -> lines[i] = lines[i].replace(" ", "\t")
                9 -> lines[i] = lines[i] + "\r"
                10 -> repeat(r.nextInt(1, 3000)) { lines.add(i, "*begin x$it") }
                else -> lines[i] = "\uFEFF" + lines[i]
            }
        }
        return lines.joinToString("\n")
    }

    private fun mustReadOrRefuse(name: String, bytes: ByteArray) {
        val result: ImportResult = try {
            org.junit.jupiter.api.Assertions.assertTimeoutPreemptively<ImportResult>(Duration.ofSeconds(20)) { SurveyImport.read(name, bytes) }
        } catch (e: ImportException) {
            assertTrue(!e.message.isNullOrBlank())
            return
        } catch (e: Throwable) {
            if (e is org.opentest4j.AssertionFailedError) throw e
            fail("$name: ${e::class.simpleName}: ${e.message}\n--- file ---\n${String(bytes).take(3000)}", e)
        }
        for (s in result.surveys) for (shot in s.shots) {
            assertTrue(shot.distance.isFinite() && shot.azimuth.isFinite() && shot.clino.isFinite(), "$name brought in $shot")
            assertTrue(shot.distance >= 0, "$name brought in a negative length: $shot")
        }
        // What reads must also save as a survey, and open again.
        if (r.nextInt(6) == 0) for (s in result.surveys) {
            val folder = try { library.importSurvey(s, SurveyImport.source(result.format)) } catch (e: Throwable) {
                fail("$name read but couldn't be saved: ${e::class.simpleName}: ${e.message}\n${s.info}", e)
            }
            assertTrue(cavesurvey.core.store.SurveyFolder.open(folder).check.isClean)
        }
    }

    @Test
    fun damagedSurvexFiles() {
        val info = SurveyInfo("Fuzz", LocalDate.parse("2026-12-21"))
        val seeds = listOf(handSurvex, SvxWriter.write(info, survey(30)), SvxWriter.write(info.copy(lengthUnit = "feet", angleUnit = "grads"), survey(10)))
        repeat(1500) { mustReadOrRefuse("f$it.svx", mutate(seeds.random(r)).toByteArray()) }
    }

    @Test
    fun damagedCompassFiles() {
        val info = SurveyInfo("Fuzz", LocalDate.parse("2026-12-21"), team = "A B")
        val seeds = listOf(CompassExport.write(ExportData(info, survey(25)), "t"), CompassExport.write(ExportData(info.copy(lengthUnit = "feet"), survey(8)), "t"))
        repeat(1500) { mustReadOrRefuse("f$it.dat", mutate(seeds.random(r)).toByteArray(charset("windows-1252"))) }
    }

    @Test
    fun damagedTopoDroidArchives() {
        val good = topoDroidZip(topoSql())
        mustReadOrRefuse("good.zip", good)
        repeat(600) {
            mustReadOrRefuse("f$it.zip", topoDroidZip(mutate(topoSql())))
            val bytes = good.copyOf()
            repeat(r.nextInt(1, 8)) { val i = r.nextInt(bytes.size); bytes[i] = r.nextInt(256).toByte() }
            mustReadOrRefuse("b$it.zip", if (r.nextBoolean()) bytes else bytes.copyOf(r.nextInt(bytes.size)))
        }
    }

    @Test
    fun randomBytesUnderEveryName() {
        repeat(500) {
            val bytes = ByteArray(r.nextInt(1, 2000)) { r.nextInt(256).toByte() }
            mustReadOrRefuse(listOf("x.svx", "x.dat", "x.zip", "x.tdz", "x.txt", "noext", ".svx").random(r), bytes)
        }
    }

    @Test
    fun survexRoundTripWithAwkwardStationNames() {
        val awkward = listOf("A 1", "1.2", "x-y", "ünï", "洞", "a/b", "*x", ";c", "a\"b", "_", "000", "UPPER", "upper")
        repeat(40) { round ->
            val shots = survey(r.nextInt(2, 15)) { i -> awkward[(i + round) % awkward.size] + if (i >= awkward.size) "$i" else "" }
            val info = SurveyInfo("Round $round", LocalDate.parse("2026-12-21"))
            val back = SurveyImport.read("r.svx", SvxWriter.write(info, shots).toByteArray()).surveys.flatMap { it.shots }
            assertEquals(shots.count { it.isLeg }, back.count { it.isLeg }, "round $round: legs lost or added")
            assertEquals(shots.count { it.isSplay }, back.count { !it.isLeg }, "round $round: splays lost or added")
        }
    }

    @Test
    fun everyExportWorksOnOddSurveys() {
        val odd = listOf(
            emptyList(),
            survey(1),
            survey(3).filter { it.isSplay },                     // splays only
            survey(5).map { it.copy(clino = 90.0) },             // all vertical
            survey(5).map { it.copy(distance = 0.0) },           // zero lengths
            survey(4) { "same" },                                // every leg from a station to itself
            survey(200),
        )
        for ((i, shots) in odd.withIndex()) for (unit in listOf("metres", "feet")) for (angles in listOf("degrees", "grads")) {
            val info = SurveyInfo("Odd $i", LocalDate.parse("2026-12-21"), lengthUnit = unit, angleUnit = angles)
            val data = ExportData(info, shots)
            SvxWriter.write(info, shots)
            CompassExport.write(data, "t")
            WallsExport.write(data, "t")
            CsvExport.write(info, shots)
            cavesurvey.core.sheet.SurveySheet.write(data, "t")
        }
    }
}
