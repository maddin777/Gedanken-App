package de.martin.gedanken.capture

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.service.quicksettings.TileService
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import de.martin.gedanken.GedankenApp
import de.martin.gedanken.MainActivity
import de.martin.gedanken.data.FakeThoughtDao
import de.martin.gedanken.data.Thought
import de.martin.gedanken.data.ThoughtDao
import de.martin.gedanken.drive.DriveFile
import de.martin.gedanken.drive.FakeDriveFile
import de.martin.gedanken.drive.PreferencesSyncStore
import de.martin.gedanken.drive.SyncRecord
import de.martin.gedanken.speech.FakeSpeech
import de.martin.gedanken.speech.SpeechEvent
import de.martin.gedanken.speech.SpeechFailure
import de.martin.gedanken.speech.SpeechInput
import java.time.Duration
import java.time.Instant
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** Echte Activities und echte Kachel, nur Erkenner und Datenbank sind Attrappen. */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = CaptureLaunchTest.TestApp::class,
    shadows = [CaptureLaunchTest.ShadowTile::class],
    qualifiers = "w411dp-h891dp-xhdpi",
)
class CaptureLaunchTest {

    class TestApp : GedankenApp() {
        val dao = FakeThoughtDao(Thought(1, "geheimer Eintrag", Instant.now()))
        val speeches = mutableListOf<FakeSpeech>()
        override fun thoughts(): ThoughtDao = dao
        val driveFile = FakeDriveFile()
        override fun driveFile(): DriveFile = driveFile
        override val io: CoroutineDispatcher = Dispatchers.Main.immediate
        override fun speechInput(): SpeechInput = FakeSpeech().also { speeches += it }
    }

    /** Robolectric 4.13 kennt die Variante mit PendingIntent (ab Android 14) noch nicht. */
    @Implements(TileService::class)
    class ShadowTile {
        @Implementation
        protected fun startActivityAndCollapse(pendingIntent: PendingIntent) = pendingIntent.send()
    }

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = RuntimeEnvironment.getApplication() as TestApp
    private val keyguard get() = shadowOf(app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager)
    private val texts get() = app.dao.all.value.map { it.text }
    private val listening get() = app.speeches.filter { it.micOpen }

    /** Verlassene Aufnahmen, die noch erkannt werden. */
    private val unfinished get() = app.speeches.filter { it.active && !it.micOpen }

