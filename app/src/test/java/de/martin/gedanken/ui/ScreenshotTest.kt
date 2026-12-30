package de.martin.gedanken.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import de.martin.gedanken.capture.CaptureActions
import de.martin.gedanken.capture.CaptureScreen
import de.martin.gedanken.capture.CaptureState
import de.martin.gedanken.capture.Problem
import de.martin.gedanken.data.Thought
import de.martin.gedanken.data.OpenList
import de.martin.gedanken.data.openList
import de.martin.gedanken.data.review
import de.martin.gedanken.drive.DriveActions
import de.martin.gedanken.drive.DriveProblem
import de.martin.gedanken.drive.DriveScreen
import de.martin.gedanken.drive.DriveState
import de.martin.gedanken.list.EditScreen
import de.martin.gedanken.list.Editing
import de.martin.gedanken.list.ListActions
import de.martin.gedanken.list.ListScreen
import de.martin.gedanken.list.Notice
import de.martin.gedanken.list.ReviewScreen
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Vergleicht jeden Bildschirm mit seinem Soll-Bild in docs/screenshots. Nach gewollten Änderungen neu aufnehmen mit
 * `gradlew testDebugUnitTest -PneueBilder` und die Bilder ansehen, bevor sie eingecheckt werden.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
class ScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val now = Instant.parse("2026-12-29T11:00:00Z")
    private val thoughts = listOf(
        "Paket bei der Post abholen" to 1L,
        "Mama anrufen und fragen, ob sie am Sonntag Zeit hat. Und den Schlüssel mitnehmen, der noch bei ihr liegt." to 2L,
        "Winterreifen aufziehen lassen" to 20L,
        "Idee für ein Geschenk: ein Kochkurs für zwei Personen" to 22L,
        "Nachschauen, warum das WLAN im Schlafzimmer so langsam ist" to 24L * 5,
    ).mapIndexed { i, (text, hours) -> Thought(i + 1L, text, now.minusSeconds(hours * 3600)) }
    private val zone = ZoneId.of("Europe/Berlin")
    private val open = openList(thoughts, now, zone)
    private val working = openList(thoughts.map { if (it.id == 3L) it.copy(startedAt = now) else it }, now, zone)
    private val done = review(
        listOf(1L, 2L, 3L, 20L, 100L).mapIndexed { i, hours -> thoughts[i].copy(doneAt = now.minusSeconds(hours * 3600)) },
        now,
        zone,
    )
    private val noActions = CaptureActions({}, {}, {}, {}, {}, {})

    @Composable
    private fun List(open: OpenList, notice: Notice? = null, driveNeedsUser: Boolean = false) =
        ListScreen(open, doneToday = 3, driveNeedsUser, notice, ListActions({}, {}, {}, {}, {}, {}, {}, {}, {}))

    @Composable
    private fun Drive(state: DriveState, problem: DriveProblem? = null) = DriveScreen(state, problem, DriveActions({}, {}, {}, {}))

    @Test
    fun listeHell() = shot("liste-hell") { List(open) }

    @Test
    @Config(qualifiers = "+night")
    fun listeDunkel() = shot("liste-dunkel") { List(open) }

    @Test
    fun listeLeer() = shot("liste-leer") { List(OpenList(null, emptyList())) }

    @Test
    fun inArbeitHell() = shot("in-arbeit-hell") { List(working) }

    @Test
    @Config(qualifiers = "+night")
    fun inArbeitDunkel() = shot("in-arbeit-dunkel") { List(working) }

    @Test
    @Config(qualifiers = "+night")
    fun listeMitDriveWarnung() = shot("liste-drive-warnung-dunkel") { List(open, driveNeedsUser = true) }

    @Test
    fun driveAus() = shot("drive-aus") { Drive(DriveState.Off, DriveProblem.NOT_DRIVE) }

    @Test
    fun driveGespeichert() = shot("drive-gespeichert") { Drive(DriveState.Saved(now)) }

    @Test
    @Config(qualifiers = "+night")
    fun driveKommtNichtAn() = shot("drive-kommt-nicht-an-dunkel") { Drive(DriveState.Missing, DriveProblem.NOT_SAVED) }

    @Test
    fun driveGrosseSchrift() {
        RuntimeEnvironment.setFontScale(2f)
        shot("drive-grosse-schrift") { Drive(DriveState.Protected, DriveProblem.HAS_CONTENT) }
    }

    @Test
    fun rueckblickHell() = shot("rueckblick-hell") { ReviewScreen(done, null, {}, {}, {}) }

    @Test
    @Config(qualifiers = "+night")
    fun rueckblickDunkel() = shot("rueckblick-dunkel") { ReviewScreen(done, Notice.Reopened(thoughts[0]), {}, {}, {}) }

    @Test
    fun rueckblickLeer() = shot("rueckblick-leer") { ReviewScreen(review(emptyList(), now, zone), null, {}, {}, {}) }

    @Test
    fun rueckblickGrosseSchrift() {
        RuntimeEnvironment.setFontScale(2f)
        shot("rueckblick-grosse-schrift") { ReviewScreen(done, null, {}, {}, {}) }
    }

    @Test
    fun rueckgaengig() = shot("liste-rueckgaengig") { List(open, Notice.Done(thoughts[0])) }

    @Test
    fun grosseSchrift() {
        RuntimeEnvironment.setFontScale(2f)
        shot("liste-grosse-schrift") { List(working, Notice.Done(thoughts[0]), driveNeedsUser = true) }
    }

    @Test
    fun aufnahme() = shot("aufnahme-hell") {
        CaptureScreen(CaptureState.Listening("Ich wollte Mama anrufen", micReady = true), noActions)
    }

    @Test
    fun erkennerLaedt() = shot("erkenner-laedt-hell") { CaptureScreen(CaptureState.Listening(micReady = true, slow = true), noActions) }

    @Test
    @Config(qualifiers = "+night")
    fun gespeichertBeiGesperrtemHandy() = shot("gesperrt-gespeichert-dunkel") {
        CaptureScreen(CaptureState.Saved("Ich wollte Mama anrufen"), noActions)
    }

    @Test
    @Config(qualifiers = "+night")
    fun nichtsVerstanden() = shot("nichts-verstanden-dunkel") {
        CaptureScreen(CaptureState.Typing(problem = Problem.NOTHING_HEARD), noActions)
    }

    @Test
    fun bearbeiten() = shot("bearbeiten-hell") {
        EditScreen(Editing(Thought(1, "Paket bei der Post abholen", Instant.EPOCH)), failed = false, {}, {}, {})
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        // Sonst blinkt der Textcursor mal ins Bild und mal nicht.
        compose.mainClock.autoAdvance = false
        compose.setContent { GedankenTheme(content) }
        compose.mainClock.advanceTimeBy(300)
        val actual = compose.runOnUiThread {
            // Nicht captureToImage: Das läuft unter Robolectric in eine Zeitüberschreitung.
            val view = compose.activity.window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        val expectedFile = File(System.getProperty("screenshots")!!, "$name.png")
        if (System.getProperty("neueBilder") == "true") {
            expectedFile.parentFile!!.mkdirs()
            save(actual, expectedFile)
            return
        }
        assertTrue("Soll-Bild fehlt: $expectedFile", expectedFile.exists())
        val expected = BitmapFactory.decodeFile(expectedFile.path)
        assertEquals("Größe", expected.width to expected.height, actual.width to actual.height)
        val different = differentPixels(expected, actual)
        if (different > 0) {
            val file = File("build/screenshots/$name.png").apply { parentFile!!.mkdirs() }
            save(actual, file)
            throw AssertionError("$name: $different Bildpunkte weichen ab. Ist-Bild: ${file.absolutePath}")
        }
    }

    private fun save(bitmap: Bitmap, file: File) {
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun differentPixels(a: Bitmap, b: Bitmap): Int {
        fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also {
            bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }
        val left = pixels(a)
        val right = pixels(b)
        return left.indices.count { i ->
            val x = left[i]
            val y = right[i]
            abs(Color.red(x) - Color.red(y)) > 16 || abs(Color.green(x) - Color.green(y)) > 16 ||
                abs(Color.blue(x) - Color.blue(y)) > 16
        }
    }
}
