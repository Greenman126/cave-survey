package cavesurvey.core.survex

import cavesurvey.core.store.RecordResult
import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyLibrary
import cavesurvey.core.plot.SimpleTraverse
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs the real cavern, built for this computer by :core:buildHostCavern. Skipped if it isn't there. */
class CavernTest {
    private val exe = File(System.getProperty("cavern.exe") ?: "build/cavern-host/cavern")
    private val lib = File(System.getProperty("survex.lib") ?: "../survex/assets/survex")
    private val info = SurveyInfo("Test Cave", date = LocalDate.of(2026, 12, 21))
    private var nextId = 1L

    private fun cavern(timeout: Long = 60_000, executable: File = exe): Cavern {
        val work = Files.createTempDirectory("cavern-work").toFile()
        return Cavern(executable, lib, work, timeout)
    }

    private fun needCavern() = assumeTrue(exe.canExecute(), "cavern not built for this computer: ${exe.path}")

    private fun shot(from: String, to: String?, d: Double, az: Double, inc: Double, flags: Set<ShotFlag> = emptySet()) =
        Shot(nextId++, Instant.parse("2026-12-21T14:00:00Z"), ShotKind.MANUAL, from, to, d, az, inc, null, null, null,
            null, flags, null, false)

    /** A square loop whose last leg is 0.2 m long, plus a splay and a side passage. */
    private fun loop() = listOf(
        shot("1", "2", 10.0, 0.0, 0.0),
        shot("2", "3", 10.0, 90.0, 0.0),
        shot("3", "4", 10.0, 180.0, 0.0),
        shot("4", "1", 10.2, 270.0, 0.0),
        shot("2", null, 1.5, 45.0, 10.0),
        shot("3", "3a", 4.0, 120.0, -30.0),
    )

    @Test
    fun aLoopIsClosedAndReported() {
        needCavern()
        val r = cavern().process(info, loop())
        assertTrue(r.processed, r.problem ?: r.log)
        assertNull(r.problem)
        assertEquals(setOf("1", "2", "3", "4", "3a"), r.stations.keys, r.log + "\nSTATIONS " + r.stations + " FIXED " + r.fixedStation)
        assertEquals("1", r.fixedStation)
        assertEquals(1, r.loops.size)
        val l = r.loops.single()
        assertEquals(listOf("1", "2", "3", "4", "1"), l.stations)
        assertEquals(4, l.legs)
        assertEquals(40.2, l.length, 0.01)
        assertEquals(0.2, l.moved, 0.01)
        assertEquals(0.5, l.percent!!, 0.01)
        assertTrue(r.summary.any { it.startsWith("There is 1 loop") }, r.summary.toString())
        assertTrue(r.errors.isEmpty())

        // Cavern spreads the miss over the loop: station 4 is no longer 10 m due east of 1.
        val four = r.stations["4"]!!
        assertTrue(abs(four.x - 10.0) > 0.01, "station 4 at $four")

        val layout = CavernLayout(r).layout(info, loop())
        assertEquals(CavernLayout.METHOD, layout.method)
        assertEquals(1, layout.misclosures.size)
        assertEquals("1", layout.misclosures[0].from)
        assertEquals("4", layout.misclosures[0].to)
        assertEquals(0.005, layout.misclosures[0].relative, 0.0005)
        assertEquals(5, layout.legs.size)
        assertEquals(1, layout.splays.size)
        val traverse = SimpleTraverse.layout(info, loop())
        assertTrue(abs(layout.stations["4"]!!.at.x - traverse.stations["4"]!!.at.x) > 0.01)
    }

    @Test
    fun theSurveyFolderIsNeverTouched() {
        needCavern()
        val lib = SurveyLibrary(Files.createTempDirectory("lib").toFile())
        val s = lib.create(info)
        for (x in loop()) {
            assertTrue(s.record(ShotKind.MANUAL, x.distance, x.azimuth, x.clino, from = x.from!!, to = x.to) is RecordResult.Saved)
        }
        val before = snapshot(s.folder)
        val c = cavern()
        val r = c.process(s.info, s.shots)
        assertTrue(r.processed, r.log)
        assertEquals(before, snapshot(s.folder))
        assertEquals(emptyList(), c.workRoot.listFiles()!!.map { it.name }, "run folder left behind")
    }

    private fun snapshot(dir: File): Map<String, String> =
        dir.walkTopDown().filter { it.isFile }.associate {
            it.relativeTo(dir).path to (it.length().toString() + ":" + it.readBytes().contentHashCode() + ":" + it.lastModified())
        }

