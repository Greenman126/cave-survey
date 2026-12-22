package cavesurvey.core.survex

import cavesurvey.core.Shot
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/** Survex with odd station names, damaged output files and runs side by side. */
class SurvexFuzzTest {
    private val r = Random(31)
    private val exe = File(System.getProperty("cavern.exe") ?: "build/cavern-host/cavern")
    private val lib = File(System.getProperty("survex.lib") ?: "../survex/assets/survex")
    private val info = SurveyInfo("Fuzz", LocalDate.parse("2026-12-21"))

    private fun survey(names: (Int) -> String, n: Int = 12): List<Shot> {
        var id = 1L
        val out = ArrayList<Shot>()
        fun add(f: String, t: String?, d: Double, az: Double, inc: Double) {
            out += Shot(id++, Instant.EPOCH, ShotKind.SHOT, f, t, d, az, inc, null, null, null, null, emptySet(), null, false)
        }
        for (i in 0 until n) {
            add(names(i), names(i + 1), r.nextDouble(1.0, 10.0), r.nextDouble(0.0, 360.0), r.nextDouble(-89.0, 89.0))
            if (i > 3 && i % 4 == 0) add(names(i), names(i - 3), r.nextDouble(5.0, 20.0), r.nextDouble(0.0, 360.0), 0.0)
            add(names(i), null, 2.0, r.nextDouble(0.0, 360.0), 0.0)
        }
        return out
    }

    @Test
    fun awkwardStationNamesRunOrSayWhy() {
        assumeTrue(exe.canExecute(), "cavern not built for this computer")
        val cavern = Cavern(exe, lib, Files.createTempDirectory("svxfuzz").toFile())
        val awkward = listOf("A 1", "1.2", "-x", "ünï", "洞", "a/b", "*begin", ";c", "a\"b", "_", "0", "UPPER", "upper", "x".repeat(200), "%", "a=b", "\\t")
        repeat(30) { round ->
            val shots = survey({ i -> awkward[(i * 7 + round) % awkward.size] + (i / awkward.size).let { if (it > 0) "$it" else "" } })
            val res = cavern.process(info, shots)
            assertTrue(res.processed || res.problem != null, "round $round: neither a result nor a reason")
            if (res.processed) {
                val names = shots.flatMap { listOfNotNull(it.from, it.to) }.toSet()
                assertTrue(res.stations.keys.all { it in names }, "round $round: stations came back under names the survey doesn't use: ${res.stations.keys - names}")
            }
        }
    }

    @Test
    fun twoRunsAtOnceInTheSameWorkFolderBothFinish() {
        assumeTrue(exe.canExecute(), "cavern not built for this computer")
        val work = Files.createTempDirectory("svxpair").toFile()
        val a = Cavern(exe, lib, work)
        val b = Cavern(exe, lib, work)
        val pool = Executors.newFixedThreadPool(4)
        val results = (0 until 24).map { i ->
            val c = if (i % 2 == 0) a else b
            val shots = survey({ "$it" }, n = 40 + i)
            pool.submit<SurvexResult> { c.process(info, shots) }
        }
        pool.shutdown(); assertTrue(pool.awaitTermination(5, TimeUnit.MINUTES))
        for ((i, f) in results.withIndex()) assertTrue(f.get().processed, "run $i failed: ${f.get().problem}")
    }

    @Test
    fun damaged3dFilesAreRefusedCleanly() {
        assumeTrue(exe.canExecute(), "cavern not built for this computer")
        val work = Files.createTempDirectory("svx3d").toFile()
        File(work, "s.svx").writeText(cavesurvey.core.formats.SvxWriter.write(info, survey({ "$it" }, n = 30)))
        val p = ProcessBuilder(exe.path, "s.svx").directory(work).redirectErrorStream(true)
        p.environment()["SURVEXLIB"] = lib.path
        p.start().apply { inputStream.readBytes(); waitFor(60, TimeUnit.SECONDS) }
        val good = File(work, "s.3d").readBytes()
        Img3d.read(good)
        repeat(5_000) {
            val bad = good.copyOf().also { b -> repeat(r.nextInt(1, 6)) { val i = r.nextInt(b.size); b[i] = r.nextInt(256).toByte() } }
                .let { if (r.nextInt(3) == 0) it.copyOf(r.nextInt(it.size)) else it }
            try { Img3d.read(bad) } catch (_: IOException) {} catch (e: Throwable) { fail("${e::class.simpleName}: ${e.message}", e) }
        }
    }

    @Test
    fun cavernMessagesOfAnyShapeAreRead() {
        val pieces = listOf("survey.svx:12: error: ", "warning: ", "info: ", "\n", ":", "12", "-", "1 - 2 = 3", "\n\n", "Original length", "%",
            "  2.34m ( 1 legs), moved   0.05m ( 0.02m/leg). Error   1.23%", "H: 1.0 V: 2.0", "abc", "\u0000")
        repeat(5_000) {
            val text = (0 until r.nextInt(0, 30)).joinToString("") { pieces.random(r) }
            try { CavernReport.messages(text, "survey.svx"); CavernReport.errFile(text) } catch (e: Throwable) { fail("${e::class.simpleName}: ${e.message}\n$text", e) }
        }
    }
}
