package cavesurvey.core.live

import cavesurvey.core.LogEntry
import cavesurvey.core.ShotKind
import cavesurvey.core.store.ShotLog
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import cavesurvey.core.instrument.Bric4
import cavesurvey.core.instrument.Cancellable
import cavesurvey.core.instrument.Bric4Assembler
import cavesurvey.core.instrument.Bric4Driver
import cavesurvey.core.instrument.Command
import cavesurvey.core.instrument.DriverLoop
import cavesurvey.core.instrument.InstrumentRegistry
import cavesurvey.core.instrument.LinkState
import cavesurvey.core.instrument.SaveOutcome
import cavesurvey.core.instrument.SimulatedBric4

/** A driver loop with pretend time, stepped by the test. */
class ManualLoop : DriverLoop {
    private data class Timed(val at: Long, val seq: Int, val task: () -> Unit, var cancelled: Boolean = false)
    private val queue = ArrayList<Timed>()
    private var seq = 0
    var now = 0L
        private set

    override fun post(task: () -> Unit) { queue += Timed(now, seq++, task) }
    override fun postDelayed(ms: Long, task: () -> Unit): Cancellable {
        val t = Timed(now + ms, seq++, task)
        queue += t
        return Cancellable { t.cancelled = true }
    }

    /** Runs everything due now, including what those tasks post. */
    fun runDue() {
        while (true) {
            val next = queue.filter { !it.cancelled && it.at <= now }.minWithOrNull(compareBy({ it.at }, { it.seq })) ?: break
            queue.remove(next)
            next.task()
        }
        queue.removeAll { it.cancelled }
    }

    fun advance(ms: Long) {
        val end = now + ms
        while (true) {
            runDue()
            val next = queue.filter { !it.cancelled && it.at <= end }.minOfOrNull { it.at } ?: break
            now = next
        }
        now = end
        runDue()
    }
}

class Bric4DriverTest {
    private val dir: File = Files.createTempDirectory("bric4").toFile().resolve("s")
    private val survey = SurveyFolder.create(dir, SurveyInfo("BRIC4 test", LocalDate.parse("2026-12-22")))
    private val loop = ManualLoop()
    private val sim = SimulatedBric4("BRIC4_1234")
    private val notices = ArrayList<String>()
    private val states = ArrayList<LinkState>()
    /** Shot numbers in the order the host reported them saved; each was on disk at that moment. */
    private val savedOnDisk = ArrayList<Long>()
    private val host = SurveyInstrumentHost(survey,
        onRecorded = { r ->
            if (r.outcome == SaveOutcome.SAVED) {
                val idx = r.shot!!.index!!
                // The save has returned: the reading must already be in shots.log on disk.
                val onDisk = ShotLog(File(dir, SurveyFolder.LOG)).read().entries
                    .filterIsInstance<LogEntry.Reading>().any { it.index == idx && it.source == "bric4-1234" }
                assertTrue(onDisk, "shot $idx reported saved before it was in shots.log")
                savedOnDisk += idx
            }
        },
        stateChanged = { states += it },
        notice = { notices += it })
    private val driver = Bric4Driver("BRIC4_1234", sim, host, loop)

    private fun connect() { driver.connect(); loop.runDue() }
    private fun shoot(scan: Boolean = false) { sim.takeShot(scan); loop.runDue() }
    private fun reopened() = SurveyFolder.open(dir)

    @Test
    fun threeMatchingShotsMakeALegAndScansAreSplays() {
        connect()
        assertEquals(LinkState.Connected("BRIC4_1234"), driver.state)
        shoot(); shoot()
        assertTrue(survey.shots.all { it.isSplay && it.from == "0" }, "first two shots wait as splays")
        shoot()
        val legs = survey.shots.filter { it.isLeg }
        assertEquals(3, legs.size)
        assertTrue(legs.all { it.from == "0" && it.to == "1" })
        shoot(scan = true); shoot(scan = true)
        val scans = survey.shots.filter { it.kind == ShotKind.SCAN }
        assertEquals(2, scans.size)
        assertTrue(scans.all { it.isSplay && it.from == "1" }, "scans are splays from the new station")
        // Reopening from disk gives the same shots, with the BRIC4's numbers, source and packets.
        val again = reopened().shots
        assertEquals(listOf(1L, 2, 3, 4, 5), again.map { it.index })
        assertTrue(again.all { it.source == "bric4-1234" && it.raw != null && it.roll != null })
        assertEquals(3, again.count { it.isLeg && it.to == "1" })
    }

