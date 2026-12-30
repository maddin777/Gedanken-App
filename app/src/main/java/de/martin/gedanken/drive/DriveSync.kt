package de.martin.gedanken.drive

import de.martin.gedanken.data.Thought
import de.martin.gedanken.data.ThoughtDao
import java.time.Instant
import java.time.ZoneId
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface DriveState {
    data object Off : DriveState
    data object Sending : DriveState
    data class Saved(val at: Instant) : DriveState

    /** Schreiben oder Lesen ist gescheitert. */
    data object Failed : DriveState

    /** Drive hat die Tabelle angenommen, aber sie kommt nicht an, etwa weil die Datei gelöscht ist. */
    data object Missing : DriveState

    /** Die Liste auf dem Handy war beschädigt. Die Tabelle ist dann die letzte Kopie und wird nicht überschrieben. */
    data object Protected : DriveState
}

val DriveState.needsUser get() = this == DriveState.Failed || this == DriveState.Missing || this == DriveState.Protected

/** Die eine Datei in Drive. Alle Aufrufe blockieren. */
interface DriveFile {
    fun isDrive(uri: String): Boolean

    /** Sichert den Zugriff über das Ende der App hinaus. */
    fun keep(uri: String)
    fun release(uri: String)
    fun write(uri: String, bytes: ByteArray)

    /** Änderungszeit laut Drive, null heißt unbekannt. */
    fun changedAt(uri: String): Long?
}

/** Was über das Ende der App hinaus bekannt sein muss. Zeiten in Epochen-Millisekunden. */
data class SyncRecord(
    val uri: String,
    val setUpAt: Long,
    /** Prüfsumme der zuletzt ganz geschriebenen Tabelle. Null heißt, es muss geschrieben werden. */
    val content: String? = null,
    val failed: Boolean = false,
    val savedAt: Long? = null,
    /** Beginn der ältesten Fassung, deren Ankunft noch offen ist. */
    val pendingSince: Long? = null,
    /** Änderungszeit in Drive vor dem Schreiben und eigene Uhrzeit danach. */
    val before: Long? = null,
    val writtenAt: Long = 0,
    /** Womöglich ist noch etwas anderes unterwegs: die leere Datei vom Anlegen oder ein abgebrochener Versuch. */
    val unsettled: Boolean = true,
    /** Springt die Änderungszeit, kann das noch die vorige Fassung sein. */
    val ambiguous: Boolean = false,
    /** Sie ist gesprungen, aber für welche Fassung, ist nicht zu erkennen. */
    val doubt: Boolean = false,
    val missing: Boolean = false,
)

interface SyncStore {
    fun load(): SyncRecord?
    fun save(record: SyncRecord?)
}

/**
 * Hält die Tabelle in Drive aktuell, nur in diese Richtung. "OK" beim Schreiben heißt bei Drive nicht, dass etwas ankommt (siehe
 * docs/driveprobe.md). Angekommen ist es, wenn die Änderungszeit der Datei danach springt.
 */
