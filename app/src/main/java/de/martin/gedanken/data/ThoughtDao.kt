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

    /** Setzt den fertigen Text ein, außer der Nutzer hat den vorläufigen Eintrag inzwischen geändert oder abgehakt. */
    @Query("UPDATE thought SET text = :text WHERE id = :id AND text = :provisional AND doneAt IS NULL")
    suspend fun completeText(id: Long, provisional: String, text: String): Int

    /** Nur für vorläufige Einträge, zu denen niemand etwas gesagt hat. Alles andere wird nie gelöscht. */
    @Query("DELETE FROM thought WHERE id = :id AND text = :provisional")
    suspend fun discard(id: Long, provisional: String): Int

    @Query("UPDATE thought SET doneAt = :doneAt WHERE id = :id")
    suspend fun markDone(id: Long, doneAt: Instant): Int

    @Query("UPDATE thought SET doneAt = NULL WHERE id = :id")
    suspend fun restore(id: Long): Int

    @Query("SELECT * FROM thought WHERE doneAt IS NULL ORDER BY createdAt DESC, id DESC")
    fun observeOpen(): Flow<List<Thought>>
}
