package de.martin.gedanken.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/** Die ändernden Abfragen liefern die Zahl der getroffenen Zeilen: 0 heißt, den Eintrag gibt es nicht. */
@Dao
interface ThoughtDao {

    @Insert
    suspend fun insert(thought: Thought): Long

    @Query("UPDATE thought SET text = :text WHERE id = :id")
    suspend fun updateText(id: Long, text: String): Int

    @Query("UPDATE thought SET doneAt = :doneAt WHERE id = :id")
    suspend fun markDone(id: Long, doneAt: Instant): Int

    @Query("UPDATE thought SET doneAt = NULL WHERE id = :id")
    suspend fun restore(id: Long): Int

    @Query("SELECT * FROM thought WHERE doneAt IS NULL ORDER BY createdAt DESC, id DESC")
    fun observeOpen(): Flow<List<Thought>>
}
