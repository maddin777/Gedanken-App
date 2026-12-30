package de.martin.gedanken.drive

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ProviderInfo
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AndroidDriveTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val drive = SafDriveFile(context)
    private val uri = "content://com.google.android.apps.docs.storage/document/1"
    private lateinit var provider: Provider

    class Provider : ContentProvider() {
        lateinit var file: File
        var changed: Long? = null
        var size: Long? = null
        var row = true
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<String>?, s: String?, a: Array<String>?, o: String?) =
            MatrixCursor(projection!!).apply { if (row) addRow(projection.map { if (it == Document.COLUMN_SIZE) size else changed }) }
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if (!row) throw java.io.FileNotFoundException("weg")
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) = 0
    }

    @Before
    fun install() {
        val info = ProviderInfo().apply { authority = "com.google.android.apps.docs.storage"; grantUriPermissions = true }
        provider = Robolectric.buildContentProvider(Provider::class.java).create(info).get()
        provider.file = File(context.cacheDir, "tabelle.xlsx")
    }

    @Test
    fun `eine kürzere Fassung lässt keine Reste der längeren stehen`() {
        drive.write(uri, ByteArray(500) { 1 })
        drive.write(uri, byteArrayOf(2, 3))
        assertArrayEquals(byteArrayOf(2, 3), provider.file.readBytes())
    }

    @Test
    fun `Änderungszeit, und ohne Angabe oder Datei null`() {
        provider.changed = 42
        assertEquals(42L, drive.changedAt(uri))
        provider.changed = null
        assertEquals(null, drive.changedAt(uri))
        provider.row = false
        assertEquals(null, drive.changedAt(uri))
        assertThrows(Exception::class.java) { drive.write(uri, byteArrayOf(1)) }
    }

    @Test
    fun `frisch angelegt ist leer, sonst steht etwas darin`() {
        listOf(null to false, 0L to false, 8108L to true).forEach { (size, filled) ->
            provider.size = size
            assertEquals(filled, drive.hasContent(uri))
        }
    }

    /** SharedPreferences ändert den Stand im Speicher auch dann, wenn die Platte voll ist. */
    private class FullDisk(private val real: SharedPreferences) : SharedPreferences by real {
        var full = true
        override fun edit(): SharedPreferences.Editor = Editor(real.edit())
        inner class Editor(private val real: SharedPreferences.Editor) : SharedPreferences.Editor by real {
            override fun clear() = apply { real.clear() }
            override fun commit() = real.commit() && !full
        }
    }

    @Test
    fun `lässt sich der Merkzettel nicht speichern, gilt weiter der alte, und nochmal versuchen wirkt`() {
        val old = SyncRecord(uri, 1, "summe")
        val preferences = FullDisk(context.getSharedPreferences("drive", Context.MODE_PRIVATE))
        PreferencesSyncStore(context).save(old)
        val store = PreferencesSyncStore(preferences)
        listOf(null, SyncRecord("neu", 2)).forEach {
            assertThrows(java.io.IOException::class.java) { store.save(it) }
            assertEquals(old, store.load())
        }
        preferences.full = false
        store.save(null)
        assertEquals(null, store.load())
    }

    @Test
    fun `nur Google Drive gilt als Drive`() {
        assertEquals(true, drive.isDrive(uri))
        listOf("content://com.android.providers.downloads.documents/document/1", "content://com.android.externalstorage.documents/x", "")
            .forEach { assertEquals(it, false, drive.isDrive(it)) }
    }

    @Test
    fun `der Merkzettel übersteht einen Neustart, auch mit leeren Feldern, und lässt sich löschen`() {
        val full = SyncRecord(uri, 1, "summe", failed = true, savedAt = 2, pendingSince = 3, before = 4, writtenAt = 5, unsettled = false, ambiguous = true, doubt = true, missing = true, onlineMillis = 6)
        listOf(full, SyncRecord(uri, 1), null).forEach {
            PreferencesSyncStore(context).save(it)
            assertEquals(it, PreferencesSyncStore(context).load())
        }
    }
}
