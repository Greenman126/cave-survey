package cavesurvey.app.instrument

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import cavesurvey.core.SurveyFolder
import cavesurvey.core.instrument.Command
import cavesurvey.core.instrument.ExecutorLoop
import cavesurvey.core.instrument.GattLink
import cavesurvey.core.instrument.InstrumentDriver
import cavesurvey.core.instrument.InstrumentLedger
import cavesurvey.core.instrument.InstrumentRegistry
import cavesurvey.core.instrument.LinkState
import cavesurvey.core.instrument.LiveShots
import cavesurvey.core.instrument.SimulatedBric4
import cavesurvey.core.instrument.SurveyInstrumentHost
import java.io.File

/** What the activity does for the controller: permission prompts and Android settings pages. */
interface BluetoothAsker {
    fun askPermissions(permissions: Array<String>, done: (Boolean) -> Unit)
    fun askToTurnOnBluetooth(done: (Boolean) -> Unit)
    fun openLocationSettings()
}

/** An instrument seen while searching, or the simulated one. */
data class FoundInstrument(val name: String, val address: String, val simulated: Boolean = false) {
    val label: String get() = if (simulated) "Practice BRIC4 (not a real instrument)" else name
}

/**
 * Finds instruments, connects one to the open survey, and holds what the screens show about
 * it. The driver does the work on its own thread; readings go straight into the survey's
 * shots.log through [SurveyInstrumentHost].
 */
