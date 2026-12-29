package de.martin.gedanken

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.martin.gedanken.probe.ProbeController
import de.martin.gedanken.probe.ProbeLog
import de.martin.gedanken.probe.ProbeScreen
import java.io.File

/** Zeigt vorläufig die Sprachprobe aus Einheit 2, die eigentliche App kommt ab Einheit 4. */
class MainActivity : ComponentActivity() {

    private lateinit var controller: ProbeController
    private var micGranted by mutableStateOf(false)
    private var airplaneMode by mutableStateOf(false)

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { micGranted = it }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        controller = ProbeController(this, ProbeLog(File(filesDir, "sprachprobe.tsv")))
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                ProbeScreen(controller, micGranted, airplaneMode) { askMic.launch(Manifest.permission.RECORD_AUDIO) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        controller.checkModel()
    }

    /** Auch nach dem Schließen der Schnelleinstellungen, dort wird der Flugmodus umgeschaltet. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) airplaneMode = controller.airplaneMode
    }

    override fun onStop() {
        controller.abort()
        super.onStop()
    }
}
