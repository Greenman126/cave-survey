package cavesurvey.core.importer

import cavesurvey.core.Lengths
import cavesurvey.core.store.RecordResult
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotKind
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyLibrary
import cavesurvey.core.formats.SvxWriter
import cavesurvey.core.formats.CompassExport
import cavesurvey.core.formats.ExportData
import cavesurvey.core.export.ExportFormat
import cavesurvey.core.export.SurveyExport
import cavesurvey.core.survex.Img3d
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Importing Survex, Compass and TopoDroid files: round trips through the app's own exports,
 * hand-made files in each format the way other programs write them, and the rule that an
 * import only ever makes a new survey.
 */
class ImportTest {
    private val exe = File(System.getProperty("cavern.exe") ?: "build/cavern-host/cavern")
    private val lib = File(System.getProperty("survex.lib") ?: "../survex/assets/survex")

    private fun library() = SurveyLibrary(Files.createTempDirectory("import").toFile())

    /** Legs shot three times, a backsight, splays, a comment, an excluded blunder, a duplicate and a surface leg. */
    private fun sample(unit: String, library: SurveyLibrary = library()): SurveyFolder {
        val s = library.create(SurveyInfo("Upper Passage", LocalDate.of(2026, 12, 21), team = "Sam Ortiz, Lee Park",
            lengthUnit = unit, declination = 2.5, instrument = "BRIC4", cave = "Lechuguilla", sketcher = "Lee Park"))
        val k = if (unit == Lengths.FEET) 1.0 else Lengths.METRES_PER_FOOT
        fun rec(d: Double, az: Double, inc: Double, from: String?, to: String?, comment: String? = null, kind: ShotKind = ShotKind.SHOT) =
            assertTrue(s.record(kind, d * k, ((az % 360) + 360) % 360, inc, from = from, to = to, comment = comment) is RecordResult.Saved)
        fun leg(from: String, to: String, d: Double, az: Double, inc: Double, comment: String? = null) {
            rec(d, az, inc, from, to, comment)
            rec(d + 0.05, az + 0.3, inc - 0.2, from, to)
            rec(d - 0.05, az - 0.3, inc + 0.2, from, to)
        }
        fun splays(at: String, passage: Double) {
            rec(4.0, passage - 90, 0.0, at, null, kind = ShotKind.SCAN)
            rec(6.5, passage + 90, 5.0, at, null, kind = ShotKind.SCAN)
            rec(7.0, passage, 80.0, at, null, kind = ShotKind.SCAN)
            rec(2.0, passage, -85.0, at, null, kind = ShotKind.SCAN)
        }
        splays("A0", 40.0)
        leg("A0", "A1", 25.4, 40.0, -5.0, "entrance drip line")
        splays("A1", 60.0)
        leg("A1", "A2", 31.2, 80.0, 3.0)
        rec(31.25, 260.4, -2.6, "A2", "A1", kind = ShotKind.MANUAL)
        splays("A2", 90.0)
        leg("A2", "A3", 18.7, 120.0, -12.0)
        rec(140.0, 10.0, 0.0, "A3", "A4", "blunder", ShotKind.MANUAL)
        s.edit(s.shots.last().id, mapOf("flags" to "excl"))
        leg("A3", "A4", 22.0, 150.0, 0.0)
        splays("A4", 150.0)
        leg("A2", "B1", 12.5, 10.0, 8.0, "crawl, low and wet")
        s.edit(s.shots.last().id, mapOf("flags" to "dup"))
        leg("B1", "B2", 15.0, 60.0, 2.0)
        leg("B2", "A4", 30.0, 175.0, -8.0)
        return s
    }

    private fun live(s: SurveyFolder) = s.shots.filter { !it.deleted }