@SuppressLint("MissingPermission")
class InstrumentController(
    private val context: Context,
    private val currentSurvey: () -> SurveyFolder?,
    private val onRecorded: (LiveShots.Result) -> Unit,
    private val onNotice: (String) -> Unit,
    /** Offer the practice BRIC4 in the search list (debug builds). */
    private val offerSimulated: Boolean,
) {
    var state by mutableStateOf<LinkState>(LinkState.Off)
        private set
    var searching by mutableStateOf(false)
        private set
    var found by mutableStateOf<List<FoundInstrument>>(emptyList())
        private set
    /** Why the app can't search or connect right now, in words; null when it can. */
    var problem by mutableStateOf<String?>(null)
        private set
    /** Set when the problem is that Location is off, so the screen can offer its settings. */
    var locationOff by mutableStateOf(false)
        private set
    var driver by mutableStateOf<InstrumentDriver?>(null)
        private set

    var asker: BluetoothAsker? = null

    private val main = Handler(Looper.getMainLooper())
    private val prefs = context.getSharedPreferences("instruments", Context.MODE_PRIVATE)
    private val ledger = InstrumentLedger(File(context.filesDir, "instrument-ledger.txt"))
    private var loop: ExecutorLoop? = null
    private var link: GattLink? = null
    private var scanCallback: ScanCallback? = null
    private val stopSearch = Runnable { stopSearching() }
    private val simulator by lazy { SimulatedBric4("BRIC4_PRACTICE") }

    /** The instrument used last, offered first next time. */
    val remembered: FoundInstrument?
        get() {
            val name = prefs.getString("name", null) ?: return null
            val address = prefs.getString("address", null) ?: return null
            return FoundInstrument(name, address, prefs.getBoolean("simulated", false))
        }

    private val adapter: BluetoothAdapter?
        get() = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    /** The permissions this Android version needs to find and connect to an instrument. */
    fun neededPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun missingPermissions() = neededPermissions().filter {
        ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
    }

    /** Android 11 and earlier find no Bluetooth devices at all while Location is off. */
    private fun locationNeededAndOff(): Boolean {
        if (Build.VERSION.SDK_INT >= 31) return false
        return if (Build.VERSION.SDK_INT >= 28) {
            (context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager)?.isLocationEnabled == false
        } else {
            @Suppress("DEPRECATION")
            Settings.Secure.getInt(context.contentResolver, Settings.Secure.LOCATION_MODE, 0) == 0
        }
    }

    /**
     * Gets Bluetooth ready, asking for what's missing, then runs [then]. Each refusal leaves a
     * plain [problem] message instead.
     */
    private fun whenReady(then: () -> Unit) {
        problem = null
        locationOff = false
        val a = adapter
        if (a == null) { problem = "This device has no Bluetooth."; return }
        val missing = missingPermissions()
        if (missing.isNotEmpty()) {
            val ask = asker ?: run { problem = "Bluetooth permission is needed to find the instrument."; return }
            ask.askPermissions(missing.toTypedArray()) { granted ->
                if (granted) whenReady(then)
                else problem = if (Build.VERSION.SDK_INT >= 31)
                    "The app needs the Nearby devices permission to find the BRIC4. It can be allowed in Android settings, under Apps."
                else "The app needs the Location permission to find the BRIC4 (Android uses it for Bluetooth searches). It can be allowed in Android settings, under Apps."
            }
            return
        }
        if (!a.isEnabled) {
            val ask = asker ?: run { problem = "Bluetooth is off."; return }
            ask.askToTurnOnBluetooth { on -> if (on) whenReady(then) else problem = "Bluetooth is off. Turn it on to connect the BRIC4." }
            return
        }
        if (locationNeededAndOff()) {
            problem = "Location is off. Android ${Build.VERSION.RELEASE} only finds Bluetooth instruments while Location is on."
            locationOff = true
            return
        }
        then()
    }

    /** Looks for instruments for [SEARCH_MS], listing each one found. */
    fun search() {
        if (searching) return
        found = if (offerSimulated) listOf(FoundInstrument(simulator.name, "practice", simulated = true)) else emptyList()
        whenReady { startScan(autoConnect = null) }
    }

    /** Connects to the instrument used last: searches for it and connects as soon as it is seen. */
    fun connectRemembered() {
        val r = remembered ?: return search()
        if (r.simulated) return connect(r)
        whenReady { startScan(autoConnect = r.address) }
    }

    private fun startScan(autoConnect: String?) {
        val scanner = adapter?.bluetoothLeScanner ?: run { problem = "Bluetooth is off."; return }
        stopSearching()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                main.post { seen(result, autoConnect) }
            }

            override fun onScanFailed(errorCode: Int) {
                main.post {
                    searching = false
                    problem = "The Bluetooth search failed (error $errorCode). Turning Bluetooth off and on again usually clears it."
                }
            }
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        try {
            scanner.startScan(null, settings, cb)
        } catch (e: SecurityException) {
            problem = "Bluetooth permission is needed to find the instrument."
            return
        }
        scanCallback = cb
        searching = true
        main.postDelayed(stopSearch, SEARCH_MS)
    }

    private fun seen(result: ScanResult, autoConnect: String?) {
        if (!searching) return
        val name = result.scanRecord?.deviceName ?: try { result.device.name } catch (_: SecurityException) { null }
        val services = result.scanRecord?.serviceUuids?.map { it.uuid }.orEmpty()
        val kind = InstrumentRegistry.identify(name, services) ?: return
        val f = FoundInstrument(name ?: "${kind.label} ${result.device.address.takeLast(5)}", result.device.address)
        if (found.none { it.address == f.address }) found = found + f
        if (autoConnect != null && f.address == autoConnect) connect(f)
    }

    fun clearFound() { found = emptyList() }

    fun stopSearching() {
        main.removeCallbacks(stopSearch)
        scanCallback?.let { cb ->
            try { adapter?.bluetoothLeScanner?.stopScan(cb) } catch (_: Exception) { }
        }
        scanCallback = null
        searching = false
    }

    /** Connects [f] to the open survey. Readings are saved into that survey until [disconnect]. */
    fun connect(f: FoundInstrument) {
        val survey = currentSurvey() ?: run { problem = "Open a survey first."; return }
        stopSearching()
        disconnect()
        problem = null
        found = emptyList()
        val l: GattLink = if (f.simulated) simulator else {
            val device: BluetoothDevice = try { adapter!!.getRemoteDevice(f.address) } catch (e: Exception) {
                problem = "Can't reach ${f.name}: ${e.message}"; return
            }
            AndroidBleLink(context, device)
        }
        val kind = InstrumentRegistry.identify(f.name) ?: InstrumentRegistry.BRIC4
        val newLoop = ExecutorLoop("instrument")
        val host = SurveyInstrumentHost(survey,
            onRecorded = onRecorded,
            stateChanged = { s -> main.post { if (link === l) state = s } },
            notice = { t -> main.post { onNotice(t) } },
            ledger = ledger)
        val d = kind.make(f.name, l, host, newLoop)
        loop = newLoop
        link = l
        driver = d
        state = LinkState.Connecting(f.name)
        prefs.edit().putString("name", f.name).putString("address", f.address).putBoolean("simulated", f.simulated).apply()
        d.connect()
    }

    fun disconnect() {
        val d = driver ?: return
        val l = link
        val lp = loop
        d.disconnect()
        driver = null
        link = null
        loop = null
        state = LinkState.Off
        // Let the driver finish on its thread, then free the link's thread.
        lp?.post { (l as? AndroidBleLink)?.dispose(); lp.shutdown() }
    }

    fun send(c: Command) {
        if (driver?.send(c) != true) onNotice("The instrument isn't connected.")
    }

    fun fetchMissed() {
        if (driver?.fetchMissed() != true) onNotice("The instrument isn't connected.")
    }

    fun openLocationSettings() = asker?.openLocationSettings()

    companion object {
        const val SEARCH_MS = 15_000L
    }
}
