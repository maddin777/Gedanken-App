package de.martin.gedanken.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/** Die ändernden Abfragen liefern die Zahl der getroffenen Zeilen: 0 heißt, den Eintrag gibt es nicht. */
@Dao
interface ThoughtDao {

    @Insert
    suspend fun insert(thought: Thought): Long

    /**
     * Ändert den Text nur, wenn der Eintrag noch offen ist und [before] enthält. Der Nutzer und die Erkennung im Hintergrund
     * können denselben Eintrag ändern wollen, keiner darf den anderen still überschreiben.
     */
    @Query("UPDATE thought SET text = :after WHERE id = :id AND text = :before AND doneAt IS NULL")
    suspend fun replaceText(id: Long, before: String, after: String): Int

    /** Nur für vorläufige Einträge, zu denen niemand etwas gesagt hat. Alles andere wird nie gelöscht. */
    @Query("DELETE FROM thought WHERE id = :id AND text = :provisional")
    suspend fun discard(id: Long, provisional: String): Int

    @Query("UPDATE thought SET doneAt = :doneAt WHERE id = :id")
    suspend fun markDone(id: Long, doneAt: Instant): Int

    @Query("UPDATE thought SET doneAt = NULL WHERE id = :id")
    suspend fun restore(id: Long): Int

    /** Aus dem Rückblick wieder in die Liste. Anders als bei [restore] ist der Eintrag danach nicht in Arbeit. */
    @Query("UPDATE thought SET doneAt = NULL, startedAt = NULL WHERE id = :id")
    suspend fun reopen(id: Long): Int

    /** Danach ist genau dieser Eintrag in Arbeit. Gibt es ihn nicht oder ist er abgehakt, bleibt alles, wie es war. */
    @Transaction
    suspend fun start(id: Long, startedAt: Instant): Int {
        val hits = markStarted(id, startedAt)
        if (hits > 0) stopOthers(id)
        return hits
    }

    @Query("UPDATE thought SET startedAt = :startedAt WHERE id = :id AND doneAt IS NULL")
    suspend fun markStarted(id: Long, startedAt: Instant): Int

    /** Auch abgehakte: Holt "Rückgängig" einen davon zurück, wären sonst zwei in Arbeit. */
    @Query("UPDATE thought SET startedAt = NULL WHERE id != :id AND startedAt IS NOT NULL")
    suspend fun stopOthers(id: Long): Int

    @Query("UPDATE thought SET startedAt = NULL WHERE id = :id")
    suspend fun stop(id: Long): Int

    @Query("SELECT * FROM thought WHERE doneAt IS NULL ORDER BY createdAt DESC, id DESC")
    fun observeOpen(): Flow<List<Thought>>

    @Query("SELECT * FROM thought")
    fun observeAll(): Flow<List<Thought>>

    @Query("SELECT * FROM thought WHERE doneAt IS NOT NULL")
    fun observeDone(): Flow<List<Thought>>
}
