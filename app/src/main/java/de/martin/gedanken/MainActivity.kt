package de.martin.gedanken

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.martin.gedanken.capture.CaptureFlow
import de.martin.gedanken.list.ListModel
import de.martin.gedanken.ui.GedankenScreen
import de.martin.gedanken.ui.GedankenTheme

class MainActivity : ComponentActivity() {

    private val flow: CaptureFlow by viewModels {
        viewModelFactory { initializer { (application as GedankenApp).captureFlow() } }
    }
    private val list: ListModel by viewModels {
        viewModelFactory { initializer { (application as GedankenApp).listModel() } }
    }

    /** Die Aufnahme beginnt beim Öffnen über das Symbol, nicht beim Entsperren oder Zurückwechseln. */
    private var startRequested = false
    private var couldExplainBefore = false
    private var askedByButton = false

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) flow.start() else onMicDenied()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        startRequested = savedInstanceState == null && !fromHistory
        setContent {
            GedankenTheme { GedankenScreen(flow, list, onRecord = { startWithMic(byButton = true) }) }
        }
    }

    /** Kommt dank singleTask bei jedem Tipp auf das App-Symbol, auch wenn die App schon läuft. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        startRequested = true
    }

    override fun onResume() {
        super.onResume()
        if (startRequested) {
            startRequested = false
            startWithMic(byButton = false)
        }
    }

    override fun onStop() {
        if (!isChangingConfigurations) {
            flow.leave()
            list.leave()
        }
        super.onStop()
    }

    private fun startWithMic(byButton: Boolean) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            flow.start()
            return
        }
        askedByButton = byButton
        couldExplainBefore = shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        askMic.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun onMicDenied() {
        flow.micDenied()
        // Nach zweimal "Nein" zeigt Android keinen Dialog mehr, dann helfen nur noch die Einstellungen.
        val noDialogShown = !couldExplainBefore && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        if (askedByButton && noDialogShown) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }
}
