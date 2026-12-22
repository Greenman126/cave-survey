package cavesurvey.core.instrument

import java.time.LocalDateTime
import java.util.UUID
import kotlin.random.Random

/**
 * A pretend BRIC4 that behaves like the real one over [GattLink]: it keeps every measurement
 * in memory with a shot number and a clock time, sends each as primary, metadata and error
 * packets, answers the text commands, and sends its memory again after a time written to
 * 58d4. Tests use it to drop packets and links; the app offers it in debug builds so the
 * screens can be tried without an instrument.
 *
 * Callbacks are made straight away on the caller's thread; the driver moves them to its loop.
 */
class SimulatedBric4(
    val name: String = "BRIC4_SIM",
    /** The device's memory, which outlives any link (and, in tests, the app). */
    val memory: MutableList<Shot> = ArrayList(),
    private val start: LocalDateTime = LocalDateTime.of(2026, 12, 22, 10, 0, 0),
    private val random: Random = Random(4),
) : GattLink {

    data class Shot(val index: Long, val time: LocalDateTime, val distance: Double, val azimuth: Double,
                    val clino: Double, val scan: Boolean, val errors: List<Int> = emptyList())

    private var callback: GattCallback? = null
    private val subscribed = HashSet<UUID>()
    val writes = ArrayList<Pair<UUID, ByteArray>>()

    /**
     * Refuse the next [failOpens] connection attempts, as a BRIC4 out of range does. A
     * waiting open (see [GattLink.open]) is not refused: it waits until [backInRange].
     */
    var failOpens = 0
    /** A waiting open, held until the BRIC4 is back in range. */
    private var waiting: GattCallback? = null
    /** How many opens were direct tries and how many waited in the background. */
    var directOpens = 0
        private set
    var waitingOpens = 0
        private set
    val isWaiting: Boolean get() = waiting != null
    /** Shot numbers whose packets are lost on the way, once each. */
    val dropOnce = HashSet<Long>()
    /** Send every primary packet twice, as the BRIC4 sometimes does. */
    var repeatPrimary = false
    /** Where the next "shot" command aims; each shot adds a little noise. */
    var aim = Triple(5.0, 120.0, -10.0)

    val isOpen: Boolean get() = callback != null
    /** The BRIC4 numbers shots itself and never reuses a number, even after its memory is cleared. */
    private var lastIndex = memory.maxOfOrNull { it.index } ?: 0L

    override fun open(callback: GattCallback, waitForDevice: Boolean) {
        if (waitForDevice) waitingOpens++ else directOpens++
        if (failOpens > 0 && waitForDevice) {
            waiting = callback
            return
        }
        if (failOpens > 0) {
            failOpens--
            callback.onLost("$name is out of range")
            return
        }
        this.callback = callback
        subscribed.clear()
        callback.onReady(setOf(Bric4.PRIMARY, Bric4.METADATA, Bric4.ERRORS, Bric4.LAST_TIME, Bric4.CTRL))
    }

    override fun subscribe(service: UUID, characteristic: UUID) {
        subscribed += characteristic
    }

    override fun write(service: UUID, characteristic: UUID, value: ByteArray) {
        writes += characteristic to value.copyOf()
        when (characteristic) {
            Bric4.CTRL -> when (String(value, Charsets.US_ASCII)) {
                "shot" -> takeShot(scan = false)
                "scan" -> takeShot(scan = true)
                "clear memory" -> memory.clear()
            }
            Bric4.LAST_TIME -> {
                val after = Bric4.time(value) ?: return
                memory.filter { it.time > after }.forEach { send(it) }
            }
        }
    }

    override fun close() {
        callback = null
        waiting = null
    }

    /** The BRIC4 is in range again: a waiting open connects, and direct tries work again. */
    fun backInRange() {
        failOpens = 0
        val w = waiting ?: return
        waiting = null
        this.callback = w
        subscribed.clear()
        w.onReady(setOf(Bric4.PRIMARY, Bric4.METADATA, Bric4.ERRORS, Bric4.LAST_TIME, Bric4.CTRL))
    }

    /** The link drops, as when the surveyor walks out of range. */
    fun dropLink(reason: String = "link lost") {
        val cb = callback ?: return
        callback = null
        cb.onLost(reason)
    }

    /** A measurement taken on the instrument (by its button, or by a command). */
    fun takeShot(scan: Boolean = false, errors: List<Int> = emptyList(),
                 distance: Double? = null, azimuth: Double? = null, clino: Double? = null): Shot {
        val index = maxOf(lastIndex, memory.maxOfOrNull { it.index } ?: 0L) + 1
        lastIndex = index
        val (d, a, c) = aim
        val shot = Shot(
            index = index, time = start.plusSeconds(index * 7),
            distance = distance ?: (d + if (scan) random.nextDouble(-2.0, 2.0) else random.nextDouble(-0.01, 0.01)),
            azimuth = azimuth ?: ((a + if (scan) random.nextDouble(-90.0, 90.0) else random.nextDouble(-0.3, 0.3)) + 360) % 360,
            clino = clino ?: (c + if (scan) random.nextDouble(-30.0, 30.0) else random.nextDouble(-0.3, 0.3)),
            scan = scan, errors = errors,
        )
        memory += shot
        if (shot.index in dropOnce) dropOnce.remove(shot.index) else send(shot)
        return shot
    }

    private fun send(s: Shot) {
        val cb = callback ?: return
        val prim = Bric4.encodePrimary(s.time, s.distance, s.azimuth, s.clino)
        if (Bric4.PRIMARY in subscribed) {
            cb.onValue(Bric4.PRIMARY, prim)
            if (repeatPrimary) cb.onValue(Bric4.PRIMARY, prim)
        }
        if (Bric4.METADATA in subscribed) cb.onValue(Bric4.METADATA, Bric4.encodeMeta(s.index, -62.0, 15.0, s.scan))
        if (Bric4.ERRORS in subscribed) cb.onValue(Bric4.ERRORS, Bric4.encodeErrors(*s.errors.toIntArray()))
    }
}