    @Test
    fun aShotThatDisagreesStaysASplayAndStartsANewRun() {
        connect()
        shoot(); shoot()
        sim.aim = Triple(9.0, 200.0, 5.0)
        shoot()
        assertTrue(survey.shots.none { it.isLeg }, "no leg from disagreeing shots")
        shoot(); shoot()
        val legs = survey.shots.filter { it.isLeg }
        assertEquals(listOf(3L, 4L, 5L), legs.map { it.index }, "the three agreeing shots make the leg")
        assertEquals(2, survey.shots.count { it.isSplay })
    }

    @Test
    fun aLostShotIsFetchedFromMemoryAndNothingIsStoredTwice() {
        connect()
        repeat(4) { shoot() }
        sim.dropOnce += 5L
        shoot()                     // shot 5 never arrives
        shoot()                     // shot 6 shows the gap, so the driver asks the BRIC4's memory
        loop.advance(10_000)
        val idx = reopened().shots.mapNotNull { it.index }
        assertEquals((1L..6L).toList(), idx.sorted(), "every shot stored")
        assertEquals(idx.size, idx.toSet().size, "nothing stored twice")
        assertTrue(sim.writes.any { it.first == Bric4.LAST_TIME }, "memory was asked")
        assertTrue(notices.none { "didn't arrive" in it }, "no warning once the gap is filled: $notices")
    }

    @Test
    fun shotsTakenWhileTheLinkWasDownArriveAfterReconnecting() {
        connect()
        repeat(3) { shoot() }
        sim.dropLink()
        loop.runDue()
        assertTrue(driver.state is LinkState.Reconnecting)
        sim.failOpens = 2           // out of range for the next two tries
        repeat(4) { sim.takeShot() } // taken on the instrument meanwhile
        loop.advance(30_000)
        assertEquals(LinkState.Connected("BRIC4_1234"), driver.state)
        assertEquals((1L..7L).toList(), reopened().shots.mapNotNull { it.index }.sorted())
        assertEquals(listOf(1L, 2, 3, 4, 5, 6, 7), savedOnDisk)
    }

    @Test
    fun aLongDropWaitsInTheBackgroundAndReconnectsWhenBackInRange() {
        connect()
        repeat(3) { shoot() }
        sim.dropLink()
        loop.runDue()
        sim.failOpens = 1_000        // out of range for a long time
        loop.advance(20_000)
        // The quick tries were made, then the driver waits for the BRIC4 in the background.
        assertEquals(1 + Bric4Driver.RETRY_MS.size, sim.directOpens, "first connect plus the quick tries")
        assertTrue(sim.isWaiting, "waiting in the background")
        assertTrue(driver.state is LinkState.Reconnecting)
        repeat(2) { sim.takeShot() } // taken on the instrument meanwhile
        sim.backInRange()
        loop.runDue()
        assertEquals(LinkState.Connected("BRIC4_1234"), driver.state)
        assertEquals((1L..5L).toList(), reopened().shots.mapNotNull { it.index }.sorted(), "shots taken while away arrive")
    }

    @Test
    fun aStalledBackgroundWaitIsFollowedByAQuickTry() {
        connect()
        sim.dropLink()
        loop.runDue()
        sim.failOpens = 1_000
        loop.advance(20_000)
        val direct = sim.directOpens
        val waits = sim.waitingOpens
        assertTrue(waits >= 1)
        // The background wait never connects (as when it stalls); a quick try follows within WAIT_MS.
        loop.advance(Bric4Driver.WAIT_MS + 1_000)
        assertEquals(direct + 1, sim.directOpens, "one quick try after the wait")
        assertTrue(sim.waitingOpens > waits, "then back to waiting")
        // And it connects once the BRIC4 answers.
        sim.failOpens = 0
        loop.advance(Bric4Driver.WAIT_MS + 5_000)
        sim.backInRange()
        loop.runDue()
        assertEquals(LinkState.Connected("BRIC4_1234"), driver.state)
    }

    @Test
    fun disconnectingEndsABackgroundWait() {
        connect()
        sim.dropLink()
        loop.runDue()
        sim.failOpens = 1_000
        loop.advance(20_000)
        assertTrue(sim.isWaiting)
        driver.disconnect()
        loop.runDue()
        assertFalse(sim.isWaiting, "the wait is closed")
        val opens = sim.directOpens + sim.waitingOpens
        loop.advance(5 * Bric4Driver.WAIT_MS)
        assertEquals(opens, sim.directOpens + sim.waitingOpens, "no more tries after Disconnect")
        assertEquals(LinkState.Off, driver.state)
    }

