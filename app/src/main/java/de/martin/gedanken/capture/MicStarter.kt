package de.martin.gedanken.capture

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import de.martin.gedanken.GedankenApp

/** Startet die Aufnahme und fragt vorher nach dem Mikrofon, falls nötig. Als Feld der Activity anlegen. */
class MicStarter(private val activity: ComponentActivity, private val flow: () -> CaptureFlow) {

    private var couldExplainBefore = false
    private var askedByButton = false

    private val askMic = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) record() else onDenied()
    }

    fun start(byButton: Boolean) {
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            record()
            return
        }
        askedByButton = byButton
        val keyguard = activity.getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) return ask()
        // Über dem Sperrbildschirm zeigt Android die Frage nicht, also erst entsperren lassen.
        keyguard.requestDismissKeyguard(
            activity,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = ask()
                override fun onDismissCancelled() = flow().micDenied()
                override fun onDismissError() = flow().micDenied()
            },
        )
    }

    private fun record() = (activity.application as GedankenApp).record(flow())

    private fun ask() {
        couldExplainBefore = activity.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        askMic.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun onDenied() {
        flow().micDenied()
        // Nach zweimal "Nein" zeigt Android keinen Dialog mehr, dann helfen nur noch die Einstellungen.
        val noDialogShown = !couldExplainBefore &&
            !activity.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        if (askedByButton && noDialogShown) {
            val app = Uri.fromParts("package", activity.packageName, null)
            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
        }
    }
}
