package de.martin.gedanken

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.martin.gedanken.capture.CaptureFlow
import de.martin.gedanken.capture.MicStarter
import de.martin.gedanken.list.ListModel
import de.martin.gedanken.ui.GedankenScreen
import de.martin.gedanken.ui.GedankenTheme
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val flow: CaptureFlow by viewModels {
        viewModelFactory { initializer { (application as GedankenApp).captureFlow() } }
    }
    private val list: ListModel by viewModels {
        viewModelFactory { initializer { (application as GedankenApp).listModel() } }
    }

    private val mic = MicStarter(this) { flow }

    /** Die Aufnahme beginnt beim Öffnen über das Symbol, nicht beim Entsperren oder Zurückwechseln. */
    private var startRequested = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        startRequested = savedInstanceState == null && !fromHistory && intent.action == Intent.ACTION_MAIN
        setContent {
            GedankenTheme { GedankenScreen(flow, list, onRecord = { mic.start(byButton = true) }) }
        }
        val rescued = (application as GedankenApp).rescued
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Bei jedem Wechsel neu versuchen, bis der Bildschirm frei ist.
                combine(rescued, flow.state) { text, _ -> text }.collect { text ->
                    if (text.isNotEmpty() && flow.showRescued(text)) rescued.compareAndSet(text, "")
                }
            }
        }
    }

    /** Kommt dank singleTask bei jedem Tipp auf das App-Symbol, auch wenn die App schon läuft. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        startRequested = intent.action == Intent.ACTION_MAIN
        if (!startRequested) flow.close()
    }

    override fun onResume() {
        super.onResume()
        if (startRequested) {
            startRequested = false
            mic.start(byButton = false)
        }
    }

    override fun onStop() {
        if (!isChangingConfigurations) {
            flow.leave()
            list.leave()
        }
        super.onStop()
    }

    companion object {
        /** Zeigt die Liste, ohne eine Aufnahme zu beginnen. */
        fun listIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
