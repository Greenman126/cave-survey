package cavesurvey.core.instrument

import java.time.LocalDateTime

/**
 * The common instrument layer. Every device (the BRIC4 now, the DistoX X310 and others later)
 * turns what it sends into [InstrumentReading]s and talks to the rest of the app only through
 * [InstrumentHost]. Shot entry, storage and Survex never see packets or Bluetooth.
 *
 * The layer is plain Kotlin with callbacks, so it runs and is tested on any computer; the
 * Android Bluetooth code sits behind [GattLink].
 */

/** What a device can do, so screens only offer buttons it supports. */
enum class Capability { SHOT, SCAN, LASER, POWER_OFF, MEMORY }

/** Commands the app can send. */
enum class Command { SHOT, SCAN, LASER, POWER_OFF }

/** One measurement as the device sent it, before stations are given to it. */
data class InstrumentReading(
    /** Which device, e.g. "bric4-1234". Stored as `src` in shots.log. */
    val source: String,
    /** The device's own shot number. With [source] it lets a repeated reading be skipped. */
    val index: Long?,
    /** The time on the device's own clock, as it sent it. */
    val deviceTime: LocalDateTime?,
    val distance: Double,
    val azimuth: Double,
    val clino: Double,
    val roll: Double?,
    val dip: Double?,
    /** A scan shot. Scan shots are always splays. */
    val scan: Boolean,
    /** Warnings the device sent with the reading, in words, e.g. "magnetometer disparity". */
    val problems: List<String>,
    /** The packets as hex, kept in shots.log so readings can be worked out again later. */
    val raw: String,
)

/** The link to a device, as the screens show it. */
sealed class LinkState {
    data object Off : LinkState()
    data class Connecting(val device: String) : LinkState()
    data class Connected(val device: String) : LinkState()
    /** The link dropped and the app is trying again by itself. */
    data class Reconnecting(val device: String, val reason: String) : LinkState()
    data class Failed(val device: String, val reason: String) : LinkState()
}

/** What became of a reading the host was given. */
enum class SaveOutcome {
    /** On disk and synced. */
    SAVED,
    /** Already in the survey (the device sent it again); nothing new stored. */
    ALREADY_HAD,
    /** Could not be written yet; kept in memory and retried. The device's memory still has it. */
    NOT_SAVED_YET,
    /** Not stored, for example a zero-length reading. */
    SKIPPED,
}

/**
 * The app side of a device link. Called on the driver's own thread, one call at a time.
 * [record] must not return [SaveOutcome.SAVED] until the reading is synced to disk.
 */
interface InstrumentHost {
    fun record(reading: InstrumentReading): SaveOutcome

    /**
     * The packet time of the newest reading from [source] already saved in the open survey,
     * as the device's own 8 time bytes, or null if there is none. With [beforeIndex], only
     * readings the device numbered below it count. The driver asks the device for everything
     * after that time, which brings back shots taken while the link was down, lost on the way,
     * or never written to disk.
     */
    fun lastSavedTime(source: String, beforeIndex: Long? = null): ByteArray?

    /**
     * Where a catch-up should start: like [lastSavedTime], but from before any recent gap in
     * the saved shot numbers, so shots lost just before the app stopped come back too.
     */
    fun catchUpTime(source: String): ByteArray? = lastSavedTime(source)

    /**
     * The highest shot number from [source] saved in the open survey, so a gap right after
     * connecting is noticed. Null when the device has been used for another survey since.
     */
    fun lastSavedIndex(source: String): Long? = null

    fun onState(state: LinkState)

    /** Something to tell the person, such as a failed shot or a gap in the shot numbers. */
    fun onNotice(text: String)
}

/** A connected (or connecting) device. */
interface InstrumentDriver {
    /** The device's name as it advertises it, e.g. "BRIC4_1234". */
    val deviceName: String
    /** The source written into shots.log for its readings, e.g. "bric4-1234". */
    val source: String
    val capabilities: Set<Capability>

    /** Starts connecting, and keeps reconnecting after drops until [disconnect]. */
    fun connect()
    fun disconnect()
    /** Returns false when the device isn't connected or can't do [command]. */
    fun send(command: Command): Boolean
    /** Asks the device to send again every reading after the newest one saved. */
    fun fetchMissed(): Boolean
}
