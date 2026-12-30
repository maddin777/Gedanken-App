package de.martin.gedanken

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.martin.gedanken.capture.CaptureFlow
import de.martin.gedanken.capture.MicStarter
import de.martin.gedanken.list.ListModel
import de.martin.gedanken.list.Page
import de.martin.gedanken.ui.GedankenScreen
import de.martin.gedanken.ui.GedankenTheme
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Die App über ihr Symbol: Sie zeigt die Liste. Sofort aufgenommen wird nur über die Kachel (CaptureActivity). */
class MainActivity : ComponentActivity() {

    private val flow: CaptureFlow by viewModels {
        viewModelFactory { initializer { (application as GedankenApp).captureFlow() } }
    }
    private val list: ListModel by viewModels {
        viewModelFactory { initializer { (application as GedankenApp).listModel() } }
    }

    private val mic = MicStarter(this) { flow }
    private val drive get() = (application as GedankenApp).drive

    /** Abbrechen liefert null und lässt alles, wie es ist. */
    private val chooseDrivePlace = registerForActivityResult(ActivityResultContracts.CreateDocument(XLSX)) { uri ->
        if (uri != null) drive.choose(uri.toString())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GedankenTheme {
                GedankenScreen(
                    flow,
                    list,
                    drive,
                    onRecord = { mic.start(byButton = true) },
                    onChoosePlace = { chooseDrivePlace.launch(getString(R.string.drive_file_name)) },
                )
            }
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
        flow.close()
        list.show(Page.LIST)
    }

    override fun onStart() {
        super.onStart()
        drive.refresh()
    }

    override fun onStop() {
        if (!isChangingConfigurations) {
            flow.leave()
            list.leave()
        }
        super.onStop()
    }

    companion object {
        private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

        fun listIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
