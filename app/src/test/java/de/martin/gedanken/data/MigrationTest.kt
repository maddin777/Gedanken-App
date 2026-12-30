package de.martin.gedanken.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Auf dem Handy liegen echte Einträge. Beginnt mit einer Datei nach dem eingecheckten Schema und öffnet sie wie die App. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val old = listOf(
        listOf<Any?>(1L, "Milch", 1_766_998_800_000L, null),
        listOf<Any?>(2L, "Müll „rausbringen“ 🙂\nzweite Zeile", 1_766_998_800_123L, 1_767_002_400_456L),
        listOf<Any?>(7L, "Brot", 1_767_000_000_000L, null),
    )

    private fun createVersion1() {
        val schema = JSONObject(File("schemas/de.martin.gedanken.data.ThoughtDatabase/1.json").readText()).getJSONObject("database")
        val file = context.getDatabasePath("gedanken.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val thought = schema.getJSONArray("entities").getJSONObject(0)
            db.execSQL(thought.getString("createSql").replace("\${TABLE_NAME}", thought.getString("tableName")))
            val setup = schema.getJSONArray("setupQueries")
            repeat(setup.length()) { db.execSQL(setup.getString(it)) }
            old.forEach { db.execSQL("INSERT INTO thought (id, text, createdAt, doneAt) VALUES (?, ?, ?, ?)", it.toTypedArray()) }
            db.version = schema.getInt("version")
        }
    }

    /** Alle Zeilen, auch erledigte, mit jedem Feld. */
    private fun ThoughtDatabase.rows(): List<List<Any?>> =
        query("SELECT id, text, createdAt, doneAt, startedAt FROM thought ORDER BY id", null).use { c ->
            generateSequence { if (c.moveToNext()) c else null }.map {
                fun time(column: Int) = if (it.isNull(column)) null else it.getLong(column)
                listOf(it.getLong(0), it.getString(1), it.getLong(2), time(3), time(4))
            }.toList()
        }

    @Test
    fun `alle Einträge aus Version 1 sind nach der Umstellung unverändert da, offene und erledigte`() = runTest {
        createVersion1()
        val expected = old.map { it + null }
        repeat(2) { ThoughtDatabase.open(context).run { try { assertEquals(expected, rows()) } finally { close() } } }

        val database = ThoughtDatabase.open(context)
        try {
            val dao = database.thoughts()
            assertEquals(listOf("Brot", "Milch"), dao.observeOpen().first().map { it.text })
            assertEquals(1, dao.start(1, Instant.ofEpochMilli(5)))
            assertEquals("keine Kennung wird doppelt vergeben", 8L, dao.insert(Thought(text = "neu", createdAt = Instant.now())))
        } finally {
            database.close()
        }
    }
}
