package de.martin.gedanken.drive

import de.martin.gedanken.data.FakeThoughtDao
import de.martin.gedanken.data.Thought
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipInputStream
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DriveSyncTest {

    private val start = Instant.parse("2026-12-30T10:00:00Z")
    private val berlin = ZoneId.of("Europe/Berlin")
    private val dao = FakeThoughtDao(Thought(1, "Milch", start), Thought(2, "Brot", start, doneAt = start))
    private val store = MemoryStore()
    private var online = true
    private var damagedAt: Long? = null
    private val errors = mutableListOf<Exception>()

    private class MemoryStore : SyncStore {
        var record: SyncRecord? = null
        var error: Exception? = null
        override fun load() = record
        override fun save(record: SyncRecord?) {
            error?.let { throw it }
            this.record = record
        }
    }

    /** Wie Drive in der Probe: Schreiben meldet immer Erfolg, die Änderungszeit springt erst beim Hochladen. */
    private inner class FakeDrive(private val test: TestScope) : DriveFile {
        val written = mutableListOf<ByteArray>()
        val kept = mutableSetOf<String>()
        var changed: Long? = 1L
        var uploadAfter: Duration? = 3.seconds
        var error: Exception? = null
        var changedAtError: Exception? = null
        var onWrite: () -> Unit = {}

        val filled = mutableSetOf<String>()

        override fun isDrive(uri: String) = uri.startsWith("drive")
        override fun hasContent(uri: String) = uri in filled
        override fun keep(uri: String) { error?.let { throw it }; kept += uri }
        override fun release(uri: String) { kept -= uri }
        override fun changedAt(uri: String): Long? { changedAtError?.let { throw it }; return changed }
        override fun write(uri: String, bytes: ByteArray) {
            error?.let { throw it }
            written += bytes
            onWrite()
            uploadAfter?.let { after -> test.backgroundScope.launch { delay(after); upload() } }
        }

        /** Drive nennt die Zeit des Servers. Geht die Uhr des Handys vor, liegt sie scheinbar vor dem Schreiben. */
        var phoneAhead = Duration.ZERO

        fun upload() { changed = test.time().toEpochMilli() - phoneAhead.inWholeMilliseconds }
    }

    private fun TestScope.time() = start.plusMillis(currentTime)

    private fun TestScope.sync(drive: FakeDrive, scope: CoroutineScope = backgroundScope) = DriveSync(
        dao, drive, store, scope, StandardTestDispatcher(testScheduler),
        online = { online },
        damagedSince = { since -> damagedAt?.let { it >= since } ?: false },
        now = { time() },
        zone = { berlin },
        onError = { errors += it },
    ).also { it.start(); runCurrent() }

    private fun TestScope.pass(time: Duration) { advanceTimeBy(time); runCurrent() }

    private fun assertTable(bytes: ByteArray) = assertEquals(contents(xlsx(tableRows(dao.all.value, berlin))), contents(bytes))

    private fun contents(bytes: ByteArray) = ZipInputStream(bytes.inputStream()).use { zip ->
        generateSequence { zip.nextEntry }.map { it.name to zip.readBytes().decodeToString() }.toList()
    }

    private suspend fun add(text: String) = dao.insert(Thought(text = text, createdAt = start))

    @Test
    fun `ohne Einrichtung passiert nichts`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        add("neu")
        sync.refresh()
        pass(5.minutes)
        assertEquals(DriveState.Off, sync.state.value)
        assertTrue(drive.written.isEmpty())
    }

    @Test
    fun `nach dem Einrichten und nach jeder Änderung steht die ganze Tabelle in Drive`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        sync.choose("drive:1")
        pass(3.seconds)
        assertTable(drive.written.single())
        assertEquals("erst mit dem Hochladen", DriveState.Sending, sync.state.value)
        pass(5.seconds)
        assertEquals(DriveState.Saved(Instant.ofEpochMilli(drive.changed!!)), sync.state.value)

        add("Eier")
        runCurrent()
        pass(3.seconds)
        assertTable(drive.written.last())
        assertEquals(DriveState.Sending, sync.state.value)
        pass(5.seconds)
        assertTrue(sync.state.value is DriveState.Saved)
        assertEquals(2, drive.written.size)
    }

    @Test
    fun `mehrere schnelle Änderungen werden zusammen geschrieben, Unverändertes gar nicht`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        sync.choose("drive:1")
        pass(10.seconds)
        repeat(5) { add("schnell $it"); pass(Duration.ZERO) }
        pass(10.seconds)
        assertEquals(2, drive.written.size)
        assertTable(drive.written.last())
        repeat(3) { sync.refresh(); pass(10.seconds) }
        assertEquals(2, drive.written.size)
    }

    @Test
    fun `die Ankunft der vorigen Fassung gilt nicht für die neue`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        sync.choose("drive:1")
        pass(10.seconds)
        drive.uploadAfter = null
        add("A")
        pass(3.seconds)
        val afterA = time().toEpochMilli()
        pass(1.seconds)
        add("B")
        pass(3.seconds)
        assertEquals("B wird nicht aufgehalten", 3, drive.written.size)

        drive.changed = afterA // A kommt an, B nicht
        pass(20.seconds)
        assertEquals(DriveState.Sending, sync.state.value)
        drive.upload()
        pass(5.seconds)
        assertTrue(sync.state.value is DriveState.Saved)
    }

    @Test
    fun `gelöschte Datei wird gemeldet, auch wenn ständig neue Einträge kommen, und verschwindet nach neuer Wahl`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        sync.choose("drive:1")
        pass(10.seconds)
        drive.uploadAfter = null
        backgroundScope.launch { sync.state.collect {} } // Die Liste ist zu sehen.
        repeat(2) { add("Eintrag $it"); pass(4.minutes) }
        assertEquals("noch keine zehn Minuten", DriveState.Sending, sync.state.value)
        add("Eintrag 3")
        pass(4.minutes)
        assertEquals(DriveState.Missing, sync.state.value)
        add("Eintrag 4")
        pass(1.minutes)
        assertEquals("bleibt stehen", DriveState.Missing, sync.state.value)

        drive.uploadAfter = 3.seconds
        sync.choose("drive:2")
        pass(10.seconds)
        assertTrue(sync.state.value is DriveState.Saved)
        assertEquals(setOf("drive:2"), drive.kept)
        assertTable(drive.written.last())
    }

    @Test
    fun `ohne WLAN gibt es keine Warnung, danach kommt die letzte Fassung an`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        sync.choose("drive:1")
        pass(10.seconds)
        backgroundScope.launch { sync.state.collect {} }
        online = false
        drive.uploadAfter = null
        add("unterwegs")
        pass(600.minutes)
        assertEquals(DriveState.Sending, sync.state.value)
        online = true
        pass(20.seconds)
        assertEquals("gerade erst wieder da", DriveState.Sending, sync.state.value)
        drive.upload()
        pass(11.seconds)
        assertTrue(sync.state.value is DriveState.Saved)
    }

    @Test
    fun `scheitert das Schreiben, bleibt die Liste, es steht da und wird beim Öffnen nachgeholt`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        sync.choose("drive:1")
        pass(10.seconds)
        val errorsToShow = listOf(IOException("voll"), SecurityException("entzogen"), IllegalArgumentException("weg"))
        errorsToShow.forEach {
            drive.error = it
            add("neu")
            val before = dao.all.value
            pass(10.seconds)
            assertEquals(DriveState.Failed, sync.state.value)
            assertEquals(before, dao.all.value)
        }
        // Coroutinen reichen Kopien der Ausnahmen weiter.
        assertEquals(errorsToShow.map { it.toString() }, errors.map { it.toString() })
        drive.error = null
        sync.refresh()
        pass(10.seconds)
        assertTrue(sync.state.value is DriveState.Saved)
        assertTable(drive.written.last())
    }

    @Test
    fun `nach einem Neustart der App geht es da weiter, wo es aufhörte`() = runTest {
        val drive = FakeDrive(this)
        fun process() = backgroundScope + Job()
        var process = process()
        sync(drive, process).choose("drive:1")
        pass(10.seconds)
        process.cancel()
        add("ohne laufende App")

        process = process()
        var sync = sync(drive, process)
        assertTrue("sagt nicht sofort etwas Falsches", sync.state.value is DriveState.Saved || sync.state.value == DriveState.Sending)
        drive.uploadAfter = null
        pass(5.seconds)
        assertTable(drive.written.last())
        process.cancel()
        val count = drive.written.size

        // Beendet, bevor es ankam: nicht noch einmal schreiben, nur weiter nachsehen.
        pass(11.minutes)
        process = process()
        sync = sync(drive, process)
        backgroundScope.launch { sync.state.collect {} }
        assertEquals(DriveState.Sending, sync.state.value)
        pass(40.seconds)
        assertEquals(DriveState.Missing, sync.state.value)
        assertEquals(count, drive.written.size)
        process.cancel()

        assertEquals("steht beim nächsten Öffnen sofort da", DriveState.Missing, sync(drive, process()).state.value)
        drive.upload()
        pass(5.seconds)
        assertEquals(null, store.record!!.pendingSince)
    }

    @Test
    fun `endet die App mitten im Schreiben, wird beim nächsten Start neu geschrieben`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        sync.choose("drive:1")
        pass(10.seconds)
        var during: SyncRecord? = null
        drive.onWrite = { during = store.record }
        val old = dao.all.value
        add("halb")
        pass(3.seconds)
        store.record = during
        dao.all.value = old // Auch wenn die Liste wieder aussieht wie vorher, die Datei ist es nicht.
        val count = drive.written.size
        sync.refresh()
        pass(5.seconds)
        assertEquals(count + 1, drive.written.size)
    }

    @Test
    fun `unbekannte Änderungszeit gilt nie als angekommen`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        sync.choose("drive:1")
        pass(10.seconds)
        drive.uploadAfter = null
        add("neu")
        pass(3.seconds)
        drive.changed = null
        pass(30.seconds)
        assertEquals(DriveState.Sending, sync.state.value)
        drive.changedAtError = SecurityException("entzogen")
        pass(30.seconds)
        assertEquals(DriveState.Sending, sync.state.value)
        assertTrue(errors.isNotEmpty())
    }

    @Test
    fun `eine beschädigte Liste auf dem Handy überschreibt die Tabelle nicht`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        sync.choose("drive:1")
        pass(10.seconds)
        damagedAt = time().toEpochMilli()
        dao.all.value = listOf(Thought(1, "Die alte Liste war beschädigt.", start))
        pass(10.seconds)
        assertEquals(1, drive.written.size)
        assertEquals(DriveState.Protected, sync.state.value)

        sync.choose("drive:2")
        pass(10.seconds)
        assertEquals("ein neuer Ort macht weiter", 2, drive.written.size)
        assertTrue(sync.state.value is DriveState.Saved)
    }

    @Test
    fun `lässt sich die Liste nicht lesen, wird nichts geschrieben und es steht da`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        sync.choose("drive:1")
        pass(10.seconds)
        dao.readError = IllegalStateException("Datenbank")
        add("neu")
        pass(10.seconds)
        assertEquals(DriveState.Failed, sync.state.value)
        assertEquals(1, drive.written.size)
        dao.readError = null
        sync.refresh()
        pass(10.seconds)
        assertTrue(sync.state.value is DriveState.Saved)
        assertTable(drive.written.last())
    }

    @Test
    fun `ein Ort außerhalb von Drive wird abgelehnt, der alte bleibt`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        sync.choose("downloads:1")
        pass(10.seconds)
        assertEquals(DriveState.Off to DriveProblem.NOT_DRIVE, sync.state.value to sync.problem.value)
        sync.choose("drive:1")
        pass(10.seconds)
        assertEquals(null, sync.problem.value)
        sync.choose("downloads:1")
        pass(10.seconds)
        assertEquals("drive:1", store.record?.uri)
        assertTrue(sync.state.value is DriveState.Saved && sync.problem.value == DriveProblem.NOT_DRIVE)
        assertEquals(setOf("drive:1"), drive.kept)
    }

    @Test
    fun `Abschalten während des Schreibens bleibt abgeschaltet`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        sync.choose("drive:1")
        drive.onWrite = { sync.turnOff() }
        pass(10.seconds)
        assertEquals(1, drive.written.size)
        assertEquals(null, store.record)
        assertEquals(DriveState.Off, sync.state.value)
        assertTrue(drive.kept.isEmpty())
        drive.onWrite = {}
        add("neu")
        sync.refresh()
        pass(5.minutes)
        assertEquals(1, drive.written.size)
    }

    @Test
    fun `lässt sich der Merkzettel nicht speichern, steht es da, und danach geht es weiter`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        sync.choose("drive:1")
        pass(10.seconds)
        store.error = IOException("Speicher voll")
        add("neu")
        pass(10.seconds)
        assertEquals(DriveState.Failed, sync.state.value)
        store.error = null
        sync.refresh()
        pass(10.seconds)
        assertTrue(sync.state.value is DriveState.Saved)
        assertTable(drive.written.last())
    }

    @Test
    fun `das Anlegen der leeren Datei gilt nicht als angekommen`() = runTest {
        val drive = FakeDrive(this)
        drive.uploadAfter = null
        val sync = sync(drive)
        sync.choose("drive:1")
        pass(1.seconds)
        val created = time().toEpochMilli()
        pass(2.seconds)
        assertEquals(1, drive.written.size)
        drive.changed = created
        pass(10.seconds)
        assertEquals(DriveState.Sending, sync.state.value)
        drive.upload()
        pass(3.seconds)
        assertTrue(sync.state.value is DriveState.Saved)
    }

    @Test
    fun `geht die Uhr des Handys vor, kommen Einrichten, schnelle Änderungen und neuer Versuch trotzdem an`() = runTest {
        val drive = FakeDrive(this)
        drive.phoneAhead = 5.seconds
        val sync = sync(drive)
        val seen = mutableListOf<DriveState>()
        backgroundScope.launch { sync.state.collect { seen += it } }
        sync.choose("drive:1")
        pass(12.minutes)
        assertTrue(sync.state.value is DriveState.Saved)
        assertEquals("einmal zur Sicherheit neu", 2, drive.written.size)
        assertNotEquals("für Drive eine neue Fassung", drive.written[0].toList(), drive.written[1].toList())

        add("A")
        pass(3.seconds)
        add("B")
        pass(12.minutes)
        assertTrue(sync.state.value is DriveState.Saved)
        assertTable(drive.written.last())
        assertTrue("höchstens einmal zusätzlich", drive.written.size <= 5)
        assertTrue("keine falsche Warnung", seen.none { it.needsUser })

        drive.uploadAfter = null
        add("kommt nicht an")
        pass(12.minutes)
        assertEquals(DriveState.Missing, sync.state.value)
        drive.uploadAfter = 3.seconds
        seen.clear()
        sync.retry()
        pass(12.minutes)
        assertTrue(sync.state.value is DriveState.Saved)
        assertTrue(DriveState.Missing !in seen.drop(1))
    }

    @Test
    fun `geht die Uhr vor und wird die Datei nach der ersten Fassung gelöscht, kommt die Warnung trotzdem`() = runTest {
        val drive = FakeDrive(this)
        drive.phoneAhead = 5.seconds
        val sync = sync(drive)
        backgroundScope.launch { sync.state.collect {} }
        sync.choose("drive:1")
        pass(2.minutes)
        assertTrue(sync.state.value is DriveState.Saved)
        drive.uploadAfter = null
        add("A")
        pass(3.seconds)
        add("B")
        pass(1.seconds)
        drive.upload() // Nur A, danach ist die Datei weg.
        pass(13.minutes)
        assertEquals(DriveState.Missing, sync.state.value)
    }

    @Test
    fun `gelöschte Datei fällt auch auf, wenn die App immer nur kurz offen ist und dazwischen beendet wird`() = runTest {
        val drive = FakeDrive(this)
        var process = backgroundScope + Job()
        sync(drive, process).choose("drive:1")
        pass(10.seconds)
        process.cancel()
        drive.uploadAfter = null
        add("kommt nicht an")
        val states = (1..6).map {
            pass(24.hours)
            process = backgroundScope + Job()
            val sync = sync(drive, process)
            process.launch { sync.state.collect {} }
            pass(10.seconds)
            process.cancel()
            sync.state.value
        }
        assertEquals("nicht schon beim ersten Mal", DriveState.Sending, states.first())
        assertEquals(DriveState.Missing, states.last())
    }

    @Test
    fun `kurze Besuche ohne WLAN zählen nicht für die Warnung`() = runTest {
        val drive = FakeDrive(this)
        sync(drive).choose("drive:1")
        pass(10.seconds)
        drive.uploadAfter = null
        online = false
        add("unterwegs")
        repeat(6) {
            pass(24.hours)
            val process = backgroundScope + Job()
            val sync = sync(drive, process)
            pass(20.seconds)
            assertEquals(DriveState.Sending, sync.state.value)
            process.cancel()
        }
    }

    @Test
    fun `nach beschädigter Liste wird keine gefüllte Tabelle überschrieben, auch nicht nach Abschalten`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        drive.filled += "drive:voll"
        sync.choose("drive:voll")
        pass(10.seconds)
        assertTrue("ohne Schaden ist das erlaubt", sync.state.value is DriveState.Saved)
        damagedAt = time().toEpochMilli()
        dao.all.value = listOf(Thought(1, "Die alte Liste war beschädigt.", start))
        pass(10.seconds)
        val count = drive.written.size

        drive.filled -= "drive:voll" // Auch wenn Drive die Größe nicht nennt, ist es noch dieselbe Datei.
        sync.choose("drive:voll")
        pass(10.seconds)
        assertEquals(DriveState.Protected to DriveProblem.HAS_CONTENT, sync.state.value to sync.problem.value)
        drive.filled += "drive:voll"
        sync.turnOff()
        pass(1.seconds)
        sync.choose("drive:voll")
        pass(10.seconds)
        assertEquals(DriveState.Off to DriveProblem.HAS_CONTENT, sync.state.value to sync.problem.value)
        assertEquals(count, drive.written.size)
        assertTrue(drive.kept.isEmpty())

        sync.choose("drive:neu")
        pass(10.seconds)
        assertEquals(count + 1, drive.written.size)
        assertEquals(null, sync.problem.value)
    }

    @Test
    fun `scheitert Abschalten oder neuer Ort am vollen Speicher, steht es da, alles bleibt, und nochmal geht`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        sync.choose("drive:1")
        pass(10.seconds)
        store.error = IOException("voll")
        listOf({ sync.turnOff() }, { sync.choose("drive:2") }).forEach { action ->
            action()
            pass(1.seconds)
            assertEquals(DriveProblem.NOT_SAVED, sync.problem.value)
            assertTrue(sync.state.value is DriveState.Saved)
            assertEquals("drive:1", store.record?.uri)
            assertEquals(setOf("drive:1"), drive.kept)
        }
        store.error = null
        sync.turnOff()
        pass(1.seconds)
        assertEquals(DriveState.Off to null, sync.state.value to sync.problem.value)
        assertTrue(drive.kept.isEmpty())
    }

    @Test
    fun `eine nicht übergebene Fassung bleibt als Fehler stehen, auch wenn eine ältere noch unterwegs ist`() = runTest {
        val drive = FakeDrive(this)
        val sync = sync(drive)
        sync.choose("drive:1")
        pass(10.seconds)
        drive.uploadAfter = null
        add("A")
        pass(4.seconds)
        store.error = IOException("voll")
        add("B")
        pass(3.seconds)
        store.error = null
        pass(10.seconds)
        assertEquals(DriveState.Failed, sync.state.value)
        drive.uploadAfter = 3.seconds
        sync.refresh()
        pass(60.seconds)
        assertTrue(sync.state.value is DriveState.Saved)
        assertTable(drive.written.last())
    }

    @Test
    fun `Nochmal versuchen schreibt ohne Änderung neu, und die Warnung kommt nur wieder, wenn wieder nichts ankommt`() = runTest {
        val drive = FakeDrive(this)
        drive.uploadAfter = null
        val sync = sync(drive)
        backgroundScope.launch { sync.state.collect {} }
        sync.choose("drive:1")
        pass(11.minutes)
        assertEquals(DriveState.Missing, sync.state.value)

        sync.retry()
        pass(3.seconds)
        assertEquals(DriveState.Sending, sync.state.value)
        assertEquals(2, drive.written.size)
        pass(11.minutes)
        assertEquals(DriveState.Missing, sync.state.value)

        drive.uploadAfter = 3.seconds
        sync.retry()
        pass(20.seconds)
        assertEquals(3, drive.written.size)
        assertTrue(sync.state.value is DriveState.Saved)
    }
}
