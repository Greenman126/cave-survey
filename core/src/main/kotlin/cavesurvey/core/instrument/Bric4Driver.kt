package cavesurvey.core.instrument

import java.util.UUID

/**
 * The BRIC4 driver. It connects over a [GattLink], turns packets into readings, gives each to
 * the [InstrumentHost] to save, and makes sure none goes missing:
 *
 *  - On every connect, and every reconnect after a drop, it asks the BRIC4 for all readings
 *    after the newest one already saved, so shots taken while the link was down come in.
 *  - When the shot numbers jump (a packet was lost on the way), it asks the same way.
 *  - A reading only counts as received once the host says it is on disk. One that could not
 *    be saved is fetched again from the BRIC4's memory next time.
 *  - Readings the BRIC4 sends twice are recognised by their shot number and stored once.
 *
 * The BRIC4 has no acknowledgement of its own to hold back: Bluetooth confirms an indication
 * before the app sees it. Its memory is what makes up for anything lost after that.
 *
 * Every method runs on [loop]'s thread.
 */
class Bric4Driver(
    override val deviceName: String,
    private val link: GattLink,
    private val host: InstrumentHost,
    private val loop: DriverLoop,
) : InstrumentDriver {

    override val source: String = sourceFor(deviceName)
    override val capabilities = setOf(Capability.SHOT, Capability.SCAN, Capability.LASER,
        Capability.POWER_OFF, Capability.MEMORY)

    private val assembler = Bric4Assembler(source)
    private var wanted = false
    @Volatile private var connected = false
    private var attempt = 0
    private var retryTimer: Cancellable? = null
    private var flushTimer: Cancellable? = null
    private var quietTimer: Cancellable? = null
    /** Bumped on every open, so callbacks from an older link are ignored. */
    private var generation = 0

    /** Highest shot number seen on this connection. */
    private var highest: Long? = null
    /** Shot numbers received (saved or already in the survey) since connecting. */
    private val received = HashSet<Long>()
    /** Shot numbers missing from the stream, waiting for the memory fetch to fill them. */
    private val missing = sortedSetOf<Long>()
    private var fetchedForGap = false

    var state: LinkState = LinkState.Off
        private set

    override fun connect() = loop.post {
        if (wanted) return@post
        wanted = true
        attempt = 0
        open()
    }

    override fun disconnect() = loop.post {
        wanted = false
        retryTimer?.cancel()
        finishWaiting()
        quietTimer?.cancel()
        generation++
        connected = false
        link.close()
        setState(LinkState.Off)
    }

    override fun send(command: Command): Boolean {
        if (!connected) return false
        loop.post { if (connected) link.write(Bric4.CTRL_SERVICE, Bric4.CTRL, Bric4.commandBytes(command)) }
        return true
    }

    override fun fetchMissed(): Boolean {
        if (!connected) return false
        loop.post { askForMemory(manual = true) }
        return true
    }

    private fun open() {
        val gen = ++generation
        connected = false
        highest = null
        received.clear()
        missing.clear()
        fetchedForGap = false
        setState(if (attempt == 0) LinkState.Connecting(deviceName) else state)
        link.open(object : GattCallback {
            override fun onReady(characteristics: Set<UUID>) = loop.post { if (gen == generation) ready(characteristics) }
            override fun onValue(characteristic: UUID, value: ByteArray) =
                loop.post { if (gen == generation) value(characteristic, value) }
            override fun onLost(reason: String) = loop.post { if (gen == generation) lost(reason) }
        })
    }

    private fun ready(chars: Set<UUID>) {
        val needed = listOf(Bric4.PRIMARY, Bric4.METADATA, Bric4.ERRORS)
        if (!chars.containsAll(needed)) {
            wanted = false
            generation++
            link.close()
            setState(LinkState.Failed(deviceName, "$deviceName doesn't offer the BRIC4 measurement service"))
            return
        }
        for (c in needed) link.subscribe(Bric4.MEAS_SERVICE, c)
        // Start from the survey's highest saved shot number, so a shot lost right after
        // connecting shows up as a gap.
        highest = host.lastSavedIndex(source)
        connected = true
        attempt = 0
        setState(LinkState.Connected(deviceName))
        askForMemory(manual = false)
    }

    private fun value(c: UUID, bytes: ByteArray) {
        val out = when (c) {
            Bric4.PRIMARY -> assembler.primary(bytes)
            Bric4.METADATA -> { assembler.metadata(bytes); Bric4Assembler.Out() }
            Bric4.ERRORS -> assembler.errors(bytes)
            else -> Bric4Assembler.Out()
        }
        handle(out)
        // A measurement missing its last packet is finished after a short wait.
        flushTimer?.cancel()
        if (assembler.waiting) flushTimer = loop.postDelayed(FLUSH_MS) { handle(assembler.flush()) }
        // Once packets stop, check whether a memory fetch filled the gaps.
        quietTimer?.cancel()
        if (missing.isNotEmpty()) quietTimer = loop.postDelayed(QUIET_MS) { checkGaps() }
    }

    private fun handle(out: Bric4Assembler.Out) {
        out.failed?.let { host.onNotice(it) }
        val r = out.reading ?: return
        val outcome = try { host.record(r) } catch (e: Exception) { SaveOutcome.NOT_SAVED_YET }
        val idx = r.index ?: return
        if (outcome == SaveOutcome.SAVED || outcome == SaveOutcome.ALREADY_HAD || outcome == SaveOutcome.SKIPPED) {
            received += idx
            missing.remove(idx)
            if (missing.isEmpty()) fetchedForGap = false
        }
        val top = highest
        if (top != null && idx > top + 1) {
            for (i in top + 1 until idx) if (i !in received) missing += i
            if (!fetchedForGap) {
                fetchedForGap = true
                // Ask from the last reading saved before the gap, not the one that showed it.
                askForMemory(manual = false, beforeIndex = missing.first())
            }
        }
        if (top == null || idx > top) highest = idx
    }

    private fun checkGaps() {
        if (missing.isEmpty()) return
        host.onNotice("${describe(missing)} didn't arrive and the BRIC4's memory didn't send " +
            (if (missing.size == 1) "it" else "them") + " again. Check the shots on the instrument.")
        // Numbers given up on count as handled, so a later gap fetches again.
        received += missing
        missing.clear()
        fetchedForGap = false
    }

    private fun askForMemory(manual: Boolean, beforeIndex: Long? = null) {
        val since = if (beforeIndex != null) host.lastSavedTime(source, beforeIndex) else host.catchUpTime(source)
        if (since == null) {
            if (beforeIndex != null) return
            if (manual) host.onNotice("Nothing to catch up on: this survey has no shots from $deviceName, " +
                "or $deviceName has been used for another survey since.")
            return
        }
        link.write(Bric4.MEAS_SERVICE, Bric4.LAST_TIME, Bric4.lastTimeRequest(since))
        if (manual) host.onNotice("Asked $deviceName for any shots after the last one saved.")
    }

    private fun lost(reason: String) {
        finishWaiting()
        connected = false
        if (!wanted) return
        attempt++
        val wait = RETRY_MS.getOrElse(attempt - 1) { RETRY_MS.last() }
        setState(LinkState.Reconnecting(deviceName, reason))
        retryTimer?.cancel()
        retryTimer = loop.postDelayed(wait) { if (wanted) { link.close(); open() } }
    }

    /** A measurement half received when the link goes is kept with what arrived. */
    private fun finishWaiting() {
        flushTimer?.cancel()
        handle(assembler.flush())
    }

    private fun setState(s: LinkState) {
        if (s == state) return
        state = s
        host.onState(s)
    }

    companion object {
        const val FLUSH_MS = 1500L
        const val QUIET_MS = 4000L
        val RETRY_MS = listOf(1000L, 2000L, 4000L, 8000L, 15000L)

        /** "BRIC4_1234" gives "bric4-1234". */
        fun sourceFor(name: String): String {
            val rest = name.removePrefix(Bric4.NAME_PREFIX).ifBlank { name }
            val clean = rest.lowercase().map { if (it.isLetterOrDigit()) it else '-' }.joinToString("")
            return "bric4-$clean"
        }

        fun describe(nums: Collection<Long>): String {
            val sorted = nums.sorted()
            if (sorted.size == 1) return "BRIC4 shot ${sorted[0]}"
            val ranges = ArrayList<String>()
            var start = sorted[0]; var prev = start
            for (n in sorted.drop(1) + Long.MIN_VALUE) {
                if (n == prev + 1) { prev = n; continue }
                ranges += if (start == prev) "$start" else "$start to $prev"
                start = n; prev = n
            }
            return "BRIC4 shots " + ranges.joinToString(", ")
        }
    }
}