    @Test
    fun survexRoundTripKeepsEveryShot() {
        for (unit in listOf(Lengths.FEET, Lengths.METRES)) {
            val s = sample(unit)
            val bytes = SurveyExport.bytes(ExportFormat.SURVEX, s.info, s.shots, "test")
            val result = SurveyImport.read("Upper Passage 2026-12-21.svx", bytes)
            assertEquals(ImportFormat.SURVEX, result.format)
            val imp = result.surveys.single()
            assertEquals("Upper Passage", imp.info.name)
            assertEquals("Lechuguilla", imp.info.cave)
            assertEquals(LocalDate.of(2026, 12, 21), imp.info.date)
            assertEquals(unit, imp.info.lengthUnit)
            assertEquals(2.5, imp.info.declination!!, 1e-9)
            assertEquals("Sam Ortiz, Lee Park", imp.info.team)
            assertEquals("Lee Park", imp.info.sketcher)
            val orig = live(s)
            assertEquals(orig.size, imp.shots.size, "every shot comes back, the excluded one included")
            for ((o, n) in orig.zip(imp.shots)) {
                assertEquals(o.from, n.from)
                assertEquals(if (o.isSplay) null else o.to, n.to)
                assertEquals(o.distance, n.distance, 0.0006)
                assertEquals(o.azimuth, n.azimuth, 0.006)
                assertEquals(o.clino, n.clino, 0.006)
                assertEquals(o.comment, n.comment)
                assertEquals(o.flags, n.flags)
            }
        }
    }

    @Test
    fun compassRoundTripKeepsLegsBacksightsAndLrud() {
        for (unit in listOf(Lengths.FEET, Lengths.METRES)) {
            val s = sample(unit)
            val text = CompassExport.write(ExportData(s.info, s.shots), "test")
            val imp = CompassImport.read(text, "Upper Passage 2026-12-21").single()
            assertEquals("Upper Passag", imp.info.name, "Compass survey names are 12 characters at most")
            assertEquals("Lechuguilla", imp.info.cave)
            assertEquals("Lee Park", imp.info.sketcher)
            assertEquals("Sam Ortiz, Lee Park", imp.info.team)
            assertEquals(LocalDate.of(2026, 12, 21), imp.info.date)
            assertEquals(unit, imp.info.lengthUnit)
            assertEquals(2.5, imp.info.declination!!, 1e-9)
            val a = ExportData(s.info, s.shots)
            val b = ExportData(imp.info, importedShots(imp))
            assertEquals(a.legs.map { it.from to it.to }, b.legs.map { it.from to it.to })
            val tol = if (unit == Lengths.FEET) 0.006 else 0.006 * Lengths.METRES_PER_FOOT
            for ((x, y) in a.legs.zip(b.legs)) {
                assertEquals(x.distance, y.distance, tol)
                assertEquals(x.fore.azimuth, y.fore.azimuth, 0.006)
                assertEquals(x.fore.clino, y.fore.clino, 0.006)
                assertEquals(x.back?.azimuth, y.back?.azimuth?.let { v -> if (x.back == null) null else v })
                x.back?.let { assertEquals(it.azimuth, y.back!!.azimuth, 0.006) }
            }
            // Compass puts LRUD on the leg leaving a station, so a station no leg leaves has none to carry.
            for ((st, l) in a.lrud) {
                if (a.legs.none { it.from == st }) continue
                val m = assertNotNull(b.lrud[st], "LRUD at $st")
                for ((p, q) in listOf(l.left to m.left, l.right to m.right, l.up to m.up, l.down to m.down)) {
                    if (p == null) assertNull(q) else assertEquals(p, q!!, tol + 0.01, "LRUD at $st")
                }
            }
            // The duplicate flag comes back; Compass has one flag for duplicate and surface.
            assertTrue(imp.shots.any { it.from == "A2" && it.to == "B1" && ShotFlag.DUPLICATE in it.flags })
        }
    }

    /** The shots as the app would hold them after the import. */
    private fun importedShots(imp: ImportedSurvey) = run {
        val s = library().let { lib -> lib.open(lib.importSurvey(imp, "test")) }
        s.shots
    }

    @Test
    fun compassRoundTripPutsStationsInTheSamePlace() {
        assumeTrue(exe.canExecute(), "cavern not built for this computer: ${exe.path}")
        for (unit in listOf(Lengths.FEET, Lengths.METRES)) {
            val s = sample(unit)
            val original = positions(File(s.folder, SurveyFolder.SVX))
            for (format in listOf(ExportFormat.SURVEX, ExportFormat.COMPASS)) {
                val bytes = SurveyExport.bytes(format, s.info, s.shots, "test")
                val imp = SurveyImport.read("trip.${format.extension}", bytes).surveys.single()
                val lib = library()
                val folder = lib.importSurvey(imp, SurveyImport.source(ImportFormat.COMPASS))
                val back = positions(File(folder, SurveyFolder.SVX))
                for ((name, p) in original) {
                    val q = assertNotNull(back[name], "$format import lost station $name")
                    val miss = listOf(p.x - q.x, p.y - q.y, p.z - q.z).maxOf { abs(it) }
                    assertTrue(miss < 0.06, "$unit $format: $name at $q, was $p")
                }
            }
        }
    }