class DriveSync(
    private val dao: ThoughtDao,
    private val file: DriveFile,
    private val store: SyncStore,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    /** WLAN mit Internet. Unterwegs lädt Drive je nach Einstellung nicht hoch, das ist kein Fehler. */
    private val online: () -> Boolean,
    /** Wurde die Datenbank nach diesem Zeitpunkt als beschädigt beiseitegelegt? */
    private val damagedSince: (Long) -> Boolean,
    private val now: () -> Instant = Instant::now,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val onError: (Exception) -> Unit = {},
    private val log: (String) -> Unit = {},
) {
    /** Immer nur einer ändert Datei und Merkzettel. */
    private val mutex = Mutex()
    private val writes = Channel<Unit>(Channel.CONFLATED)
    private val checks = Channel<Unit>(Channel.CONFLATED)

    private var watcher: Job? = null
    private var latest: List<Thought>? = null
    private var unreadable = false

    private val mutableState = MutableStateFlow(stateOf(store.load()))
    val state: StateFlow<DriveState> = mutableState.asStateFlow()

    private val mutableChoiceFailed = MutableStateFlow(false)
    val choiceFailed: StateFlow<Boolean> = mutableChoiceFailed.asStateFlow()

    /** Einmal beim Start der App, auch wenn nur die Kachel sie startet. */
    fun start() {
        scope.launch {
            for (wake in writes) {
                delay(DEBOUNCE)
                guarded { write() }
            }
        }
        scope.launch { for (wake in checks) guarded { awaitArrival() } }
        refresh()
    }

    /** Etwa bei vollem Speicher: Der Abgleich darf scheitern, aber nie die App mitreißen. */
    private suspend fun guarded(action: suspend () -> Unit) = try {
        action()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onError(e)
        mutableState.value = DriveState.Failed
    }

    /** Holt nach, was offen ist. Auch bei jedem Öffnen der App, denn Android lässt sie im Hintergrund oft einfrieren. */
    fun refresh() {
        if (store.load() == null) return
        if (watcher?.isActive != true) watcher = scope.launch { watch() }
        writes.trySend(Unit)
        checks.trySend(Unit)
    }

    private suspend fun watch() = try {
        dao.observeAll().collect {
            latest = it
            unreadable = false
            writes.trySend(Unit)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Nie eine leere Tabelle schreiben, nur weil die Liste gerade nicht lesbar ist.
        onError(e)
        latest = null
        unreadable = true
        show()
    }

    /** [uri] kommt aus der Dateiauswahl. Klappt es nicht, bleibt der bisherige Ort. */
    fun choose(uri: String) {
        mutableChoiceFailed.value = false
        scope.launch {
            guarded {
                val kept = mutex.withLock { keep(uri) }
                if (kept) refresh() else mutableChoiceFailed.value = true
            }
        }
    }

    private suspend fun keep(uri: String): Boolean {
        val old = store.load()?.uri
        val kept = try {
            withContext(io) { file.isDrive(uri).also { if (it) file.keep(uri) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e)
            false
        }
        if (!kept) return false
        store.save(SyncRecord(uri, setUpAt = now().toEpochMilli()))
        if (old != null && old != uri) release(old)
        log("Drive: Ort gewählt")
        show()
        return true
    }

    fun turnOff() {
        mutableChoiceFailed.value = false
        scope.launch {
            // Wartet einen laufenden Schreibvorgang ab, sonst legte der den Merkzettel wieder an.
            guarded { mutex.withLock { forget() } }
        }
    }

    private suspend fun forget() {
        val uri = store.load()?.uri ?: return
        store.save(null)
        watcher?.cancel()
        latest = null
        unreadable = false
        release(uri)
        log("Drive: abgeschaltet")
        show()
    }

    fun retry() {
        scope.launch {
            guarded {
                mutex.withLock {
                    val record = store.load() ?: return@guarded
                    // Die Warnung geht weg, damit man sieht, dass etwas passiert. Kommt wieder nichts an, kommt sie wieder.
                    // Nach zehn Minuten ohne Ankunft ist nichts mehr unterwegs.
                    val unsettled = !record.missing
                    store.save(
                        record.copy(content = null, unsettled = unsettled, failed = false, missing = false, pendingSince = null, doubt = false),
                    )
                    show()
                }
                refresh()
            }
        }
    }

    private suspend fun release(uri: String) = try {
        withContext(io) { file.release(uri) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onError(e) // Nur aufräumen, der Ort wird nicht mehr benutzt.
    }

    private suspend fun write() = mutex.withLock {
        val record = store.load() ?: return@withLock
        val thoughts = latest ?: return@withLock
        if (damagedSince(record.setUpAt)) return@withLock show()
        val (sum, rows) = withContext(io) { tableRows(thoughts, zone()).let { checksum(it) to it } }
        if (sum == record.content) return@withLock show()

        // Endet die App mitten im Schreiben, ist die Datei womöglich halb. Dann gilt sie beim nächsten Start als veraltet.
        store.save(record.copy(content = null, unsettled = true))
        val written = try {
            withContext(io) {
                val before = file.changedAt(record.uri)
                file.write(record.uri, xlsx(rows, now()))
                val at = now().toEpochMilli()
                record.copy(
                    content = sum,
                    failed = false,
                    pendingSince = record.pendingSince ?: at,
                    before = before,
                    writtenAt = at,
                    unsettled = false,
                    ambiguous = record.unsettled || record.pendingSince != null || before == null,
                    doubt = false,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e)
            record.copy(content = null, failed = true, unsettled = true)
        }
        store.save(written)
        if (!written.failed) log("Drive: ${rows.size} Zeilen übergeben")
        show()
        checks.trySend(Unit)
    }

    private suspend fun awaitArrival() {
        var waited = Duration.ZERO
        var onlineFor = Duration.ZERO
        while (check(onlineFor)) {
            // Danach nur noch, solange jemand hinsieht. Das Nachsehen weckt jedes Mal die Drive-App.
            if (waited >= WATCH_ALONE) mutableState.subscriptionCount.first { it > 0 }
            val pause = if (waited < WATCH_ALONE) 2.seconds else 10.seconds
            delay(pause)
            waited += pause
            onlineFor = if (online()) onlineFor + pause else Duration.ZERO
        }
    }

    /** Liefert true, solange die Ankunft offen ist. */
    private suspend fun check(onlineFor: Duration): Boolean = mutex.withLock {
        val record = store.load() ?: return false
        val since = record.pendingSince ?: return false
        val changed = try {
            withContext(io) { file.changedAt(record.uri) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e)
            null
        }
        val checked = when {
            changed != null && changed != record.before ->
                if (!record.ambiguous || changed >= record.writtenAt) {
                    log("Drive: angekommen")
                    record.copy(savedAt = changed, pendingSince = null, missing = false, doubt = false)
                } else {
                    // Die vorige Fassung, dann kommt die letzte noch. Oder schon die letzte, und die Uhr des Handys geht vor:
                    // Android lässt zwei Sekunden Abweichung stehen. So oder so gibt es die Datei noch.
                    record.copy(before = changed, ambiguous = false, doubt = true, pendingSince = record.writtenAt, missing = false)
                }
            // Kommt nichts mehr, klärt es eine neue Fassung ohne Vorgänger. Bei ihr zählt jeder Sprung, egal was die Uhr sagt.
            record.doubt && onlineFor >= SETTLED && now().toEpochMilli() - record.writtenAt >= SETTLED.inWholeMilliseconds ->
                record.copy(content = null, unsettled = false, pendingSince = null, doubt = false)
                    .also { log("Drive: Ankunft unklar, schreibe neu") }
            onlineFor >= ONLINE_ENOUGH && now().toEpochMilli() - since >= PATIENCE.inWholeMilliseconds -> record.copy(missing = true)
            else -> record
        }
        if (checked != record) store.save(checked)
        if (checked.content == null && record.content != null) writes.trySend(Unit)
        show()
        checked.pendingSince != null
    }

    private fun show() {
        mutableState.value = stateOf(store.load())
    }

    private fun stateOf(record: SyncRecord?): DriveState = when {
        record == null -> DriveState.Off
        damagedSince(record.setUpAt) -> DriveState.Protected
        record.failed || unreadable -> DriveState.Failed
        record.missing -> DriveState.Missing
        record.content == null || record.pendingSince != null || record.savedAt == null -> DriveState.Sending
        else -> DriveState.Saved(Instant.ofEpochMilli(record.savedAt))
    }

    companion object {
        val DEBOUNCE = 2.seconds
        val WATCH_ALONE = 60.seconds

        /** So lange darf eine Fassung unterwegs sein, und so lange muss dabei zuletzt am Stück Netz gewesen sein. */
        val PATIENCE = 10.minutes
        val ONLINE_ENOUGH = 30.seconds

        /** So lange bekommt die letzte Fassung Zeit, selbst noch anzukommen. */
        val SETTLED = 30.seconds
    }
}
