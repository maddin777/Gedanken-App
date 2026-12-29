package de.martin.gedanken.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import de.martin.gedanken.R
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Läuft gegen die echte Datenbankdatei, nicht gegen eine im Arbeitsspeicher. */
@RunWith(RobolectricTestRunner::class)
class ThoughtDaoTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: ThoughtDatabase
    private val dao get() = database.thoughts()

    private val nine = Instant.parse("2026-12-29T09:00:00Z")
    private val ten = Instant.parse("2026-12-29T10:00:00Z")
    private val eleven = Instant.parse("2026-12-29T11:00:00Z")

    @Before
    fun open() {
        database = ThoughtDatabase.open(context)
    }

    @After
    fun close() = database.close()

    private suspend fun openTexts() = dao.observeOpen().first().map { it.text }

    @Test
    fun `leere Datenbank liefert eine leere Liste`() = runTest {
        assertEquals(emptyList<String>(), openTexts())
    }

    @Test
    fun `gespeicherter Gedanke übersteht das Schließen der Datenbank`() = runTest {
        val id = dao.insert(Thought(text = "Müll rausbringen", createdAt = nine))
        database.close()
        open()

        assertEquals(listOf(Thought(id, "Müll rausbringen", nine)), dao.observeOpen().first())
    }

    @Test
    fun `eine beschädigte Datei wird beiseitegelegt statt gelöscht, und die App sagt es`() = runTest {
        dao.insert(Thought(text = "Müll rausbringen", createdAt = nine))
        database.close()
        val file = context.getDatabasePath("gedanken.db")
        val damaged = "kaputt ".repeat(2_000).toByteArray()
        file.writeBytes(damaged)
        open()

        assertEquals(listOf(context.getString(R.string.list_damaged)), openTexts())
        val kept = file.parentFile!!.listFiles()!!.single { "beschaedigt" in it.name && it.length() > 0 }
        assertArrayEquals(damaged, kept.readBytes())
        dao.insert(Thought(text = "geht weiter", createdAt = ten))
        database.close()
        open()
        assertEquals("der Hinweis kommt nur einmal", 2, openTexts().size)
    }

    @Test
    fun `eine neue Datenbank enthält keinen Hinweis und Ergänzen trifft nur den unveränderten Eintrag`() = runTest {
        val id = dao.insert(Thought(text = "vorläufig", createdAt = nine))
        assertEquals(0, dao.completeText(id, "anderer Stand", "fertig"))
        assertEquals(1, dao.completeText(id, "vorläufig", "fertig"))
        assertEquals(0, dao.discard(id, "vorläufig"))
        assertEquals(listOf("fertig"), openTexts())

        val done = dao.insert(Thought(text = "vorläufig", createdAt = ten))
        dao.markDone(done, eleven)
        assertEquals("abgehakt bleibt abgehakt", 0, dao.completeText(done, "vorläufig", "fertig"))

        val empty = dao.insert(Thought(text = "vorläufig", createdAt = eleven))
        assertEquals(1, dao.discard(empty, "vorläufig"))
        assertEquals(listOf("fertig"), openTexts())
    }

    @Test
    fun `neueste Aufnahme steht oben, auch wenn sie nicht zuletzt gespeichert wurde`() = runTest {
        dao.insert(Thought(text = "zehn", createdAt = ten))
        dao.insert(Thought(text = "elf", createdAt = eleven))
        dao.insert(Thought(text = "neun", createdAt = nine))

        assertEquals(listOf("elf", "zehn", "neun"), openTexts())
    }

    @Test
    fun `Ändern trifft nur den einen Eintrag und lässt die Aufnahmezeit stehen`() = runTest {
        val id = dao.insert(Thought(text = "Mlich kaufen", createdAt = nine))
        dao.insert(Thought(text = "Brot kaufen", createdAt = ten))

        assertEquals(1, dao.updateText(id, "Milch kaufen"))

        assertEquals(listOf("Brot kaufen", "Milch kaufen"), openTexts())
        assertEquals(nine, dao.observeOpen().first().last().createdAt)
    }

    @Test
    fun `abgehakter Eintrag ist weg und kommt an seinen alten Platz zurück`() = runTest {
        dao.insert(Thought(text = "neun", createdAt = nine))
        val id = dao.insert(Thought(text = "zehn", createdAt = ten))
        dao.insert(Thought(text = "elf", createdAt = eleven))

        assertEquals(1, dao.markDone(id, eleven))
        assertEquals(listOf("elf", "neun"), openTexts())

        assertEquals(1, dao.restore(id))
        assertEquals(listOf("elf", "zehn", "neun"), openTexts())
        assertEquals(null, dao.observeOpen().first()[1].doneAt)
    }

    @Test
    fun `unbekannter Eintrag meldet null Treffer`() = runTest {
        assertEquals(0, dao.updateText(99, "x"))
        assertEquals(0, dao.markDone(99, nine))
        assertEquals(0, dao.restore(99))
    }
}