    @Test
    fun aGapTheMemoryCannotFillIsReported() {
        connect()
        repeat(2) { shoot() }
        sim.dropOnce += 3L
        sim.takeShot()
        sim.memory.removeAll { it.index == 3L }   // as if the memory had been cleared
        shoot()
        loop.advance(10_000)
        assertTrue(notices.any { it.startsWith("BRIC4 shot 3 didn't arrive") }, notices.toString())
    }

    @Test
    fun repeatedPacketsAndLaserFailuresAreHandled() {
        connect()
        sim.repeatPrimary = true
        shoot()
        assertEquals(1, survey.shots.size, "a repeated primary packet is one reading")
        sim.takeShot(errors = listOf(8)); loop.runDue()
        assertEquals(1, survey.shots.size, "a failed laser shot is not stored")
        assertTrue(notices.any { "too little laser light came back" in it })
        sim.takeShot(errors = listOf(6)); loop.runDue()
        val warned = survey.shots.last()
        assertEquals("BRIC4 warning: the two magnetometers disagree (1.50)", warned.comment)
    }

    @Test
    fun theAppNeverSendsClearMemoryAndCommandsNeedALink() {
        assertFalse(driver.send(Command.SHOT), "no link yet")
        connect()
        assertTrue(driver.send(Command.SHOT)); loop.runDue()
        assertTrue(driver.send(Command.SCAN)); loop.runDue()
        assertEquals(2, survey.shots.size)
        assertTrue(sim.writes.none { String(it.second, Charsets.US_ASCII) == "clear memory" })
        driver.disconnect(); loop.runDue()
        assertEquals(LinkState.Off, driver.state)
        assertFalse(sim.isOpen)
    }

    @Test
    fun catchUpAsksForShotsAfterTheNewestSavedOne() {
        connect()
        repeat(3) { shoot() }
        val newest = sim.memory.last().time
        driver.disconnect(); loop.runDue()
        sim.writes.clear()
        connect()
        val ask = sim.writes.single { it.first == Bric4.LAST_TIME }.second
        assertEquals(12, ask.size)
        assertEquals(newest, Bric4.time(ask))
        assertTrue(ask.copyOfRange(8, 12).all { it == 0x30.toByte() })
    }

    @Test
    fun aFreshSurveyDoesNotPullInOldMemory() {
        repeat(5) { sim.takeShot() }  // yesterday's shots in the instrument
        connect()
        assertNull(sim.writes.firstOrNull { it.first == Bric4.LAST_TIME })
        assertTrue(survey.shots.isEmpty())
        shoot()
        assertEquals(listOf(6L), survey.shots.map { it.index })
    }

    @Test
    fun packetsDecodeAsTheyWereWritten() {
        val t = java.time.LocalDateTime.of(2026, 12, 22, 14, 3, 12, 340_000_000)
        val p = Bric4.primary(Bric4.encodePrimary(t, 4.312, 231.4, -12.6))
        assertEquals(t, p.time)
        assertEquals(4.312, p.distance, 1e-5)
        val m = Bric4.meta(Bric4.encodeMeta(57, -60.0, 12.0, true))
        assertEquals(57, m.index); assertTrue(m.scan)
        val problems = Bric4.problems(Bric4.encodeErrors(5, 9))
        assertEquals(listOf(5, 9), problems.map { it.code })
        assertNotNull(Bric4Assembler.timeFromRaw(Bric4Assembler.hex(Bric4.encodePrimary(t, 1.0, 2.0, 3.0)) + ".00"))
        assertEquals("bric4-1234", Bric4Driver.sourceFor("BRIC4_1234"))
        assertEquals("BRIC4 shots 3 to 5, 9", Bric4Driver.describe(listOf(9L, 3, 4, 5)))
        assertNotNull(InstrumentRegistry.identify("BRIC4_0042"))
        assertNull(InstrumentRegistry.identify("DistoX-1234"))
    }
}

class Bric4RestartTest {
    private val dir: File = Files.createTempDirectory("bric4r").toFile().resolve("s")
    init { SurveyFolder.create(dir, SurveyInfo("Restart", LocalDate.parse("2026-12-22"))) }
    private val memory = ArrayList<SimulatedBric4.Shot>()