    @Test
    fun handMadeSurvexWithBlocksUnitsBacksightsAndPassageData() {
        val text = """
            ; A two-trip file, the way people write them by hand
            *begin lech
            *title "Lechuguilla"
            *equate trip1.5 trip2.5
            *include other.svx
            *begin trip1
            *date 1999.03.14
            *team "Ann Bee" notes
            *team "Cy Dee" pictures
            *units tape feet
            *units compass backcompass clino backclino grads
            *declination 9.5 degrees
            *data normal from to tape compass backcompass clino backclino
            1 2 10.0 100 300 10 -10 ; first leg
            2 3 12.0 50 - 0 - 
            3 4 5.0 - - up -
            *flags duplicate
            4 5 8.0 0 200 0 0
            *flags not duplicate
            *data passage station left right up down
            2 1.0 2.0 3.0 -
            *end trip1
            *begin trip2
            *date 2001.07.04
            *units tape metres
            *calibrate tape 0.1
            *units clino percent
            *data normal to from compass clino tape
            *flags splay
            5a 5 90 0 3.1
            *flags not splay
            6 5 180 100 2.1
            *alias station - ..
            *data normal from to tape compass clino
            5 - 2.1 270 0
            - 6 1.5 0 0
            *data diving from to tape compass fromdepth todepth
            6 7 5 0 10 11
            *end trip2
            *end lech
        """.trimIndent()
        val surveys = SurveyImport.read("lech.svx", text.toByteArray()).surveys
        assertEquals(2, surveys.size)
        val (t1, t2) = surveys
        assertEquals("lech.trip1", t1.info.name)
        assertEquals(LocalDate.of(1999, 3, 14), t1.info.date)
        assertEquals("Ann Bee, Cy Dee", t1.info.team)
        assertEquals("Cy Dee", t1.info.sketcher)
        assertEquals(Lengths.FEET, t1.info.lengthUnit)
        assertEquals(9.5, t1.info.declination!!, 1e-9)
        // 1-2 with a backsight: two shots, grads to degrees.
        val f12 = t1.shots.first { it.from == "1" && it.to == "2" }
        assertEquals(10.0, f12.distance, 1e-9)
        assertEquals(90.0, f12.azimuth, 1e-9)
        assertEquals(9.0, f12.clino, 1e-9)
        assertEquals("first leg", f12.comment)
        val b21 = t1.shots.first { it.from == "2" && it.to == "1" }
        assertEquals(270.0, b21.azimuth, 1e-9)
        assertEquals(-9.0, b21.clino, 1e-9)
        assertEquals(1, t1.shots.count { it.from == "2" && it.to == "3" }, "a dash means no backsight")
        val up = t1.shots.first { it.from == "3" && it.to == "4" }
        assertEquals(90.0, up.clino)
        assertEquals(2, t1.shots.count { (it.from == "4" && it.to == "5" || it.from == "5" && it.to == "4") && ShotFlag.DUPLICATE in it.flags })
        // LRUD at station 2 became three splays (down was missing).
        assertEquals(listOf("LRUD left", "LRUD right", "LRUD up"), t1.shots.filter { it.from == "2" && it.to == null }.map { it.comment })
        assertTrue(t1.notes.any { "*include" in it })
        assertTrue(t1.notes.any { "*equate" in it })

        assertEquals(Lengths.METRES, t2.info.lengthUnit)
        assertEquals("lech.trip2", t2.info.name)
        // "5a 5" under *flags splay with the columns as to, from: a splay from 5 to a made-up point 5a.
        val sp = t2.shots.first { it.from == "5" && it.to == null && abs(it.distance - 3.0) < 1e-9 }
        assertEquals(90.0, sp.azimuth, 1e-9)
        // "- 6": from an anonymous point to 6, so a splay at 6 pointing the other way.
        val back6 = t2.shots.first { it.from == "6" && it.to == null }
        assertEquals(180.0, back6.azimuth, 1e-9)
        assertEquals(1.4, back6.distance, 1e-9)
        val leg = t2.shots.first { it.isLeg }
        assertEquals("5", leg.from); assertEquals("6", leg.to)
        assertEquals(2.0, leg.distance, 1e-9, "the tape calibration is taken off")
        assertEquals(45.0, leg.clino, 1e-9, "100 percent is 45 degrees")
        assertTrue(t2.shots.any { it.from == "5" && it.to == null && abs(it.azimuth - 270.0) < 1e-9 && abs(it.distance - 2.0) < 1e-9 })
        assertTrue(t2.notes.any { "diving" in it })
        assertEquals(LocalDate.of(2001, 7, 4), t2.info.date)
    }