    @Test
    fun anErrorPointsAtItsShot() {
        needCavern()
        val shots = listOf(
            shot("1", "2", 10.0, 0.0, 0.0),
            shot("2", "2", 5.0, 0.0, 0.0), // a typing slip: from and to the same station
            shot("3", "4", 5.0, 0.0, 0.0),
        )
        val r = cavern().process(info, shots)
        assertFalse(r.processed)
        val e = r.errors.firstOrNull()
        assertNotNull(e, r.log)
        assertEquals(shots[1].id, e.shotId, r.log)
        assertTrue("(\"2\")" in e.text, "station shown as typed: ${e.text}")
        assertNull(r.problem, "errors are reported as messages, not as a failure to run")
        val layout = CavernLayout(r).layout(info, shots)
        assertTrue(layout.method.startsWith(SimpleTraverse.METHOD), layout.method)
    }

    @Test
    fun namesSurvexWouldMergeStayApart() {
        needCavern()
        val shots = listOf(
            shot("1.2", "1_2", 10.0, 0.0, 0.0),
            shot("1_2", "pit top", 5.0, 90.0, 0.0),
        )
        val r = cavern().process(info, shots)
        assertTrue(r.processed, r.log)
        assertEquals(setOf("1.2", "1_2", "pit top"), r.stations.keys)
        assertEquals(10.0, r.stations["1_2"]!!.y - r.stations["1.2"]!!.y, 0.01)
    }

    @Test
    fun unitsAndDeclinationMatchTheTraverse() {
        needCavern()
        val feetGrads = info.copy(lengthUnit = "feet", angleUnit = "grads", declination = 12.5)
        val shots = listOf(
            shot("A", "B", 30.0, 50.0, -10.0),
            shot("B", "C", 12.5, 310.0, 20.0),
            shot("C", "D", 40.0, 200.0, 0.0),
        )
        val r = cavern().process(feetGrads, shots)
        assertTrue(r.processed, r.log)
        val traverse = SimpleTraverse.layout(feetGrads, shots)
        val origin = r.stations["A"]!!
        for (name in listOf("B", "C", "D")) {
            val c = r.stations[name]!!
            val t = traverse.stations[name]!!.at
            assertEquals(t.x, c.x - origin.x, 0.02, name)
            assertEquals(t.y, c.y - origin.y, 0.02, name)
            assertEquals(t.z, c.z - origin.z, 0.02, name)
        }
    }

    @Test
    fun aSeparatePieceKeepsItsTraversePosition() {
        needCavern()
        val shots = listOf(
            shot("1", "2", 10.0, 0.0, 0.0),
            shot("x", "y", 5.0, 90.0, 0.0),
        )
        val r = cavern().process(info, shots)
        assertTrue(r.processed, r.log)
        assertTrue(r.warnings.isNotEmpty(), r.log)
        val layout = CavernLayout(r).layout(info, shots)
        assertEquals(setOf("1", "2", "x", "y"), layout.stations.keys)
        assertEquals(2, layout.legs.size)
        assertTrue(layout.notes.any { "couldn't place" in it }, layout.notes.toString())
    }

    @Test
    fun aResultIsOnlyUsedForTheShotsItWasMadeFrom() {
        needCavern()
        val r = cavern().process(info, loop())
        val more = loop() + shot("3a", "3b", 2.0, 0.0, 0.0)
        val layout = CavernLayout(r).layout(info, more)
        assertTrue(layout.method.startsWith(SimpleTraverse.METHOD), layout.method)
        assertTrue("3b" in layout.stations)
    }

    @Test
    fun aResultMatchesItsShotsWhateverTheAppVersion() {
        needCavern()
        val c = Cavern(exe, lib, Files.createTempDirectory("cavern-work").toFile(), appVersion = "0.1.0")
        val r = c.process(info, loop())
        assertTrue(r.isFor(info, loop()))
        assertFalse(r.isFor(info.copy(declination = 3.0), loop()))
        assertEquals(CavernLayout.METHOD, CavernLayout(r).layout(info, loop()).method)
    }

    @Test
    fun commentsAndSplaysNeedNoNewRun() {
        needCavern()
        val c = cavern()
        val shots = loop()
        val r = c.process(info, shots)
        assertTrue(r.processed, r.log)
        val commented = shots.map { if (it.to == "3") it.copy(comment = "squeeze; wet") else it }
        val moreSplays = shots + shot("4", null, 2.0, 10.0, 5.0) + shot("1", "", 1.0, 0.0, 0.0)
        val excluded = shots + shot("4", "1", 50.0, 0.0, 0.0, flags = setOf(ShotFlag.EXCLUDED))
        assertTrue(r.isFor(info, commented))
        assertTrue(r.isFor(info, moreSplays))
        assertTrue(r.isFor(info, excluded))
        assertEquals(c.input(info, shots), c.input(info, moreSplays))
        // The plot still draws the new splays, from cavern's station positions.
        assertEquals(3, CavernLayout(r).layout(info, moreSplays).splays.size)
        // A leg change, a new leg, a deleted leg or new settings do need a run.
        assertFalse(r.isFor(info, shots.map { if (it.to == "3") it.copy(distance = 10.5) else it }))
        assertFalse(r.isFor(info, shots + shot("3a", "3b", 2.0, 0.0, 0.0)))
        assertFalse(r.isFor(info, shots.map { if (it.to == "3a") it.copy(deleted = true) else it }))
        assertFalse(r.isFor(info.copy(lengthUnit = "feet"), shots))
    }

