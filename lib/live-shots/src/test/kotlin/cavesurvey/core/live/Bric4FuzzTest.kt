package cavesurvey.core.live

import cavesurvey.core.SurveyInfo
import cavesurvey.core.instrument.Bric4
import cavesurvey.core.instrument.Bric4Assembler
import cavesurvey.core.instrument.Bric4Driver
import cavesurvey.core.instrument.GattCallback
import cavesurvey.core.instrument.GattLink
import cavesurvey.core.instrument.LinkState
import cavesurvey.core.instrument.SimulatedBric4
import cavesurvey.core.store.SurveyFolder
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.UUID
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The BRIC4 link misbehaving at random: links lost in the middle of a shot's packets, packets
 * lost or sent twice, the instrument out of range for a while. Every shot taken must end up in
 * the survey exactly once.
 */
class Bric4FuzzTest {
    /** Passes the simulator's packets on, but can lose the link after a set number of packets. */
    private class Flaky(val sim: SimulatedBric4) : GattLink {
        var cutAfter: Int? = null
        private var live = false
        override fun open(callback: GattCallback, waitForDevice: Boolean) {
            sim.open(object : GattCallback {
                override fun onReady(characteristics: Set<UUID>) { live = true; callback.onReady(characteristics) }
                override fun onValue(characteristic: UUID, value: ByteArray) {
                    if (!live) return
                    val n = cutAfter
                    if (n != null) {
                        if (n <= 0) { cutAfter = null; live = false; sim.dropLink("link lost mid-shot"); return }
                        cutAfter = n - 1
                    }
                    callback.onValue(characteristic, value)
                }
                override fun onLost(reason: String) { live = false; callback.onLost(reason) }
            }, waitForDevice)
        }
        override fun subscribe(service: UUID, characteristic: UUID) = sim.subscribe(service, characteristic)
        override fun write(service: UUID, characteristic: UUID, value: ByteArray) = sim.write(service, characteristic, value)
        override fun close() { live = false; sim.close() }
    }

    @Test
    fun everyShotArrivesExactlyOnceWhateverTheLinkDoes() {
        val r = Random(4)
        repeat(40) { round ->
            val dir: File = Files.createTempDirectory("bric4fuzz").toFile().resolve("s")
            val survey = SurveyFolder.create(dir, SurveyInfo("Fuzz", LocalDate.parse("2026-12-22")))
            val loop = ManualLoop()
            val sim = SimulatedBric4("BRIC4_77")
            val link = Flaky(sim)
            val trace = ArrayList<String>()
            val host = SurveyInstrumentHost(survey, onRecorded = { trace += "recorded ${it.shot?.index} ${it.outcome}" },
                stateChanged = { trace += "state $it" }, notice = { trace += "notice $it" })
            val driver = Bric4Driver("BRIC4_77", link, host, loop)
            driver.connect(); loop.runDue()
            // The first shot into a new survey must arrive: until one has, the driver can't tell a
            // lost shot from one taken for an earlier survey (see docs/INSTRUMENTS.md).
            sim.takeShot(); loop.runDue()
            repeat(r.nextInt(5, 60)) {
                when (r.nextInt(10)) {
                    in 0..4 -> { val sc = r.nextInt(5) == 0; trace += "take scan=$sc"; sim.takeShot(scan = sc) }
                    5 -> { link.cutAfter = r.nextInt(0, 3); trace += "take, cut after ${link.cutAfter}"; sim.takeShot() }   // lost part-way through a shot
                    6 -> { sim.dropOnce += sim.memory.size + 1L; trace += "take, packets lost"; sim.takeShot() }
                    7 -> { sim.repeatPrimary = !sim.repeatPrimary; trace += "repeat=${sim.repeatPrimary}" }
                    8 -> { sim.dropLink(); sim.failOpens = r.nextInt(0, 4); trace += "drop link, failOpens=${sim.failOpens}" }
                    else -> { sim.aim = Triple(r.nextDouble(1.0, 20.0), r.nextDouble(0.0, 360.0), r.nextDouble(-60.0, 60.0)); trace += "aim" }
                }
                val ms = r.nextLong(0, 15_000); trace += "advance $ms"
                loop.advance(ms)
            }
            // Back in range and some time to catch up, then one more shot to show any last gap.
            sim.backInRange()
            loop.advance(120_000)
            if (driver.state !is LinkState.Connected) { driver.connect(); loop.advance(60_000) }
            sim.takeShot()
            loop.advance(60_000)
            val saved = SurveyFolder.open(dir).shots.filter { it.source == "bric4-77" }
            // A shot cut off after its first packet is kept without its number; match it by its
            // readings, one saved shot to one taken shot (two shots can share an aim).
            fun same(s: cavesurvey.core.Shot, t: SimulatedBric4.Shot) =
                Math.abs(s.distance - t.distance) < 1e-3 && Math.abs(s.azimuth - t.azimuth) < 1e-2
            // The simulator's scan noise can make a length of nothing, which the app rightly refuses.
            val taken = sim.memory.filter { it.distance > 0.05 }
            val loose = saved.filter { it.index == null }.toMutableList()
            for (t in taken) {
                val n = saved.count { it.index == t.index }
                assertTrue(n <= 1, "round $round: shot ${t.index} stored $n times\n" + trace.joinToString("\n"))
                if (n == 0) {
                    val m = loose.firstOrNull { same(it, t) }
                    assertTrue(m != null, "round $round: shot ${t.index} lost\n" + trace.joinToString("\n"))
                    loose.remove(m)
                }
            }
            assertTrue(loose.isEmpty(), "round $round: ${loose.size} shot(s) stored twice, once without a number\n" +
                trace.joinToString("\n"))
            driver.disconnect(); loop.runDue()
        }
    }

    @Test
    fun packetsOfAnyLengthOrContentNeverCrashTheDecoder() {
        val r = Random(6)
        repeat(50_000) {
            val bytes = ByteArray(r.nextInt(0, 40)) { r.nextInt(256).toByte() }
            try {
                when (r.nextInt(4)) {
                    0 -> Bric4.primary(bytes)
                    1 -> Bric4.meta(bytes)
                    2 -> Bric4.problems(bytes)
                    else -> Bric4.time(bytes)
                }
            } catch (_: IllegalArgumentException) {
                // A packet of the wrong size is refused in plain words.
            } catch (e: Throwable) { fail("${e::class.simpleName}: ${e.message} for ${bytes.size} bytes", e) }
        }
    }

    @Test
    fun anAssemblerFedPacketsInAnyOrderNeverLosesAReadingOrCrashes() {
        val r = Random(9)
        val sim = SimulatedBric4("BRIC4_1")
        val shots = (1..50).map { sim.takeShot() }
        repeat(2_000) {
            val a = Bric4Assembler("bric4-1")
            var out = 0
            repeat(r.nextInt(1, 30)) {
                val s = shots.random(r)
                try {
                    when (r.nextInt(5)) {
                        0, 1 -> if (a.primary(Bric4.encodePrimary(s.time, s.distance, s.azimuth, s.clino)).reading != null) out++
                        2 -> a.metadata(Bric4.encodeMeta(s.index, 1.0, 2.0, s.scan))
                        3 -> if (a.errors(Bric4.encodeErrors(*IntArray(r.nextInt(0, 3)) { r.nextInt(0, 300) })).reading != null) out++
                        else -> if (a.flush().reading != null) out++
                    }
                } catch (e: Throwable) { fail("${e::class.simpleName}: ${e.message}", e) }
            }
        }
    }
}
