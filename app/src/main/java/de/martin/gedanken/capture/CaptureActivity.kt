package de.martin.gedanken.capture

import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.martin.gedanken.GedankenApp
import de.martin.gedanken.MainActivity
import de.martin.gedanken.ui.GedankenTheme
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Aufnahme über die Kachel, auch bei gesperrtem Handy. Nur dieser Bildschirm darf über der Sperre erscheinen
 * (Manifest), deshalb kennt er die Liste nicht.
 */
class CaptureActivity : ComponentActivity() {

    private val flow: CaptureFlow by viewModels {
        viewModelFactory { initializer { (application as GedankenApp).captureFlow() } }
    }
    private val mic = MicStarter(this) { flow }
    private var startRequested = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        startRequested = savedInstanceState == null
        val actions = CaptureActions(
            onStart = { mic.start(byButton = true) },
            onFinish = flow::finish,
            onType = flow::type,
            onDraftChange = flow::changeDraft,
            onSaveDraft = flow::saveDraft,
            onLoadModel = flow::loadModel,
        )
        setContent {
            val state by flow.state.collectAsStateWithLifecycle()
            GedankenTheme {
                BackHandler {
                    flow.close()
                    // Bleibt unsichtbar bestehen, bis alles gespeichert ist.
                    if (flow.unfinished.value > 0) moveTaskToBack(true)
                }
                CaptureScreen(state, actions)
            }
        }
        // Läuft auch weiter, wenn der Bildschirm schon weg ist: Dann schließt sich die Activity nach dem Speichern.
        lifecycleScope.launch {
            var wasBusy = savedInstanceState != null
            flow.state.collectLatest { state ->
                when (state) {
                    is CaptureState.Saved -> onSaved()
                    CaptureState.Idle -> if (wasBusy) {
                        // Lässt sich der Rest nicht speichern, zeigt dieser Bildschirm den Text wieder an.
                        flow.unfinished.first { it == 0 }
                        finish()
                    }
                    else -> wasBusy = true
                }
            }
        }
    }

    /** Zweiter Tipp auf die Kachel. Läuft schon eine Aufnahme, geht sie einfach weiter. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        startRequested = true
    }

    override fun onResume() {
        super.onResume()
        if (startRequested) {
            startRequested = false
            mic.start(byButton = false)
        }
    }

    override fun onStop() {
        if (!isChangingConfigurations) flow.close()
        super.onStop()
    }

    private suspend fun onSaved() {
        // Gleich hier, denn der Bildschirm ist womöglich weg, bevor er noch einmal gezeichnet wird.
        window.decorView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        // Nur im Vordergrund: Hat inzwischen die App selbst eine Aufnahme begonnen, würde der Sprung zur Liste sie beenden.
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            if (getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
                delay(SAVED_TIME)
            } else {
                startActivity(MainActivity.listIntent(this))
            }
        }
        finish()
    }

    companion object {
        /** So lange steht "Gespeichert" über dem Sperrbildschirm. */
        val SAVED_TIME = 2.seconds
    }
}