    @Test
    fun theFullSvxCanStillBeGivenToCavern() {
        needCavern()
        val c = Cavern(exe, lib, Files.createTempDirectory("cavern-work").toFile(), legsOnly = false)
        val r = c.process(info, loop())
        assertTrue(r.processed, r.log)
        assertFalse(r.legsOnly)
        assertEquals(1, r.loops.size)
        assertTrue(r.isFor(info, loop()))
        assertFalse(r.isFor(info, loop() + shot("4", null, 2.0, 10.0, 5.0)))
        assertEquals(CavernLayout.METHOD, CavernLayout(r).layout(info, loop()).method)
    }

    /**
     * A large cave: a 2,500-leg main passage and 100 side passages of 25 legs that rejoin it,
     * 5,000 legs and 100 loops. (A maze where every station is a junction is far slower:
     * Survex's work grows with the cube of the junctions. A 30 by 30 grid took 5 s on a desktop.)
     */
    @Test
    fun aLargeSurveyIsQuick() {
        needCavern()
        val rnd = java.util.Random(1)
        val shots = ArrayList<Shot>()
        var k = 0
        val main = arrayListOf("s0")
        var prev = "s0"
        repeat(2500) {
            val s = "s${++k}"
            shots += shot(prev, s, 4 + rnd.nextDouble() * 3, rnd.nextDouble() * 360, rnd.nextDouble() * 40 - 20)
            main += s
            prev = s
        }
        repeat(100) {
            var p = main[rnd.nextInt(main.size)]
            val end = main[rnd.nextInt(main.size)]
            repeat(24) {
                val s = "s${++k}"
                shots += shot(p, s, 4 + rnd.nextDouble() * 3, rnd.nextDouble() * 360, rnd.nextDouble() * 40 - 20)
                p = s
            }
            shots += shot(p, end, 5.0, rnd.nextDouble() * 360, 0.0)
        }
        val r = cavern().process(info, shots)
        assertTrue(r.processed, r.log.takeLast(2000))
        assertEquals(k + 1, r.stations.size)
        assertTrue(r.loops.isNotEmpty())
        println("Large survey: ${shots.size} legs, ${r.loops.size} loop traverses, cavern took ${r.millis} ms")
        assertTrue(r.millis < 30_000, "took ${r.millis} ms")
    }

    @Test
    fun aMissingProgramIsReportedNotThrown() {
        val r = cavern(executable = File("/nonexistent/cavern")).process(info, loop())
        assertFalse(r.processed)
        assertNotNull(r.problem)
        assertTrue(CavernLayout(r).layout(info, loop()).method.startsWith(SimpleTraverse.METHOD))
    }

    @Test
    fun aHungProgramIsStopped() {
        val fake = fakeCavern("sleep 30")
        val started = System.nanoTime()
        val r = cavern(timeout = 1000, executable = fake).process(info, loop())
        val took = (System.nanoTime() - started) / 1_000_000
        assertTrue(r.timedOut)
        assertFalse(r.processed)
        assertNotNull(r.problem)
        assertTrue(took < 15_000, "took $took ms")
    }

    @Test
    fun aCrashingProgramIsReportedNotThrown() {
        val fake = fakeCavern("echo 'half a line'; kill -SEGV $$")
        val r = cavern(executable = fake).process(info, loop())
        assertFalse(r.processed)
        assertNotNull(r.problem)
        assertTrue("half a line" in r.log)
    }

    @Test
    fun aDamaged3dFileIsReportedNotThrown() {
        val fake = fakeCavern("printf 'Survex 3D Image File\\nv8\\nTitle\\n@0\\n\\0\\200' > survey.3d; exit 0")
        val r = cavern(executable = fake).process(info, loop())
        assertFalse(r.processed)
        assertNotNull(r.problem)
    }

    private fun fakeCavern(body: String): File {
        assumeTrue(File("/bin/sh").exists(), "needs a POSIX shell")
        val dir = Files.createTempDirectory("fake").toFile()
        val f = File(dir, "cavern")
        f.writeText("#!/bin/sh\n$body\n")
        f.setExecutable(true)
        return f
    }
}