    @Test
    fun topoDroidStyleSurvexExportComesInWithItsSplaysAndNoDoubleLrud() {
        val text = """
            ; 2026.12.21 created by TopoDroid v 6.2.80
            ; Upper_Passage - wet
            ; Instrument: BRIC4 - SM-T395
            *begin Upper_Passage
              *date 2026.12.21
              *team "Sam Ortiz"
              *units tape meters
              *units compass degrees
              *units clino degrees
              *declination 2.50 degrees
              *alias station - ..
              *flags not splay
              *data normal from to tape compass clino
              *flags splay
                0 0a 1.20 300.0 0.0
                0 0b 1.50 120.0 2.0
              *flags not splay
                0 1 7.74 40.0 -5.0
              *flags splay
                1a 1 2.00 200.0 10.0
              *flags not splay
                1 2 9.51 80.0 3.0
              *flags not splay
            *units left meters
            *units right meters
            *units up meters
            *units down meters
            *data passage station left right up down
               0 1.2 1.5 0.0 0.0
               2 1.0 1.0 2.0 0.5
            *end Upper_Passage
        """.trimIndent()
        val imp = SurveyImport.read("Upper_Passage.svx", text.toByteArray()).surveys.single()
        assertEquals(Lengths.METRES, imp.info.lengthUnit)
        assertEquals(listOf("0" to null, "0" to null, "0" to "1", "1" to null, "1" to "2"), imp.shots.take(5).map { it.from to it.to })
        assertEquals(20.0, imp.shots[3].azimuth, 1e-9, "1a to 1 is a splay at 1 pointing the other way")
        assertEquals(-10.0, imp.shots[3].clino, 1e-9)
        // Station 0 has splays, so its LRUD is left out; station 2 has none, so its LRUD comes in.
        assertEquals(4, imp.shots.count { it.from == "2" && it.to == null })
        assertEquals(0, imp.shots.count { it.from == "0" && it.comment?.startsWith("LRUD") == true })
    }

