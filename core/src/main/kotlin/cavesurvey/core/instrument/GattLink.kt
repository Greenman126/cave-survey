package cavesurvey.core.instrument

import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * A Bluetooth Low Energy link to one device, shared by every BLE instrument (BRIC4 now;
 * DistoX BLE, Cavway and SAP later). The Android version runs one operation at a time, as
 * Android's Bluetooth stack needs; the simulated BRIC4 implements it for tests.
 *
 * Calls return at once; results arrive on [GattCallback], from any thread.
 */
interface GattLink {
    /**
     * Connects and finds the device's services. [GattCallback.onReady] follows.
     *
     * With [waitForDevice] false it tries once, now, and reports [GattCallback.onLost] if the
     * device can't be reached. With it true it waits in the background, at low power, for the
     * device to come into range and connects as soon as it does (Android's "auto connect"),
     * with no time limit: the caller decides how long to wait.
     */
    fun open(callback: GattCallback, waitForDevice: Boolean = false)
    /** Turns on notifications (or indications, if that is what the device offers). */
    fun subscribe(service: UUID, characteristic: UUID)
    fun write(service: UUID, characteristic: UUID, value: ByteArray)
    /** Disconnects. No more callbacks after this. */
    fun close()
}

interface GattCallback {
    /** Connected, with every characteristic the device offers. */
    fun onReady(characteristics: Set<UUID>)
    /** A notification or indication from the device. */
    fun onValue(characteristic: UUID, value: ByteArray)
    /** The link dropped, could not be made, or an operation on it failed or timed out. */
    fun onLost(reason: String)
}

/** The 16-bit Bluetooth UUIDs the BRIC4 uses, in full. */
fun bleUuid(short: Int): UUID = UUID.fromString("%08x-0000-1000-8000-00805f9b34fb".format(short))

/**
 * Where a driver runs: one thread, so its state needs no locks, plus timers. The app uses
 * [ExecutorLoop]; tests use a loop they step by hand.
 */
interface DriverLoop {
    fun post(task: () -> Unit)
    fun postDelayed(ms: Long, task: () -> Unit): Cancellable
}

fun interface Cancellable { fun cancel() }

class ExecutorLoop(name: String) : DriverLoop {
    private val exec: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, name).apply { isDaemon = true }
    }

    override fun post(task: () -> Unit) {
        exec.execute { runSafely(task) }
    }

    override fun postDelayed(ms: Long, task: () -> Unit): Cancellable {
        val f = exec.schedule({ runSafely(task) }, ms, TimeUnit.MILLISECONDS)
        return Cancellable { f.cancel(false) }
    }

    /** A bug in one step must not stop the thread every later reading goes through. */
    private fun runSafely(task: () -> Unit) {
        try { task() } catch (e: Exception) { System.err.println("instrument: ${e.message}") }
    }

    fun shutdown() = exec.shutdown()
}
