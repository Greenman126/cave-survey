package cavesurvey.app

import android.Manifest
import android.bluetooth.BluetoothAdapter
import cavesurvey.app.backup.SafCardFolder
import cavesurvey.app.instrument.BluetoothAsker
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import cavesurvey.core.survex.CavernLayout

class MainActivity : ComponentActivity() {

    private val model get() = (application as CaveSurveyApp).model
    private val app get() = application as CaveSurveyApp

    /** Upright by default; sideways too once the person allows it on the Surveys screen. */
    private var allowSideways by mutableStateOf(false)

    private fun applyOrientation() {
        requestedOrientation = if (allowSideways) ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    /** The SD card backup's folder picker. The app keeps write access to what is picked. */
    private val pickCard = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (_: SecurityException) {
            model.notice = "Android didn't let the app keep using that folder. Try picking the SD card again."
            return@registerForActivityResult
        }
        model.card.choose(uri.toString())
    }

    private fun openCardPicker() {
        try {
            pickCard.launch(SafCardFolder.cardStartUri(this))
        } catch (_: ActivityNotFoundException) {
            model.notice = "This tablet has no folder picker, so the SD card backup can't be set up."
        }
    }

    private val askStorage = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.start() else model.needPermission()
    }

    // Bluetooth: permission prompts and the turn-on dialog, for the instrument link.
    private var bluetoothPermissionDone: ((Boolean) -> Unit)? = null
    private val askBluetooth = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        bluetoothPermissionDone?.invoke(results.isNotEmpty() && results.values.all { it })
        bluetoothPermissionDone = null
    }
    private var bluetoothOnDone: ((Boolean) -> Unit)? = null
    private val askBluetoothOn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        bluetoothOnDone?.invoke(result.resultCode == RESULT_OK)
        bluetoothOnDone = null
    }
    private val bluetoothAsker = object : BluetoothAsker {
        override fun askPermissions(permissions: Array<String>, done: (Boolean) -> Unit) {
            bluetoothPermissionDone = done
            askBluetooth.launch(permissions)
        }

        override fun askToTurnOnBluetooth(done: (Boolean) -> Unit) {
            bluetoothOnDone = done
            try {
                askBluetoothOn.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            } catch (_: Exception) {
                bluetoothOnDone = null
                done(false)
            }
        }

        override fun openLocationSettings() {
            try { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) } catch (_: ActivityNotFoundException) { }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        model.instrument.asker = bluetoothAsker
        allowSideways = app.allowSideways
        applyOrientation()
        setContent {
            FieldTheme {
                Box(Modifier.fillMaxSize().background(Field.background).safeDrawingPadding()) {
                    AppRoot(model, onAskPermission = { askStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) },
                        onAllowAccess = { openAccessSettings() },
                        sideways = allowSideways,
                        onSideways = { allowSideways = it; app.allowSideways = it; applyOrientation() },
                        onPickCard = { openCardPicker() })
                }
            }
        }
        if (savedInstanceState == null || model.screen == Screen.Loading) {
            if (needsStoragePermission()) model.needPermission() else model.start()
        }
    }

    override fun onDestroy() {
        if (model.instrument.asker === bluetoothAsker) model.instrument.asker = null
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        model.onResumed()
    }

    override fun onStop() {
        model.onStopped()
        super.onStop()
    }

    /** Opens Android's All files access page for this app (Android 11 and later). */
    private fun openAccessSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        model.awaitAccess()
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            } catch (_: ActivityNotFoundException) {
                model.notice = "This phone has no All files access page. Look for Special access in Android settings."
            }
        }
    }

    /** Android 8 to 10 need permission to write in Documents/; later versions do not. */
    private fun needsStoragePermission() =
        Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
}

@Composable
fun AppRoot(
    model: AppModel, onAskPermission: () -> Unit, onAllowAccess: () -> Unit = {},
    sideways: Boolean = false, onSideways: (Boolean) -> Unit = {},
    onPickCard: () -> Unit = {},
) {
    when (val s = model.screen) {
        Screen.Loading -> Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(color = Field.accent)
            model.loadingDetail?.let {
                Spacer(Modifier.size(20.dp))
                Text(it, style = MaterialTheme.typography.bodyLarge, color = Field.muted)
            }
        }
        Screen.NeedPermission -> PermissionScreen(onAskPermission)
        is Screen.Recovery -> RecoveryScreen(s.report, model, onAllowAccess)
        Screen.Surveys -> SurveyListScreen(model, onAllowAccess, sideways, onSideways, onPickCard)
        Screen.Shots -> {
            BackHandler { model.closeSurvey() }
            ShotListScreen(model)
        }
        Screen.Plot -> {
            BackHandler { model.closePlot() }
            // Positions from Survex once it has run on these shots; the simple traverse until then.
            val survex = model.survex
            val method = remember(survex) { CavernLayout(survex) }
            PlotScreen(model, method = method)
        }
        Screen.Sketch -> {
            BackHandler { model.closeSketch() }
            SketchScreen(model)
        }
        Screen.SurveyStats -> {
            BackHandler { model.closeStats() }
            SurveyStatsScreen(model)
        }
        Screen.AllStats -> {
            BackHandler { model.closeStats() }
            AllStatsScreen(model)
        }
    }
}