    @Test
    fun handMadeCompassFileWithSeveralSurveys() {
        val text = listOf(
            """
            FRIARS HOLE
            SURVEY NAME: FH1
            SURVEY DATE: 7 10 85  COMMENT:Entrance series
            SURVEY TEAM:
            Joe Smith, Ann Bee
            DECLINATION: -2.00  FORMAT: DDDDLUDRLADNF  CORRECTIONS: 1.00 0.00 0.00
            
                    FROM           TO   LENGTH  BEARING      INC     LEFT       UP     DOWN    RIGHT   FLAGS  COMMENTS
            
                   FH1          FH2    25.00   135.00   -10.00     3.00     5.00     2.00     4.00  Big room
                   FH2          FH3    10.50   180.00     0.00    -9.90    -9.90    -9.90    -9.90 #|L# survey loop
                   FH3          FH4    12.00  -999.00    90.00     1.00     1.00     0.00     1.00
            """.trimIndent(),
            """
            
            FRIARS HOLE
            SURVEY NAME: FH_B
            SURVEY DATE: 12 1 2003  COMMENT:
            SURVEY TEAM:
            Cy Dee
            DECLINATION: 0.00  FORMAT: DMMDLRUDLADBF  CORRECTIONS: 0.00 0.00 0.00 CORRECTIONS2: 0.00 0.00
            
                    FROM           TO   LENGTH  BEARING      INC     LEFT       UP     DOWN    RIGHT     AZM2     INC2   FLAGS  COMMENTS
            
                   FH2          B1    32.81    90.00     5.00     3.28     3.28     3.28     3.28   270.00    -5.00
                   B1           B2    16.40    10.00    -2.00    -9.90    -9.90    -9.90    -9.90    12.00     2.00 #|X# blunder
                   B2           B3    16.40  -999.00  -999.00    -9.90    -9.90    -9.90    -9.90   200.00     1.00
            """.trimIndent(),
        ).joinToString("\r\n\u000c\r\n")
        val surveys = SurveyImport.read("friars.dat", text.replace("\n", "\r\n").toByteArray(charset("windows-1252"))).surveys
        assertEquals(2, surveys.size)
        val (a, b) = surveys
        assertEquals("FH1", a.info.name)
        assertEquals("FRIARS HOLE", a.info.cave)
        assertEquals(LocalDate.of(1985, 7, 10), a.info.date)
        assertEquals("Joe Smith, Ann Bee", a.info.team)
        assertEquals(-2.0, a.info.declination!!, 1e-9)
        assertEquals(Lengths.FEET, a.info.lengthUnit)
        assertTrue(a.info.comment.startsWith("Entrance series"))
        val first = a.shots.first()
        assertEquals("FH1", first.from); assertEquals("FH2", first.to)
        assertEquals(136.0, first.azimuth, 1e-9, "the bearing correction is added")
        assertEquals("Big room", first.comment)
        assertEquals(4, a.shots.count { it.from == "FH1" && it.to == null }, "LRUD at FH1 became four splays")
        assertTrue(ShotFlag.DUPLICATE in a.shots.first { it.from == "FH2" && it.to == "FH3" }.flags)
        assertEquals("survey loop", a.shots.first { it.from == "FH2" && it.to == "FH3" }.comment)
        val vertical = a.shots.first { it.from == "FH3" && it.to == "FH4" }
        assertEquals(90.0, vertical.clino)

        assertEquals("FH B", b.info.name)
        assertEquals(Lengths.METRES, b.info.lengthUnit, "the FORMAT line says the notebook was in metres")
        val fb = b.shots.first { it.from == "FH2" && it.to == "B1" }
        assertEquals(10.0, fb.distance, 0.001)
        assertEquals(270.0, b.shots.first { it.from == "B1" && it.to == "FH2" }.azimuth, 1e-9)
        assertTrue(ShotFlag.EXCLUDED in b.shots.first { it.from == "B1" && it.to == "B2" }.flags)
        // B1 to B2's backsight was stored already turned round (12 next to 10), so it comes in as read.
        assertEquals(192.0, b.shots.first { it.from == "B2" && it.to == "B1" }.azimuth, 1e-9)
        assertEquals(-2.0, b.shots.first { it.from == "B2" && it.to == "B1" }.clino, 1e-9)
        // B2 to B3 has only a backsight.
        val only = b.shots.filter { it.from == "B3" && it.to == "B2" || it.from == "B2" && it.to == "B3" }
        assertEquals(listOf("B3" to "B2"), only.map { it.from to it.to })
        assertEquals(200.0, only.single().azimuth, 1e-9)
    }

    @Test
    fun topoDroidArchive() {
        val zip = topoDroidZip()
        assertEquals(ImportFormat.TOPODROID, SurveyImport.detect("Upper_Passage.zip", zip))
        val imp = SurveyImport.read("Upper_Passage.zip", zip).surveys.single()
        assertEquals("Upper Passage", imp.info.name)
        assertEquals(LocalDate.of(2026, 12, 21), imp.info.date)
        assertEquals("Sam Ortiz Lee Park", imp.info.team)
        assertEquals(2.5, imp.info.declination!!, 1e-9)
        assertEquals(Lengths.FEET, imp.info.lengthUnit)
        assertTrue(imp.info.comment.startsWith("wet \"crawl\""))
        // The three shots of 0-1 come in as three shots of that leg.
        val legs01 = imp.shots.filter { it.from == "0" && it.to == "1" }
        assertEquals(3, legs01.size)
        assertEquals(7.74 / Lengths.METRES_PER_FOOT, legs01[0].distance, 1e-3)
        assertEquals("right", legs01[0].extend)
        // A splay with only a To station points the other way from that station.
        val rev = imp.shots.first { it.from == "1" && it.to == null }
        assertEquals(20.0, rev.azimuth, 0.01)
        assertEquals(-10.0, rev.clino, 0.01)
        assertTrue(ShotFlag.SURFACE in imp.shots.first { it.from == "1" && it.to == "2" }.flags)
        assertEquals(1, imp.shots.count { it.from == "1" && it.to == "2" }, "the deleted shot is left out")
        assertEquals("left", imp.shots.first { it.from == "1" && it.to == "2" }.extend)
        assertEquals(7, imp.shots.size, "the shot with no station is left out")
        assertTrue(imp.notes.any { "deleted" in it })
        assertTrue(imp.notes.any { "sketches" in it })
    }

