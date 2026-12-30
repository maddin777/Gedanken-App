package de.martin.gedanken.list

import de.martin.gedanken.data.DayKind
import de.martin.gedanken.data.FakeThoughtDao
import de.martin.gedanken.data.Thought
import java.time.Instant
import java.time.ZoneId
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListModelTest {

    private var time = Instant.parse("2026-12-29T22:58:00Z") // 23:58 in Berlin
    private val milk = Thought(1, "Milch", time.minusSeconds(60))
    private val bread = Thought(2, "Brot", time.minusSeconds(30))
    private val dao = FakeThoughtDao(milk, bread)
    private val errors = mutableListOf<Exception>()

    private fun TestScope.model(): ListModel {
        val model = ListModel(dao, backgroundScope, { time }, { ZoneId.of("Europe/Berlin") }, { errors += it })
        backgroundScope.launch { model.open.collect {} }
        backgroundScope.launch { model.review.collect {} }
        runCurrent()
        return model
    }

    private fun ListModel.texts() = open.value?.groups.orEmpty().flatMap { it.thoughts }.map { it.text }

    @Test
    fun `Abhaken blendet aus, Rückgängig holt zurück`() = runTest {
        val model = model()
        model.check(bread)
        runCurrent()
        assertEquals(listOf("Milch"), model.texts())
        assertEquals(Notice.Done(bread), model.notice.value)

        model.undo()
        runCurrent()
        assertEquals(listOf("Brot", "Milch"), model.texts())
        assertEquals(null, model.notice.value)
    }

    @Test
    fun `in Arbeit steht ein Eintrag für sich, ein anderer löst ihn ab, Beenden bringt ihn zu seinem Tag zurück`() = runTest {
        val model = model()
        model.start(milk)
        runCurrent()
        assertEquals("Milch", model.open.value!!.current?.text)
        assertEquals(listOf("Brot"), model.texts())

        model.start(bread)
        runCurrent()
        assertEquals("Brot", model.open.value!!.current?.text)
        assertEquals(listOf("Milch"), model.texts())

        model.stop(bread)
        runCurrent()
        assertEquals(null, model.open.value!!.current)
        assertEquals(listOf("Brot", "Milch"), model.texts())
        assertEquals(null, model.notice.value)
    }

    @Test
    fun `in Arbeit abhaken, Rückgängig bringt es in Arbeit zurück, Textändern lässt es in Arbeit`() = runTest {
        val model = model()
        model.start(milk)
        runCurrent()
        model.check(model.open.value!!.current!!)
        runCurrent()
        assertEquals(null, model.open.value!!.current)
        model.undo()
        runCurrent()
        model.edit(model.open.value!!.current!!)
        model.changeEdit("Hafermilch")
        model.saveEdit()
        runCurrent()
        assertEquals("Hafermilch", model.open.value!!.current?.text)
    }

    @Test
    fun `Beginnen eines verschwundenen Eintrags gilt als Fehler und lässt den anderen in Arbeit`() = runTest {
        val model = model()
        model.start(milk)
        model.start(Thought(99, "gibt es nicht", time))
        runCurrent()
        assertEquals(Notice.Failed, model.notice.value)
        assertEquals("Milch", model.open.value!!.current?.text)
    }

    @Test
    fun `Rückgängig bleibt fünf Sekunden, danach ist der Eintrag weg, aber nicht gelöscht`() = runTest {
        val model = model()
        model.check(bread)
        runCurrent()
        advanceTimeBy(ListModel.NOTICE_TIME - 1.milliseconds)
        assertEquals(Notice.Done(bread), model.notice.value)
        advanceTimeBy(2)
        assertEquals(null, model.notice.value)

        model.undo()
        runCurrent()
        assertEquals(listOf("Milch"), model.texts())
        assertEquals(2, dao.all.value.size)
    }

    @Test
    fun `beim zweiten Abhaken beginnen die fünf Sekunden neu und gelten dem zweiten`() = runTest {
        val model = model()
        model.check(bread)
        advanceTimeBy(4_000)
        model.check(milk)
        advanceTimeBy(4_000)
        assertEquals(Notice.Done(milk), model.notice.value)
        model.undo()
        runCurrent()
        assertEquals(listOf("Milch"), model.texts())
    }

    @Test
    fun `nach Mitternacht wird aus Heute Gestern, auch bei offener Liste`() = runTest {
        val model = model()
        assertEquals(DayKind.TODAY, model.open.value!!.groups.single().kind)
        time = time.plusSeconds(180)
        advanceTimeBy(1.minutes + 1.milliseconds)
        assertEquals(DayKind.YESTERDAY, model.open.value!!.groups.single().kind)
    }

    @Test
    fun `Abgehaktes steht im Rückblick, wieder öffnen und Rückgängig behalten den Zeitpunkt`() = runTest {
        val model = model()
        model.check(milk)
        runCurrent()
        val done = model.review.value!!.groups.single().thoughts.single()
        assertEquals(milk.copy(doneAt = time), done)
        val doneAt = time
        time = time.plusSeconds(60)

        model.reopen(done)
        runCurrent()
        assertEquals(0, model.review.value!!.week)
        assertEquals(listOf("Brot", "Milch"), model.texts())
        assertEquals(Notice.Reopened(done), model.notice.value)

        model.undo()
        runCurrent()
        assertEquals(listOf("Brot"), model.texts())
        assertEquals("nicht der Zeitpunkt des Rückgängig", doneAt, dao.all.value.first().doneAt)
    }

    @Test
    fun `nach Mitternacht zählt der offene Rückblick wieder ab null`() = runTest {
        val model = model()
        model.check(milk)
        runCurrent()
        assertEquals(1, model.review.value!!.today)
        time = time.plusSeconds(180)
        advanceTimeBy(1.minutes + 1.milliseconds)
        assertEquals(0 to 1, model.review.value!!.run { today to week })
    }

    @Test
    fun `Text ändern, Abbrechen und leerer Text`() = runTest {
        val model = model()
        model.edit(milk)
        model.changeEdit(" Hafermilch ")
        model.saveEdit()
        runCurrent()
        assertEquals(listOf("Brot", "Hafermilch"), model.texts())
        assertEquals(null, model.editing.value)

        model.edit(bread)
        model.changeEdit("verworfen")
        model.cancelEdit()
        model.edit(bread)
        model.changeEdit("  ")
        model.saveEdit()
        runCurrent()
        assertEquals(listOf("Brot", "Hafermilch"), model.texts())
    }

    @Test
    fun `App verlassen speichert die angefangene Änderung`() = runTest {
        val model = model()
        model.edit(milk)
        model.changeEdit("Milch und Eier")
        model.leave()
        runCurrent()
        assertEquals(listOf("Brot", "Milch und Eier"), model.texts())
    }

    /** Beim Bearbeiten wird die Erkennung im Hintergrund fertig und ändert oder entfernt denselben Eintrag. */
    private val backgroundChanges = mapOf<String, suspend () -> Unit>(
        "Hafermilch" to { dao.replaceText(milk.id, "Milch", "Hafermilch") },
        "" to { dao.discard(milk.id, "Milch") },
    )

    @Test
    fun `ohne Änderung geöffnet und verlassen überschreibt nichts, was inzwischen erkannt wurde`() = runTest {
        listOf(ListModel::leave, ListModel::saveEdit).forEach { end ->
            backgroundChanges.forEach { (recognized, change) ->
                dao.all.value = listOf(milk)
                val model = model()
                model.edit(milk)
                change()
                end(model)
                runCurrent()
                assertEquals(listOf(recognized).filter { it.isNotEmpty() }, model.texts())
                assertEquals(null, model.editing.value)
            }
        }
    }

    @Test
    fun `Getipptes und inzwischen Erkanntes bleiben beide erhalten`() = runTest {
        listOf(ListModel::leave, ListModel::saveEdit).forEach { end ->
            backgroundChanges.forEach { (recognized, change) ->
                dao.all.value = listOf(milk)
                val model = model()
                model.edit(milk)
                model.changeEdit("von Hand")
                change()
                end(model)
                runCurrent()
                assertEquals(listOf("von Hand", recognized).filter { it.isNotEmpty() }, model.texts())
                assertEquals(null, model.editing.value)
                assertEquals(null, model.notice.value)
                assertEquals("bleibt bei seinem Tag", milk.createdAt, dao.all.value.last().createdAt)
            }
        }
    }

    @Test
    fun `doppelter Tipp auf Speichern legt keinen zweiten Eintrag an`() = runTest {
        val model = model()
        dao.insertMillis = 50
        model.edit(milk)
        model.changeEdit("Hafermilch")
        model.saveEdit()
        model.saveEdit()
        model.leave()
        advanceTimeBy(500)
        assertEquals(listOf("Brot", "Hafermilch"), model.texts())
    }

    @Test
    fun `scheitert das Schreiben, steht es da und nichts geht verloren`() = runTest {
        val model = model()
        dao.error = IllegalStateException("Speicher voll")
        model.check(bread)
        runCurrent()
        assertEquals(Notice.Failed, model.notice.value)
        assertEquals(listOf("Brot", "Milch"), model.texts())

        model.edit(milk)
        model.changeEdit("wichtig")
        model.saveEdit()
        runCurrent()
        assertEquals(Editing(milk, "wichtig"), model.editing.value)
        assertEquals(2, errors.size)
    }

    @Test
    fun `trifft das Schreiben keinen Eintrag, gilt das als Fehler`() = runTest {
        val model = model()
        model.check(Thought(99, "gibt es nicht", time))
        runCurrent()
        assertEquals(Notice.Failed, model.notice.value)
    }
}
