package cavesurvey.core.export

import cavesurvey.core.store.RecordResult
import cavesurvey.core.ShotKind
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyLibrary
import cavesurvey.core.survex.Img3d
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import cavesurvey.core.formats.CompassExport
import cavesurvey.core.formats.ExportData
import cavesurvey.core.formats.WallsExport
import cavesurvey.core.formats.fmt
import cavesurvey.core.sheet.SurveySheet

/**
 * The export files, checked with the real Survex cavern, which reads Survex, Walls (.srv) and
 * Compass (.dat) files. Each format must put every station in the same place, so each one
 * carries the survey's units, backsights and declination correctly.
 */
class ExportTest {
    private val exe = File(System.getProperty("cavern.exe") ?: "build/cavern-host/cavern")
    private val lib = File(System.getProperty("survex.lib") ?: "../survex/assets/survex")
    private val out = File(System.getProperty("export.samples") ?: "build/export-samples")

    /**
     * A small survey: legs shot three times (as a BRIC4 takes them), one leg shot back the other
     * way, splays all round, a side branch, a comment, an excluded blunder and a loop.
     */
    private fun sample(unit: String, name: String = "Upper Passage"): SurveyFolder {
        val library = SurveyLibrary(Files.createTempDirectory("export").toFile())
        val s = library.create(SurveyInfo(name, LocalDate.of(2026, 12, 21), team = "Sam Ortiz, Lee Park",
            lengthUnit = unit, declination = 2.5, instrument = "BRIC4"))
        val k = if (unit == "feet") 1.0 else 0.3048
        fun rec(kind: ShotKind, d: Double, az: Double, inc: Double, from: String?, to: String?, comment: String? = null) =
            assertTrue(s.record(kind, d * k, ((az % 360) + 360) % 360, inc, from = from, to = to, comment = comment) is RecordResult.Saved)
        fun leg(from: String, to: String, d: Double, az: Double, inc: Double, comment: String? = null) {
            rec(ShotKind.SHOT, d, az, inc, from, to, comment)
            rec(ShotKind.SHOT, d + 0.05, az + 0.3, inc - 0.2, from, to)
            rec(ShotKind.SHOT, d - 0.05, az - 0.3, inc + 0.2, from, to)
        }
        fun splays(at: String, passage: Double) {
            rec(ShotKind.SCAN, 4.0, passage - 90, 0.0, at, null)
            rec(ShotKind.SCAN, 6.5, passage + 90, 5.0, at, null)
            rec(ShotKind.SCAN, 7.0, passage, 80.0, at, null)
            rec(ShotKind.SCAN, 2.0, passage, -85.0, at, null)
        }
        splays("A0", 40.0)
        leg("A0", "A1", 25.4, 40.0, -5.0, "entrance drip line")
        splays("A1", 60.0)
        leg("A1", "A2", 31.2, 80.0, 3.0)
        // Shot back the other way too: azimuth about 180 off, inclination sign reversed.
        rec(ShotKind.MANUAL, 31.25, 260.4, -2.6, "A2", "A1")
        splays("A2", 90.0)
        leg("A2", "A3", 18.7, 120.0, -12.0)
        rec(ShotKind.MANUAL, 140.0, 10.0, 0.0, "A3", "A4", "blunder")
        s.edit(s.shots.last().id, mapOf("flags" to "excl"))
        leg("A3", "A4", 22.0, 150.0, 0.0)
        splays("A4", 150.0)
        // A side branch from A2, and a loop back from B2 to A4.
        leg("A2", "B1", 12.5, 10.0, 8.0, "crawl, low and wet")
        leg("B1", "B2", 15.0, 60.0, 2.0)
        leg("B2", "A4", 30.0, 175.0, -8.0)
        // More legs so the sheet runs to two pages.
        var at = "A4"
        for (i in 5..16) {
            val next = "A$i"
            leg(at, next, 10.0 + i, (30.0 * i) % 360, if (i % 2 == 0) 4.0 else -6.0)
            splays(next, (30.0 * i) % 360)
            at = next
        }
        return s
    }

    @Test
    fun legsAreMergedWithBacksightsAndLrudFromSplays() {
        val s = sample("feet")
        val data = ExportData(s.info, s.shots)
        val a12 = data.legs.first { it.from == "A1" && it.to == "A2" }
        assertEquals(4, a12.shotCount)
        assertEquals(80.0, a12.fore.azimuth, 0.01)
        assertEquals(3.0, a12.fore.clino, 0.01)
        assertEquals(260.4, a12.back!!.azimuth, 0.01)
        assertNull(data.legs.first { it.from == "A0" }.back)
        // The excluded blunder is left out of the A3 to A4 leg.
        assertEquals(22.0, data.legs.first { it.from == "A3" }.distance, 0.01)
        val l = assertNotNull(data.lrud["A1"])
        assertEquals(4.0, l.left!!, 0.01)
        assertEquals(6.5 * Math.cos(Math.toRadians(5.0)), l.right!!, 0.01)
        assertEquals(7.0 * Math.sin(Math.toRadians(80.0)), l.up!!, 0.01)
        assertEquals(2.0 * Math.sin(Math.toRadians(85.0)), l.down!!, 0.01)
    }