    @Before
    fun allowMic() = shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)

    private val opened = mutableListOf<ActivityController<*>>()

    /** Offene Bildschirme lassen sonst spätere Compose-Tests im selben Prozess hängen (ListScreenTest, 60 s). */
    @After
    fun closeAll() {
        opened.forEach { it.close() }
        // Liegen gebliebene Nachrichten der Oberfläche verwirft Robolectric beim Testwechsel, dann wird Compose nie fertig.
        wait()
    }

    private fun <A : Activity> open(activity: Class<A>, intent: Intent): ActivityController<A> =
        Robolectric.buildActivity(activity, intent).also { opened += it }.setup()

    private fun tapTile(): Intent {
        Robolectric.buildService(CaptureTile::class.java).create().get().onClick()
        return checkNotNull(shadowOf(app).nextStartedActivity) { "Die Kachel öffnet nichts" }
    }

    private fun openByTile(): ActivityController<CaptureActivity> {
        val intent = tapTile()
        assertEquals(CaptureActivity::class.java.name, intent.component?.className)
        return open(CaptureActivity::class.java, intent)
    }

    private fun openByIcon() = open(MainActivity::class.java, Intent(Intent.ACTION_MAIN))

    private fun recordInApp() = openByIcon().also { compose.onNodeWithText("Neuer Gedanke").performClick() }

    private fun speak(text: String) {
        listening.single().emit(SpeechEvent.Ready)
        listening.single().emit(SpeechEvent.CaughtUp)
        listening.single().emit(SpeechEvent.Partial(text))
    }

    /** Der Erkenner ist mit der verlassenen Aufnahme fertig. */
    private fun finishUnseen() {
        unfinished.single().emit(SpeechEvent.Finished)
        wait()
    }

    private fun startedFrom(activity: Activity): Intent? = shadowOf(activity).nextStartedActivity

    /**
     * Nicht länger: Robolectric zeichnet im nächsten Test erst wieder, wenn dessen Uhr diese hier eingeholt hat. Ab fünf Sekunden
     * bricht dort jede Aufnahme ab, weil das Mikrofon scheinbar nicht startet.
     */
    private fun waitForTable() = wait(Duration.ofSeconds(3))

    private fun wait(time: Duration = Duration.ZERO) = shadowOf(Looper.getMainLooper()).idleFor(time)

    @Test
    fun `Kachel öffnet die Aufnahme und hört sofort zu`() {
        openByTile()
        assertEquals(1, listening.size)
        listening.single().emit(SpeechEvent.Ready)
        compose.onNodeWithText("Ich höre zu …").assertIsDisplayed()
    }

    @Test
    fun `das App-Symbol zeigt die Liste und nimmt erst auf Knopfdruck auf`() {
        val main = openByIcon()
        compose.onNodeWithText("geheimer Eintrag").assertIsDisplayed()
        main.pause().stop().restart().newIntent(Intent(Intent.ACTION_MAIN)).start().resume()
        assertTrue("auch beim zweiten Öffnen", app.speeches.isEmpty())
        compose.onNodeWithText("Neuer Gedanke").performClick()
        assertEquals(1, listening.size)
    }

    @Test
    fun `das App-Symbol führt auch aus dem Rückblick zurück zur Liste`() {
        val main = openByIcon()
        compose.onNodeWithText("Geschafft").performClick()
        compose.onNodeWithText("geheimer Eintrag").assertDoesNotExist()
        main.pause().stop().restart().newIntent(Intent(Intent.ACTION_MAIN)).start().resume()
        compose.onNodeWithText("geheimer Eintrag").assertIsDisplayed()
    }

    @Test
    fun `ein Gedanke über die Kachel kommt in die Tabelle, auch wenn die App nie offen war`() {
        PreferencesSyncStore(app).save(SyncRecord("drive:1", setUpAt = 0))
        app.onCreate() // Android startet die App nur für die Kachel.
        keyguard.setKeyguardLocked(true)
        openByTile()
        speak("aus der Kachel")
        listening.single().emit(SpeechEvent.Finished)
        waitForTable()
        val zip = ZipInputStream(app.driveFile.written.last().inputStream())
        val texts = generateSequence { zip.nextEntry }.map { zip.readBytes().decodeToString() }.toList()
        assertTrue(texts.any { "aus der Kachel" in it && "geheimer Eintrag" in it })
    }

    @Test
    fun `Öffnen der App holt eine offene Tabelle nach, und das Symbol führt aus Drive zurück zur Liste`() {
        PreferencesSyncStore(app).save(SyncRecord("drive:1", setUpAt = 0, failed = true))
        val main = openByIcon()
        waitForTable()
        assertEquals(1, app.driveFile.written.size)
        compose.onNodeWithText("Drive").performClick()
        compose.onNodeWithText("In Drive gespeichert.", substring = true).assertIsDisplayed()
        main.pause().stop().restart().newIntent(Intent(Intent.ACTION_MAIN)).start().resume()
        compose.onNodeWithText("geheimer Eintrag").assertIsDisplayed()
    }

    @Test
    fun `das App-Symbol fragt nicht ungebeten nach dem Mikrofon`() {
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        val main = openByIcon()
        assertNull(shadowOf(main.get()).lastRequestedPermission)
    }

    @Test
    fun `das App-Symbol führt auch von einer alten Fehlermeldung zurück zur Liste`() {
        val main = recordInApp()
        listening.single().emit(SpeechEvent.Finished)
        compose.onNodeWithText("Ich habe nichts verstanden.").assertIsDisplayed()
        main.pause().stop().restart().newIntent(Intent(Intent.ACTION_MAIN)).start().resume()
        compose.onNodeWithText("geheimer Eintrag").assertIsDisplayed()
    }

    @Test
    fun `entsperrt erscheint nach dem Sprechen die Liste, ohne neue Aufnahme`() {
        val capture = openByTile()
        speak("Fahrrad")
        listening.single().emit(SpeechEvent.Finished)
        wait()
        assertEquals(listOf("geheimer Eintrag", "Fahrrad"), texts)
        assertTrue(capture.get().isFinishing)

        val intent = checkNotNull(startedFrom(capture.get()))
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        capture.pause().stop().destroy()
        open(MainActivity::class.java, intent)
        compose.onNodeWithText("Fahrrad").assertIsDisplayed()
        assertTrue(listening.isEmpty())
    }

    @Test
    fun `gesperrt sind keine Einträge zu sehen, vorher, währenddessen und danach`() {
        keyguard.setKeyguardLocked(true)
        val capture = openByTile()
        compose.onNodeWithText("geheimer Eintrag").assertDoesNotExist()
        speak("Fahrrad")
        compose.onNodeWithText("Fahrrad").assertIsDisplayed()
        listening.single().emit(SpeechEvent.Finished)
        compose.onNodeWithText("Gespeichert").assertIsDisplayed()
        compose.onNodeWithText("geheimer Eintrag").assertDoesNotExist()
        assertFalse(capture.get().isFinishing)

        wait(Duration.ofSeconds(3))
        assertTrue(capture.get().isFinishing)
        assertNull("Gesperrt darf sich keine Liste öffnen", startedFrom(capture.get()))
        assertEquals(listOf("geheimer Eintrag", "Fahrrad"), texts)
    }

    @Test
    fun `Bildschirm aus mitten im Satz speichert und räumt den Sperrbildschirm auf`() {
        keyguard.setKeyguardLocked(true)
        val capture = openByTile()
        speak("halber Satz")
        capture.pause().stop()
        wait()
        assertEquals("sofort, falls Android die App beendet", listOf("geheimer Eintrag", "halber Satz"), texts)
        assertTrue(listening.isEmpty())
        assertTrue(capture.get().isFinishing)
    }

    @Test
    fun `gleich nach dem Sprechen weggelegt, wird es noch erkannt und gespeichert`() {
        keyguard.setKeyguardLocked(true)
        val capture = openByTile()
        val speech = listening.single()
        speech.emit(SpeechEvent.Ready)
        capture.pause().stop()
        wait()
        assertFalse(speech.micOpen)
        assertTrue(capture.get().isFinishing)
        assertEquals(listOf("geheimer Eintrag", "Aufnahme noch ohne Text"), texts)
        capture.destroy()
        speech.emit(SpeechEvent.Segment("schnell"))
        speech.emit(SpeechEvent.Finished)
        wait()
        assertEquals(listOf("geheimer Eintrag", "schnell"), texts)
    }

    @Test
    fun `Zurück speichert das Gesprochene trotzdem noch`() {
        val capture = openByTile()
        listening.single().emit(SpeechEvent.Ready)
        compose.runOnUiThread { capture.get().onBackPressedDispatcher.onBackPressed() }
        wait()
        assertTrue(capture.get().isFinishing)
        unfinished.single().emit(SpeechEvent.Segment("noch gesagt"))
        finishUnseen()
        assertEquals(listOf("geheimer Eintrag", "noch gesagt"), texts)
    }

    @Test
    fun `nichts gehört und weggelegt lässt keinen Bildschirm über der Sperre stehen`() {
        val capture = openByTile()
        listening.single().emit(SpeechEvent.Finished)
        compose.onNodeWithText("Ich habe nichts verstanden.").assertIsDisplayed()
        assertFalse(capture.get().isFinishing)
        capture.pause().stop()
        wait()
        assertTrue(capture.get().isFinishing)
        assertEquals(listOf("geheimer Eintrag"), texts)
    }

    @Test
    fun `scheitert das Speichern, bleibt der Bildschirm mit dem Text bestehen`() {
        val capture = openByTile()
        speak("wichtig")
        app.dao.error = IllegalStateException("Speicher voll")
        listening.single().emit(SpeechEvent.Finished)
        wait()
        assertFalse(capture.get().isFinishing)

        app.dao.error = null
        compose.onNodeWithText("Speichern").performClick()
        assertEquals(listOf("geheimer Eintrag", "wichtig"), texts)
    }

    @Test
    fun `scheitert das Speichern nach dem Weglegen, zeigt die App den Text wieder`() {
        keyguard.setKeyguardLocked(true)
        val capture = openByTile()
        speak("wichtig")
        app.dao.error = IllegalStateException("Speicher voll")
        capture.pause().stop().destroy()
        finishUnseen()
        assertEquals("wichtig", app.rescued.value)

        openByIcon()
        compose.onNodeWithText("wichtig").assertIsDisplayed()
        app.dao.error = null
        compose.onNodeWithText("Speichern").performClick()
        assertEquals(listOf("geheimer Eintrag", "wichtig"), texts)
        assertEquals("", app.rescued.value)
    }

    @Test
    fun `geretteter Text steht auch dann im Tippfeld, wenn vorher ein leeres offen war`() {
        val main = recordInApp()
        listening.single().emit(SpeechEvent.Ready)
        compose.onNodeWithText("Tippen").performClick()
        app.dao.error = IllegalStateException("Speicher voll")
        unfinished.single().emit(SpeechEvent.Segment("wichtig"))
        finishUnseen()
        assertEquals("das offene Feld bleibt ungestört", "wichtig", app.rescued.value)
        compose.runOnUiThread { main.get().onBackPressedDispatcher.onBackPressed() }
        compose.onNode(hasSetTextAction()).assertTextContains("wichtig")
    }

    @Test
    fun `gescheiterte Aufnahme und weggelegt hinterlässt einen Eintrag`() {
        keyguard.setKeyguardLocked(true)
        val capture = openByTile()
        listening.single().emit(SpeechEvent.Ready)
        listening.single().emit(SpeechEvent.Failed(SpeechFailure.OTHER))
        capture.pause().stop()
        wait()
        assertTrue(capture.get().isFinishing)
        assertEquals(listOf("geheimer Eintrag", "Aufnahme nicht erkannt"), texts)
    }

    @Test
    fun `scheitert das Speichern des Entwurfs beim Schließen, behält ihn die App`() {
        val capture = openByTile()
        compose.onNodeWithText("Tippen").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Entwurf")
        app.dao.error = IllegalStateException("Speicher voll")
        capture.pause().stop()
        wait()
        assertTrue(capture.get().isFinishing)
        assertEquals("Entwurf", app.rescued.value)
        capture.destroy()
        wait()

        app.dao.error = null
        openByIcon()
        compose.onNodeWithText("Speichern").performClick()
        assertEquals("genau einmal", listOf("geheimer Eintrag", "Entwurf"), texts)
    }

    @Test
    fun `zweiter Tipp auf die Kachel nimmt einfach weiter auf`() {
        val capture = openByTile()
        speak("erster Teil")
        capture.pause().newIntent(tapTile()).resume()
        assertEquals(1, app.speeches.single().starts)
        compose.onNodeWithText("erster Teil").assertIsDisplayed()
    }

    @Test
    fun `Kachel bei offenem Entwurf speichert ihn und nimmt danach auf`() {
        val capture = openByTile()
        compose.onNodeWithText("Tippen").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Entwurf")
        app.dao.insertMillis = 50
        capture.pause().newIntent(tapTile()).resume()
        wait(Duration.ofMillis(100))
        assertEquals(listOf("geheimer Eintrag", "Entwurf"), texts)
        assertFalse(capture.get().isFinishing)
        assertEquals(1, listening.size)
    }

    @Test
    fun `Kachel während einer Aufnahme in der App sichert die alte und nimmt neu auf`() {
        val main = recordInApp()
        speak("aus der App")
        main.pause()
        openByTile() // Der neue Bildschirm läuft schon, bevor der alte verschwindet.
        assertEquals("genau ein offenes Mikrofon", 1, listening.size)
        main.stop()
        finishUnseen()
        assertEquals("die alte bricht die neue nicht ab", 1, listening.size)
        speak("aus der Kachel")
        listening.single().emit(SpeechEvent.Finished)
        wait()
        assertEquals(listOf("geheimer Eintrag", "aus der App", "aus der Kachel"), texts)
    }

    @Test
    fun `App geöffnet und aufgenommen während einer Aufnahme der Kachel sichert die alte und lässt die neue laufen`() {
        val capture = openByTile()
        speak("aus der Kachel")
        capture.pause()
        recordInApp()
        finishUnseen()
        assertEquals(listOf("geheimer Eintrag", "aus der Kachel"), texts)
        assertTrue(capture.get().isFinishing)
        // Der Aufruf der Liste würde die neue Aufnahme beenden.
        assertNull(startedFrom(capture.get()))
        assertEquals(1, listening.size)
    }

    /** So startet Android die App manchmal selbst (gesehen am 29.12.2026): neuer Bildschirm, der alte läuft noch. */
    @Test
    fun `App zweimal geöffnet sichert die erste Aufnahme`() {
        val old = recordInApp()
        speak("erste")
        old.pause()
        openByIcon()
        old.stop().destroy()
        finishUnseen()
        assertTrue(listening.isEmpty())
        assertEquals(listOf("geheimer Eintrag", "erste"), texts)
    }

    @Test
    fun `ohne Mikrofon-Erlaubnis bei gesperrtem Handy wird erst entsperrt`() {
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        keyguard.setKeyguardLocked(true)
        val capture = openByTile()
        assertNull("Die Frage käme hinter der Sperre", shadowOf(capture.get()).lastRequestedPermission)
        keyguard.setKeyguardLocked(false)
        assertEquals(
            listOf(Manifest.permission.RECORD_AUDIO),
            shadowOf(capture.get()).lastRequestedPermission.requestedPermissions.toList(),
        )
    }
}
