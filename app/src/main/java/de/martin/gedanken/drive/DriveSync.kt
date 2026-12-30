package de.martin.gedanken.drive

import de.martin.gedanken.data.Thought
import de.martin.gedanken.data.ThoughtDao
import java.io.IOException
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

    /** Steht schon etwas darin? Eine frisch angelegte Datei ist leer. */
    fun hasContent(uri: String): Boolean
}

/** Warum die letzte Eingabe auf dem Drive-Bildschirm nicht gewirkt hat. Es gilt dann weiter, was vorher galt. */
enum class DriveProblem { NOT_DRIVE, HAS_CONTENT, NOT_SAVED }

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
    /** So lange war seit [pendingSince] schon jemand mit WLAN dabei, über alle Starts der App zusammen. */
    val onlineMillis: Long = 0,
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

    /** Der Merkzettel ließ sich nicht speichern, zuletzt Geschriebenes ist also unbekannt. */
    private var stuck = false

    private val mutableState = MutableStateFlow(stateOf(store.load()))
    val state: StateFlow<DriveState> = mutableState.asStateFlow()

    private val mutableProblem = MutableStateFlow<DriveProblem?>(null)
    val problem: StateFlow<DriveProblem?> = mutableProblem.asStateFlow()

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
        stuck = true
        show()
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
    fun choose(uri: String) = change {
        val problem = mutex.withLock { keep(uri) }
        if (problem == null) refresh() else mutableProblem.value = problem
    }

    fun turnOff() = change {
        // Wartet einen laufenden Schreibvorgang ab, sonst legte der den Merkzettel wieder an.
        mutex.withLock { forget() }
    }

    private fun change(action: suspend () -> Unit) {
        mutableProblem.value = null
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e)
                mutableProblem.value = DriveProblem.NOT_SAVED
            }
        }
    }

    private suspend fun keep(uri: String): DriveProblem? {
        val old = store.load()
        try {
            val refused = withContext(io) {
                when {
                    !file.isDrive(uri) -> DriveProblem.NOT_DRIVE
                    isBackup(uri, old) -> DriveProblem.HAS_CONTENT
                    else -> null.also { file.keep(uri) }
                }
            }
            if (refused != null) return refused
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e)
            return DriveProblem.NOT_DRIVE
        }
        try {
            save(SyncRecord(uri, setUpAt = now().toEpochMilli()))
        } catch (e: IOException) {
            if (old?.uri != uri) release(uri)
            throw e
        }
        if (old != null && old.uri != uri) release(old.uri)
        log("Drive: Ort gewählt")
        show()
        return null
    }

    /** War die Liste einmal beschädigt, kann jede schon gefüllte Tabelle die letzte Kopie sein, auch nach dem Abschalten. */
    private fun isBackup(uri: String, old: SyncRecord?) =
        damagedSince(0) && (file.hasContent(uri) || old != null && old.uri == uri && damagedSince(old.setUpAt))

    private suspend fun forget() {
        val uri = store.load()?.uri ?: return
        save(null)
        watcher?.cancel()
        latest = null
        unreadable = false
        stuck = false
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
                    save(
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
        if (sum == record.content) {
            stuck = false
            return@withLock show()
        }

        // Endet die App mitten im Schreiben, ist die Datei womöglich halb. Dann gilt sie beim nächsten Start als veraltet.
        save(record.copy(content = null, unsettled = true))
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
                    onlineMillis = if (record.pendingSince == null) 0 else record.onlineMillis,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e)
            record.copy(content = null, failed = true, unsettled = true)
        }
        save(written)
        stuck = false
        if (!written.failed) log("Drive: ${rows.size} Zeilen übergeben")
        show()
        checks.trySend(Unit)
    }

    private suspend fun awaitArrival() {
        var waited = Duration.ZERO
        var online = Duration.ZERO
        while (check(online)) {
            // Danach nur noch, solange jemand hinsieht. Das Nachsehen weckt jedes Mal die Drive-App.
            if (waited >= WATCH_ALONE) mutableState.subscriptionCount.first { it > 0 }
            val pause = if (waited < WATCH_ALONE) 2.seconds else 10.seconds
            delay(pause)
            waited += pause
            online = if (online()) pause else Duration.ZERO
        }
    }

    /** Liefert true, solange die Ankunft offen ist. [online] ist die Zeit mit WLAN seit dem letzten Nachsehen. */
    private suspend fun check(online: Duration): Boolean = mutex.withLock {
        val stored = store.load() ?: return false
        // Zählt über das Ende der App hinweg, sonst fiele bei lauter kurzen Besuchen nie auf, dass nichts ankommt.
        val seen = minOf(stored.onlineMillis + online.inWholeMilliseconds, ONLINE_ENOUGH.inWholeMilliseconds)
        val record = stored.copy(onlineMillis = seen)
        val enough = online > Duration.ZERO && seen >= ONLINE_ENOUGH.inWholeMilliseconds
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
                    record.copy(before = changed, ambiguous = false, doubt = true, pendingSince = record.writtenAt, missing = false, onlineMillis = 0)
                }
            // Kommt nichts mehr, klärt es eine neue Fassung ohne Vorgänger. Bei ihr zählt jeder Sprung, egal was die Uhr sagt.
            record.doubt && enough && now().toEpochMilli() - record.writtenAt >= SETTLED.inWholeMilliseconds ->
                record.copy(content = null, unsettled = false, pendingSince = null, doubt = false)
                    .also { log("Drive: Ankunft unklar, schreibe neu") }
            enough && now().toEpochMilli() - since >= PATIENCE.inWholeMilliseconds -> record.copy(missing = true)
            else -> record
        }
        if (checked != stored) save(checked)
        if (checked.content == null && record.content != null) writes.trySend(Unit)
        show()
        checked.pendingSince != null
    }

    private suspend fun save(record: SyncRecord?) = withContext(io) { store.save(record) }

    private fun show() {
        mutableState.value = stateOf(store.load())
    }

    private fun stateOf(record: SyncRecord?): DriveState = when {
        record == null -> DriveState.Off
        damagedSince(record.setUpAt) -> DriveState.Protected
        record.failed || unreadable || stuck -> DriveState.Failed
        record.missing -> DriveState.Missing
        record.content == null || record.pendingSince != null || record.savedAt == null -> DriveState.Sending
        else -> DriveState.Saved(Instant.ofEpochMilli(record.savedAt))
    }

    companion object {
        val DEBOUNCE = 2.seconds
        val WATCH_ALONE = 60.seconds

        /** So lange darf eine Fassung unterwegs sein, und so lange muss die App dabei insgesamt mit WLAN nachgesehen haben. */
        val PATIENCE = 10.minutes
        val ONLINE_ENOUGH = 30.seconds

        /** So lange bekommt die letzte Fassung mindestens Zeit, selbst noch anzukommen. */
        val SETTLED = 30.seconds
    }
}