    @Test
    fun everyFormatPutsTheStationsInTheSamePlace() {
        assumeTrue(exe.canExecute(), "cavern not built for this computer: ${exe.path}")
        for (unit in listOf("feet", "metres")) {
            val s = sample(unit)
            val dir = File(out, unit).apply { deleteRecursively(); mkdirs() }
            val data = ExportFormat.entries.filter { !it.sketch }
            val files = SurveyExport.writeAll(dir, data, s.info, s.shots, "test")
            val byFormat = data.zip(files).toMap()
            val svx = positions(byFormat.getValue(ExportFormat.SURVEX))
            val srv = positions(byFormat.getValue(ExportFormat.WALLS))
            val dat = positions(byFormat.getValue(ExportFormat.COMPASS))
            assertTrue(svx.size >= 19, "stations from the .svx: ${svx.keys}")
            for ((name, p) in svx) {
                for ((fmt, other) in listOf("Walls" to srv, "Compass" to dat)) {
                    val q = assertNotNull(other[name], "$fmt file is missing station $name (has ${other.keys})")
                    // Legs are averaged, so allow a few centimetres; feet rounding in Compass adds a little.
                    val miss = listOf(p.x - q.x, p.y - q.y, p.z - q.z).maxOf { abs(it) }
                    assertTrue(miss < 0.06, "$unit: $fmt puts $name at $q, Survex at $p")
                }
            }
            // The PDF opens with a PDF header and has two pages.
            val pdf = byFormat.getValue(ExportFormat.SHEET).readBytes()
            assertEquals("%PDF-1.4", String(pdf, 0, 8, Charsets.ISO_8859_1))
            assertTrue(String(pdf, Charsets.ISO_8859_1).contains("/Count 2"))
            val csv = byFormat.getValue(ExportFormat.CSV).readText()
            val ft = if (unit == "feet") "ft" else "m"
            assertTrue(csv.startsWith("From,To,Length ($ft),"), csv.lines().first())
            assertTrue(csv.contains("excluded"))
        }
    }

    @Test
    fun walssAndCompassKeepTheSurveyUnit() {
        val feet = sample("feet")
        val metres = sample("metres")
        val srvFt = WallsExport.write(ExportData(feet.info, feet.shots), "t")
        val srvM = WallsExport.write(ExportData(metres.info, metres.shots), "t")
        assertTrue("#Units Feet" in srvFt)
        assertTrue("#Units Meters" in srvM)
        // Compass always stores feet; the metres survey's 25.4 ft leg is 7.742 m, written back as 25.40 ft.
        val datM = CompassExport.write(ExportData(metres.info, metres.shots), "t")
        assertTrue(datM.lines().any { it.trim().startsWith("A0") && "25.40" in it }, datM)
        assertTrue("FORMAT: DMMDLRUDLADadBF" in datM, datM)
    }

    @Test
    fun longAndOddStationNamesAreShortenedForWalls() {
        val library = SurveyLibrary(Files.createTempDirectory("names").toFile())
        val s = library.create(SurveyInfo("Names", LocalDate.of(2026, 12, 21), lengthUnit = "feet"))
        s.record(ShotKind.MANUAL, 10.0, 0.0, 0.0, from = "entrance1", to = "entrance2")
        s.record(ShotKind.MANUAL, 10.0, 90.0, 0.0, from = "entrance2", to = "a,b")
        val srv = WallsExport.write(ExportData(s.info, s.shots), "t")
        assertTrue("; Station \"entrance1\" is written as entrance" in srv, srv)
        assertTrue("; Station \"entrance2\" is written as entran_2" in srv, srv)
        assertTrue("; Station \"a,b\" is written as a_b" in srv, srv)
    }

    @Test
    fun sheetPagesCarryTheLastStationOnAndBreakAtBranches() {
        val s = sample("feet")
        val pages = SurveySheet.pages(ExportData(s.info, s.shots))
        assertEquals(2, pages.size)
        assertEquals(pages[0].last().station, pages[1].first().station)
        // The branch from A2 starts a new station row with no leg leading into it.
        val all = pages.flatten()
        val b = all.indexOfFirst { it.station == "A2" && it.legBelow?.to == "B1" }
        assertTrue(b > 0)
        assertNull(all[b - 1].legBelow)
    }

    /** Runs cavern on [file] and gives each station's place relative to A0, in metres. */
    private fun positions(file: File): Map<String, Img3d.Point> {
        val work = Files.createTempDirectory("run").toFile()
        val input = File(work, file.name.replace(' ', '_'))
        file.copyTo(input)
        val p = ProcessBuilder(exe.path, input.name).directory(work).redirectErrorStream(true)
        p.environment()["SURVEXLIB"] = lib.absolutePath
        val proc = p.start()
        val log = proc.inputStream.bufferedReader().readText()
        assertTrue(proc.waitFor(60, TimeUnit.SECONDS))
        assertEquals(0, proc.exitValue(), "cavern failed on ${file.name}:\n$log")
        assertTrue("error" !in log.lowercase().replace("errors: 0", ""), "cavern reported a problem with ${file.name}:\n$log")
        File(out, file.name + ".log").writeText(log)
        val img = Img3d.read(File(work, input.nameWithoutExtension + ".3d").readBytes())
        val byName = img.stations.map { it.label.substringAfterLast('.') to it.at }.filter { it.first.isNotEmpty() }.toMap()
        val origin = byName.getValue("A0")
        return byName.mapValues { (_, q) -> Img3d.Point(q.x - origin.x, q.y - origin.y, q.z - origin.z) }
    }
}
