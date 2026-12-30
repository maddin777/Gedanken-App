package de.martin.gedanken.drive

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.DocumentsContract.Document
import java.io.IOException

/** Zugriff über die Dateiauswahl von Android. Hochladen erledigt die Drive-App, diese App braucht kein Internet. */
class SafDriveFile(context: Context) : DriveFile {
    private val resolver = context.contentResolver

    /** Nur hier ist belegt, dass die Änderungszeit die Ankunft anzeigt. */
    override fun isDrive(uri: String) = Uri.parse(uri).authority == "com.google.android.apps.docs.storage"

    override fun keep(uri: String) = resolver.takePersistableUriPermission(Uri.parse(uri), READ_WRITE)

    override fun release(uri: String) = resolver.releasePersistableUriPermission(Uri.parse(uri), READ_WRITE)

    override fun write(uri: String, bytes: ByteArray) {
        val out = resolver.openOutputStream(Uri.parse(uri), "wt") ?: throw IOException("Drive öffnet die Datei nicht")
        out.use { it.write(bytes) }
    }

    override fun changedAt(uri: String): Long? =
        resolver.query(Uri.parse(uri), arrayOf(Document.COLUMN_LAST_MODIFIED), null, null, null)?.use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
        }

    override fun hasContent(uri: String): Boolean =
        resolver.query(Uri.parse(uri), arrayOf(Document.COLUMN_SIZE), null, null, null)?.use {
            it.moveToFirst() && !it.isNull(0) && it.getLong(0) > 0
        } ?: false

    private companion object {
        const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}

fun isOnlineByWifi(context: Context): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val network = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
    return network.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
        network.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
}

class PreferencesSyncStore(private val preferences: SharedPreferences) : SyncStore {
    constructor(context: Context) : this(context.getSharedPreferences("drive", Context.MODE_PRIVATE))

    override fun load(): SyncRecord? = with(preferences) {
        fun time(key: String) = if (contains(key)) getLong(key, 0) else null
        SyncRecord(
            uri = getString("uri", null) ?: return null,
            setUpAt = getLong("setUpAt", 0),
            content = getString("content", null),
            failed = getBoolean("failed", false),
            savedAt = time("savedAt"),
            pendingSince = time("pendingSince"),
            before = time("before"),
            writtenAt = getLong("writtenAt", 0),
            unsettled = getBoolean("unsettled", true),
            ambiguous = getBoolean("ambiguous", false),
            doubt = getBoolean("doubt", false),
            missing = getBoolean("missing", false),
            onlineMillis = getLong("onlineMillis", 0),
        )
    }

    override fun save(record: SyncRecord?) {
        val old = load()
        if (!put(record)) {
            // SharedPreferences zeigt den neuen Stand trotzdem schon. Zurück, sonst hält die App etwas für erledigt, das nach dem
            // nächsten Start wieder anders ist.
            put(old)
            throw IOException("Merkzettel für Drive nicht gespeichert")
        }
    }

    /** Falsch, wenn es nicht auf der Platte ankam. */
    private fun put(record: SyncRecord?): Boolean {
        val editor = preferences.edit().clear()
        if (record != null) {
            fun time(key: String, value: Long?) = value?.let { editor.putLong(key, it) }
            editor.putString("uri", record.uri)
            editor.putString("content", record.content)
            editor.putBoolean("failed", record.failed)
            editor.putBoolean("unsettled", record.unsettled)
            editor.putBoolean("ambiguous", record.ambiguous)
            editor.putBoolean("doubt", record.doubt)
            editor.putBoolean("missing", record.missing)
            time("setUpAt", record.setUpAt)
            time("savedAt", record.savedAt)
            time("pendingSince", record.pendingSince)
            time("before", record.before)
            time("writtenAt", record.writtenAt)
            time("onlineMillis", record.onlineMillis)
        }
        // Nicht apply: Nach dem Abschalten darf auch ein Absturz den alten Ort nicht zurückbringen.
        return editor.commit()
    }
}