    /** A TopoDroid archive written with TopoDroid's own line formats (DataHelper.dumpToFile). */
    private fun topoDroidZip(): ByteArray {
        val esc = '\u001b'
        val sql = StringBuilder()
        sql.append(String.format(Locale.US, "INSERT into %s values( %d, \"%s\", \"%s\", \"%s\", %.4f, \"%s\", \"%s\", %d, %d, %d, %d, %d, %d );\n",
            "surveys", 1, "Upper_Passage", "2026.12.21", "Sam Ortiz Lee Park", 2.5, "wet ${esc}crawl${esc}", "0", 0, 0, 1, 1766300000L, 0, 680280))
        fun shot(id: Int, from: String, to: String, d: Double, b: Double, c: Double, extend: Int, flag: Int, leg: Int, status: Int, comment: String = "") =
            sql.append(String.format(Locale.US,
                "INSERT into %s values( %d, %d, \"%s\", \"%s\", %.3f, %.2f, %.2f, %.2f, %.2f, %.2f, %.2f, %d, %d, %d, %d, \"%s\", %d, %d, %d, %.2f, \"%s\", %d, %d, %d, %d, %d, %d, %d, %d );\n",
                "shots", 1, id, from, to, d, b, c, 0.0, 1.0, 1.0, 60.0, extend, flag, leg, status, comment, 0, 1766300000L + id, 0, 0.0, "", 0, 0, 0, 0, 0, 0, id, 1766300000L + id))
        shot(1, "0", "", 1.2, 300.0, 0.0, 1, 0, 0, 0)
        shot(2, "0", "1", 7.74, 40.0, -5.0, 1, 0, 0, 0)
        shot(3, "", "", 7.75, 40.2, -5.1, 1, 0, 1, 0)
        shot(4, "", "", 7.73, 39.8, -4.9, 1, 0, 1, 0)
        shot(5, "", "1", 2.0, 200.0, 10.0, 1, 0, 0, 0)
        shot(6, "1", "2", 9.0, 80.0, 3.0, 1, 0, 0, 1)
        shot(7, "1", "2", 9.51, 80.0, 3.0, -1, 1, 0, 0)
        shot(8, "", "", 3.3, 10.0, 0.0, 1, 0, 0, 0)
        shot(9, "2", "", 1.1, 170.0, 0.0, 1, 0, 0, 0)
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("manifest")); z.write("6.2.80 680280\n55\nUpper_Passage\n2026.12.21\n".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("survey.sql")); z.write(sql.toString().toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("Upper_Passage-1p.tdr")); z.write(ByteArray(10)); z.closeEntry()
        }
        return out.toByteArray()
    }

    @Test
    fun importMakesANewSurveyAndNeverOverwrites() {
        val library = library()
        val existing = sample(Lengths.FEET, library)
        val before = File(existing.folder, SurveyFolder.LOG).readBytes()
        val imp = SurveyImport.read("x.svx", SurveyExport.bytes(ExportFormat.SURVEX, existing.info, existing.shots, "t")).surveys.single()
        val one = library.importSurvey(imp, "imported from Survex")
        val two = library.importSurvey(imp, "imported from Survex")
        assertEquals(setOf("Upper-Passage", "Upper-Passage-2", "Upper-Passage-3"), library.list().map { it.folder.name }.toSet())
        assertTrue(before.contentEquals(File(existing.folder, SurveyFolder.LOG).readBytes()), "the existing survey is untouched")
        for (dir in listOf(one, two)) {
            val s = library.open(dir)
            assertTrue(s.check.isClean, s.check.problems.toString())
            assertEquals(live(existing).size, s.shots.size)
            assertTrue(s.shots.all { it.source == "imported from Survex" && it.kind == ShotKind.MANUAL })
            assertEquals(1, s.shots.count { ShotFlag.EXCLUDED in it.flags })
            // survey.svx is written and matches the shots, so nothing needs rewriting on open.
            assertTrue(File(dir, SurveyFolder.SVX).exists())
            assertTrue(!s.refreshSvxIfStale())
            // Survex for the imported survey matches Survex for the original, apart from the header.
            assertEquals(SvxWriter.write(existing.info.copy(comment = s.info.comment), existing.shots, "t").lines().drop(3),
                SvxWriter.write(s.info, s.shots, "t").lines().drop(3))
        }
        // No hidden folders are left behind or listed.
        assertTrue(library.root.listFiles()!!.none { it.name.startsWith(".import") })
    }

    @Test
    fun aHalfWrittenImportIsNeverListed() {
        val library = library()
        val hidden = File(library.root, ".import-20261222-000000-000-1")
        SurveyFolder.create(hidden, SurveyInfo("Half"))
        assertTrue(library.list().isEmpty())
    }

    @Test
    fun formatsAreFoundByNameOrContent() {
        assertEquals(ImportFormat.SURVEX, SurveyImport.detect("trip.txt", "; x\n*begin a\n1 2 3 4 5\n*end a\n".toByteArray()))
        assertEquals(ImportFormat.COMPASS, SurveyImport.detect("trip.txt", "CAVE\r\nSURVEY NAME: A\r\n".toByteArray()))
        assertEquals(ImportFormat.TOPODROID, SurveyImport.detect("archive", topoDroidZip()))
        assertNull(SurveyImport.detect("notes.txt", "hello".toByteArray()))
        assertFailsWith<ImportException> { SurveyImport.read("notes.txt", "hello".toByteArray()) }
        assertFailsWith<ImportException> { SurveyImport.read("empty.svx", "*begin a\n*end a\n".toByteArray()) }
        val notTopo = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> z.putNextEntry(ZipEntry("a.txt")); z.closeEntry() } }.toByteArray()
        val e = assertFailsWith<ImportException> { SurveyImport.read("photos.zip", notTopo) }
        assertTrue("survey.sql" in e.message!!)
        // A Compass file written in the Windows character set still reads.
        val dat = "CAVE \u00c9\r\nSURVEY NAME: A\r\nSURVEY DATE: 1 2 2003\r\nSURVEY TEAM:\r\n\r\nDECLINATION: 0  FORMAT: DDDDLUDRLADNF\r\n\r\nFROM TO\r\n\r\nA1 A2 10 0 0 1 1 1 1\r\n"
        assertEquals("CAVE \u00c9", SurveyImport.read("a.dat", dat.toByteArray(charset("windows-1252"))).surveys.single().info.cave)
    }

    /** Runs cavern on [file] and gives each station's place relative to A0, in metres. */
    private fun positions(file: File): Map<String, Img3d.Point> {
        val work = Files.createTempDirectory("run").toFile()
        val input = File(work, "survey.svx")
        file.copyTo(input)
        val p = ProcessBuilder(exe.path, input.name).directory(work).redirectErrorStream(true)
        p.environment()["SURVEXLIB"] = lib.absolutePath
        val proc = p.start()
        val log = proc.inputStream.bufferedReader().readText()
        assertTrue(proc.waitFor(60, TimeUnit.SECONDS))
        assertEquals(0, proc.exitValue(), "cavern failed on ${file.path}:\n$log")
        val img = Img3d.read(File(work, "survey.3d").readBytes())
        val byName = img.stations.map { it.label.substringAfterLast('.') to it.at }.filter { it.first.isNotEmpty() }.toMap()
        val origin = byName.getValue("A0")
        return byName.mapValues { (_, q) -> Img3d.Point(q.x - origin.x, q.y - origin.y, q.z - origin.z) }
    }
}