    /** One run of the app: a fresh survey object, driver and link to the same instrument. */
    private fun session(block: (SimulatedBric4, ManualLoop) -> Unit) {
        val survey = SurveyFolder.open(dir)
        val loop = ManualLoop()
        val sim = SimulatedBric4("BRIC4_R", memory)
        val host = SurveyInstrumentHost(survey, {}, {}, {})
        val d = Bric4Driver("BRIC4_R", sim, host, loop)
        d.connect(); loop.runDue()
        block(sim, loop)
        loop.advance(10_000)
    }

    private fun stored() = SurveyFolder.open(dir).shots.mapNotNull { it.index }.sorted()

    @Test
    fun aShotLostJustBeforeTheAppStoppedComesBackOnTheNextStart() {
        session { sim, loop -> repeat(3) { sim.takeShot(); loop.runDue() }; sim.dropOnce += 4; sim.takeShot() }
        session { _, _ -> }
        assertEquals(listOf(1L, 2, 3, 4), stored())
    }

    @Test
    fun aGapFoundJustBeforeTheAppStoppedIsFilledOnTheNextStart() {
        session { sim, loop ->
            repeat(3) { sim.takeShot(); loop.runDue() }
            sim.dropOnce += 4; sim.takeShot()
            sim.takeShot()   // shot 5 arrives and shows the gap; the app stops before the fetch is handled
        }
        session { sim, loop -> sim.takeShot(); loop.runDue() }
        assertEquals(listOf(1L, 2, 3, 4, 5, 6), stored())
    }
}

class Bric4LedgerTest {
    private val root: File = Files.createTempDirectory("bric4l").toFile()
    private val ledger = InstrumentLedger(File(root, "ledger.txt"))
    private val memory = ArrayList<SimulatedBric4.Shot>()

    private fun session(dir: File, shots: Int) {
        val survey = SurveyFolder.open(dir)
        val loop = ManualLoop()
        val sim = SimulatedBric4("BRIC4_L", memory)
        val d = Bric4Driver("BRIC4_L", sim, SurveyInstrumentHost(survey, {}, {}, {}, ledger), loop)
        d.connect(); loop.runDue()
        repeat(shots) { sim.takeShot(); loop.runDue() }
        loop.advance(10_000)
        d.disconnect(); loop.runDue()
    }

    @Test
    fun reopeningAnOlderSurveyDoesNotPullInAnotherSurveysShots() {
        val a = File(root, "a"); val b = File(root, "b")
        SurveyFolder.create(a, SurveyInfo("A", LocalDate.parse("2026-12-22")))
        SurveyFolder.create(b, SurveyInfo("B", LocalDate.parse("2026-12-22")))
        session(a, 3)
        session(b, 4)
        session(a, 1)
        assertEquals(listOf(1L, 2, 3, 8), SurveyFolder.open(a).shots.mapNotNull { it.index })
        assertEquals(listOf(4L, 5, 6, 7), SurveyFolder.open(b).shots.mapNotNull { it.index })
        // The ledger survives a restart of the app.
        assertEquals(a.path, InstrumentLedger(File(root, "ledger.txt")).lastSurvey("bric4-l"))
    }
}

class Bric4UnitsTest {
    @Test
    fun aFeetSurveyStoresFeetAndSurvexIsToldSo() {
        val dir = Files.createTempDirectory("bric4ft").toFile().resolve("s")
        val survey = SurveyFolder.create(dir, SurveyInfo("Feet", LocalDate.parse("2026-12-22"), lengthUnit = "feet"))
        val loop = ManualLoop()
        val sim = SimulatedBric4("BRIC4_FT")
        val d = Bric4Driver("BRIC4_FT", sim, SurveyInstrumentHost(survey, {}, {}, {}), loop)
        d.connect(); loop.runDue()
        repeat(3) { sim.takeShot(distance = 3.048, azimuth = 90.0, clino = 0.0); loop.runDue() }
        val shots = SurveyFolder.open(dir).shots
        assertTrue(shots.all { kotlin.math.abs(it.distance - 10.0) < 1e-3 }, shots.map { it.distance }.toString())
        assertEquals(3, shots.count { it.isLeg }, "the leg rule works in feet too")
        assertTrue(File(dir, SurveyFolder.SVX).readText().contains("*units tape feet"))
        // The instrument's own metres stay in the packets.
        assertEquals(3.048, Bric4.primary(Bric4Assembler.unhex(shots[0].raw!!.substringBefore('.'))!!).distance, 1e-4)
    }
}
