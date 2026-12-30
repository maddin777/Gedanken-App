package de.martin.gedanken.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant

/** Ein eingesprochener oder getippter Gedanke. [doneAt] leer heißt offen, abgehakt wird nie gelöscht. [startedAt] heißt in Arbeit. */
@Entity(tableName = "thought")
data class Thought(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val createdAt: Instant,
    val doneAt: Instant? = null,
    val startedAt: Instant? = null,
)
