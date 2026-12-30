package de.martin.gedanken.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import de.martin.gedanken.capture.CaptureActions
import de.martin.gedanken.capture.CaptureFlow
import de.martin.gedanken.capture.CaptureScreen
import de.martin.gedanken.capture.CaptureState
import de.martin.gedanken.capture.Problem
import de.martin.gedanken.data.FakeThoughtDao
import de.martin.gedanken.data.Thought
import de.martin.gedanken.drive.DriveSync
import de.martin.gedanken.drive.FakeDriveFile
import de.martin.gedanken.drive.MemorySyncStore
import de.martin.gedanken.list.ListModel
import de.martin.gedanken.speech.FakeSpeech
import de.martin.gedanken.speech.SpeechEvent
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Bedient die ganze App über ihre Oberfläche, nur Erkenner und Datenbank sind Attrappen. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
class ListScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val now = Instant.parse("2026-12-29T11:00:00Z")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val speech = FakeSpeech()
    private val drive = FakeDriveFile()

    /** Eigene Uhr für den Abgleich, die der Oberfläche läuft im Test nicht von allein weiter. */
    private val driveScope = TestScope(UnconfinedTestDispatcher())

    /** Was die Dateiauswahl liefert. */
    private var chosen = "drive:1"

    @After
    fun stop() = scope.cancel()

    private fun show(vararg thoughts: Thought): FakeThoughtDao {
        val dao = FakeThoughtDao(*thoughts)
        val flow = CaptureFlow({ speech }, dao, scope, "noch ohne Text", "nicht erkannt", {}, { now })
        val list = ListModel(dao, scope, { now }, { ZoneId.of("Europe/Berlin") })
        val sync = DriveSync(dao, drive, MemorySyncStore(), driveScope, UnconfinedTestDispatcher(driveScope.testScheduler), { true }, { false }, { now })
        sync.start()
        compose.setContent {
            GedankenTheme { GedankenScreen(flow, list, sync, onRecord = flow::start, onChoosePlace = { sync.choose(chosen) }) }
        }
        return dao
    }

    private fun thought(id: Long, text: String, hoursAgo: Long) = Thought(id, text, now.minusSeconds(hoursAgo * 3600))

    @Test
    fun `Tage stehen als Heute, Gestern und Datum da`() {
        show(thought(1, "Milch", 1), thought(2, "Brot", 20), thought(3, "Geschenk", 24 * 5))
        compose.onNodeWithText("Heute").assertIsDisplayed()
        compose.onNodeWithText("Gestern").assertIsDisplayed()
        compose.onNodeWithText("Donnerstag, 24. Dezember 2026").assertIsDisplayed()
    }

    @Test
    fun `leere Liste sagt, dass nichts offen ist`() {
        show()
        compose.onNodeWithText("Nichts offen.").assertIsDisplayed()
        compose.onNodeWithText("Neuer Gedanke").assertIsDisplayed()
    }

    @Test
    fun `in Arbeit nehmen zeigt den Eintrag oben, Beenden und Abhaken gehen auch, wenn er der einzige ist`() {
        val dao = show(thought(1, "Milch", 1))
        compose.onNodeWithText("In Arbeit").assertDoesNotExist()
        compose.onNodeWithContentDescription("Milch in Arbeit nehmen").performClick()
        compose.onNodeWithText("In Arbeit").assertIsDisplayed()
        compose.onNodeWithText("Milch").assertIsDisplayed()
        compose.onNodeWithText("Heute").assertDoesNotExist()
        compose.onNodeWithText("Nichts offen.").assertDoesNotExist()

        compose.onNodeWithContentDescription("Milch nicht mehr in Arbeit").performClick()
        compose.onNodeWithText("In Arbeit").assertDoesNotExist()
        compose.onNodeWithText("Heute").assertIsDisplayed()

        compose.onNodeWithContentDescription("Milch in Arbeit nehmen").performClick()
        compose.onNodeWithContentDescription("Milch abhaken").performClick()
        compose.onNodeWithText("Nichts offen.").assertIsDisplayed()
        assertEquals(now, dao.all.value.single().doneAt)
    }

    @Test
    fun `weit unten begonnen ist der Eintrag gleich oben zu sehen`() {
        show(*sixty())
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Eintrag 5"))
        compose.onNodeWithContentDescription("Eintrag 5 in Arbeit nehmen").performClick()
        compose.onNodeWithText("In Arbeit").assertIsDisplayed()
        compose.onNodeWithText("Eintrag 5").assertIsDisplayed()
    }

    @Test
    fun `neuer Eintrag ist auch neben einem sehr langen in Arbeit zu sehen`() {
        val long = Thought(500, "sehr lang\n".repeat(80), now.minusSeconds(60), startedAt = now)
        val dao = show(long, *sixty())
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Eintrag 5"))
        compose.runOnIdle { dao.all.value += Thought(1000, "ganz neu", now) }
        compose.onNodeWithText("ganz neu").assertIsDisplayed()
    }

    @Test
    fun `Rückblick zeigt Geschafftes, wieder öffnen bringt es in die Liste, Zurück führt zur Liste`() {
        show(thought(1, "Milch", 1), thought(2, "Brot", 2))
        compose.onNodeWithText("Geschafft").assertIsDisplayed()
        compose.onNodeWithContentDescription("Milch abhaken").performClick()
        compose.onNodeWithText("Heute geschafft: 1").performClick()
        compose.onNodeWithText("Heute: 1").assertIsDisplayed()
        compose.onNodeWithText("Diese Woche: 1").assertIsDisplayed()
        compose.onNodeWithText("Milch").assertIsDisplayed()
        compose.onNodeWithText("Brot").assertDoesNotExist()

        compose.onNodeWithContentDescription("Milch wieder öffnen").performClick()
        compose.onNodeWithText("Wieder offen").assertIsDisplayed()
        compose.onNodeWithText("Diese Woche ist noch nichts abgehakt.").assertIsDisplayed()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Milch").assertIsDisplayed()
        compose.onNodeWithText("Brot").assertIsDisplayed()

        compose.onNodeWithText("Geschafft").performClick()
        compose.onNodeWithText("Zur Liste").performClick()
        compose.onNodeWithText("Neuer Gedanke").assertIsDisplayed()
    }

    private fun waitForDrive() = compose.runOnIdle { driveScope.advanceTimeBy(10_000) }

    @Test
    fun `Drive einrichten, Stand sehen und abschalten`() {
        show(thought(1, "Milch", 1))
        compose.onNodeWithText("Drive").performClick()
        compose.onNodeWithText("auch bei Google", substring = true).assertIsDisplayed()
        chosen = "downloads:1"
        compose.onNodeWithText("Ort in Drive wählen").performClick()
        compose.onNodeWithText("Bitte wähle einen Ort in Google Drive.", substring = true).assertIsDisplayed()

        chosen = "drive:1"
        compose.onNodeWithText("Ort in Drive wählen").performClick()
        compose.onNodeWithText("Bitte wähle einen Ort in Google Drive.", substring = true).assertDoesNotExist()
        waitForDrive()
        compose.onNodeWithText("In Drive gespeichert.", substring = true).assertIsDisplayed()
        assertEquals(1, drive.written.size)

        compose.onNodeWithText("Abgleich abschalten").performClick()
        compose.onNodeWithText("Ort in Drive wählen").assertIsDisplayed()
        compose.onNodeWithText("Zur Liste").performClick()
        compose.onNodeWithText("Milch").assertIsDisplayed()
    }

    @Test
    fun `scheitert die Tabelle, steht es dauerhaft in der Liste und führt zum Nachholen`() {
        val dao = show(thought(1, "Milch", 1))
        val alert = "Die Tabelle in Drive ist nicht aktuell. Hier antippen."
        compose.onNodeWithText("Drive").performClick()
        compose.onNodeWithText("Ort in Drive wählen").performClick()
        waitForDrive()
        compose.onNodeWithText("In Drive gespeichert.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Zur Liste").performClick()
        compose.onNodeWithText(alert).assertDoesNotExist()

        drive.error = java.io.IOException("voll")
        compose.runOnIdle { dao.all.value += Thought(2, "Brot", now) }
        waitForDrive()
        compose.onNodeWithText(alert, substring = true).assertIsDisplayed()
        compose.mainClock.advanceTimeBy(60_000)
        compose.onNodeWithText(alert).assertIsDisplayed()
        compose.onNodeWithText("Brot").assertIsDisplayed()

        compose.onNodeWithText(alert).performClick()
        drive.error = null
        compose.onNodeWithText("Nochmal versuchen").performClick()
        waitForDrive()
        compose.onNodeWithText("In Drive gespeichert.", substring = true).assertIsDisplayed()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText(alert).assertDoesNotExist()
        compose.onNodeWithText("Neuer Gedanke").assertIsDisplayed()
    }

    @Test
    fun `Abhaken lässt den Eintrag verschwinden, Rückgängig holt ihn zurück`() {
        show(thought(1, "Milch", 1), thought(2, "Brot", 2))
        compose.onNodeWithContentDescription("Milch abhaken").performClick()
        compose.onNodeWithText("Milch").assertDoesNotExist()
        compose.onNodeWithText("Brot").assertIsDisplayed()

        compose.onNodeWithText("Rückgängig").performClick()
        compose.onNodeWithText("Milch").assertIsDisplayed()
        compose.onNodeWithText("Rückgängig").assertDoesNotExist()
    }

    @Test
    fun `gesprochener Gedanke steht ohne weiteren Tipp in der Liste`() {
        show(thought(1, "Milch", 1))
        compose.onNodeWithText("Neuer Gedanke").performClick()
        compose.runOnIdle {
            speech.emit(SpeechEvent.Ready)
            speech.emit(SpeechEvent.Partial("Fahrrad"))
        }
        compose.onNodeWithText("Fahrrad").assertIsDisplayed()
        compose.onNodeWithText("Ich höre zu …").assertIsDisplayed()
        compose.runOnIdle {
            speech.emit(SpeechEvent.Segment("Fahrrad reparieren."))
            speech.emit(SpeechEvent.Finished)
        }
        compose.onNodeWithText("Heute").assertIsDisplayed()
        compose.onNodeWithText("Fahrrad reparieren.").assertIsDisplayed()
        compose.onNodeWithText("Milch").assertIsDisplayed()
    }

    @Test
    fun `Tippen speichert, und leer lässt sich nicht speichern`() {
        show()
        compose.onNodeWithText("Tippen").performClick()
        compose.onNodeWithText("Speichern").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("Getippt")
        compose.onNodeWithText("Speichern").performClick()
        compose.onNodeWithText("Heute").assertIsDisplayed()
        compose.onNodeWithText("Getippt").assertIsDisplayed()
    }

    @Test
    fun `Eintrag antippen und Text korrigieren`() {
        val dao = show(thought(1, "Mlich", 1))
        compose.onNodeWithText("Mlich").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Milch")
        compose.onNodeWithText("Speichern").performClick()
        compose.onNodeWithText("Milch").assertIsDisplayed()
        compose.onNodeWithText("Heute").assertIsDisplayed()
        assertEquals("Milch", dao.all.value.single().text)
    }

    @Test
    fun `Zurück-Taste sichert den halb getippten Gedanken und zeigt die Liste`() {
        show()
        compose.onNodeWithText("Tippen").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("halb")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Heute").assertIsDisplayed()
        compose.onNodeWithText("halb").assertIsDisplayed()
    }

    @Test
    fun `neuer Eintrag ist auch bei langer, gescrollter Liste zu sehen`() {
        val dao = show(*sixty())
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Eintrag 5"))
        compose.onNodeWithText("Eintrag 60").assertDoesNotExist()
        compose.runOnIdle { dao.all.value = listOf(Thought(1000, "ganz neu", now)) + dao.all.value }
        compose.onNodeWithText("ganz neu").assertIsDisplayed()
        compose.onNodeWithText("Heute").assertIsDisplayed()
    }

    @Test
    fun `nach dem Korrigieren steht die Liste noch an derselben Stelle`() {
        show(*sixty())
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Eintrag 5"))
        compose.onNodeWithText("Eintrag 5").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("korrigiert")
        compose.onNodeWithText("Speichern").performClick()
        compose.onNodeWithText("korrigiert").assertIsDisplayed()
    }

    /** Eintrag 60 ist der neueste und steht oben. */
    private fun sixty() = (60L downTo 1L).map { thought(it, "Eintrag $it", 85 - it) }.toTypedArray()

    /** Das Tippfeld hat einen eigenen Stand. Ohne neue Kennung bliebe es leer, und Weitertippen ersetzte den Text. */
    @Test
    fun `geretteter Text ersetzt ein schon offenes leeres Tippfeld`() {
        var state by mutableStateOf<CaptureState>(CaptureState.Typing())
        compose.setContent { GedankenTheme { CaptureScreen(state, CaptureActions({}, {}, {}, {}, {}, {})) } }
        compose.runOnIdle { state = CaptureState.Typing("wichtig", Problem.SAVE_FAILED, field = 1) }
        compose.onNode(hasSetTextAction()).assertTextContains("wichtig")
    }
}
