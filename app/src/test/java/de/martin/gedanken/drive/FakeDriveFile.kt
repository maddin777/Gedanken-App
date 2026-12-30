package de.martin.gedanken.drive

import java.time.Instant

/** Einfache Attrappe: Alles kommt sofort an. */
class FakeDriveFile : DriveFile {
    val written = mutableListOf<ByteArray>()
    var error: Exception? = null
    private var changed = Instant.parse("2100-01-01T00:00:00Z").toEpochMilli()

    override fun isDrive(uri: String) = uri.startsWith("drive")
    override fun keep(uri: String) = Unit
    override fun release(uri: String) = Unit
    override fun changedAt(uri: String): Long = changed
    override fun hasContent(uri: String) = false
    override fun write(uri: String, bytes: ByteArray) {
        error?.let { throw it }
        written += bytes
        changed++
    }
}

class MemorySyncStore(var record: SyncRecord? = null) : SyncStore {
    override fun load() = record
    override fun save(record: SyncRecord?) {
        this.record = record
    }
}
