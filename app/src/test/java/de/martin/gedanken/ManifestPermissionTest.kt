package de.martin.gedanken

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Die App selbst geht nie ins Internet, auch der Abgleich mit Drive läuft über die Drive-App. Das zusammengeführte Manifest
 * darf keine INTERNET-Berechtigung enthalten,
 * auch keine, die eine Bibliothek mitbringt. Die Pfade übergibt app/build.gradle.kts.
 */
class ManifestPermissionTest {

    @Test
    fun `Debug-Manifest hat keine INTERNET-Berechtigung`() = assertNoInternet("debug")

    @Test
    fun `Release-Manifest hat keine INTERNET-Berechtigung`() = assertNoInternet("release")

    /** Ohne den Eintrag findet Android 17 den Erkenner nicht (Absturz in der Sprachprobe, 29.12.2026). */
    @Test
    fun `Manifest macht den Erkennungsdienst sichtbar`() {
        val queries = manifest("debug").getElementsByTagName("queries")
        val actions = (0 until queries.length).flatMap { names(queries.item(it) as Element, "action") }
        assertTrue("queries: $actions", "android.speech.RecognitionService" in actions)
    }

    @Test
    fun `nur der Aufnahme-Bildschirm erscheint über der Sperre, und andere Apps können ihn nicht öffnen`() {
        val nodes = manifest("debug").getElementsByTagName("activity")
        val overLock = (0 until nodes.length).map { nodes.item(it) as Element }
            .filter { it.getAttributeNS(ANDROID_NS, "showWhenLocked") == "true" }
        assertEquals(
            listOf("de.martin.gedanken.capture.CaptureActivity" to "false"),
            overLock.map { it.getAttributeNS(ANDROID_NS, "name") to it.getAttributeNS(ANDROID_NS, "exported") },
        )
    }

    private fun assertNoInternet(variant: String) {
        val permissions = listOf("uses-permission", "uses-permission-sdk-23").flatMap { names(manifest(variant), it) }
        assertFalse("Berechtigungen: $permissions", "android.permission.INTERNET" in permissions)
    }

    private fun manifest(variant: String): Element {
        // Fehlt der Pfad, ist der Test rot und nicht übersprungen.
        val path = checkNotNull(System.getProperty("mergedManifest.$variant")) {
            "mergedManifest.$variant fehlt, Test über Gradle starten"
        }
        val manifest = DocumentBuilderFactory.newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(File(path))
            .documentElement
        assertEquals("falsche Datei: $path", "de.martin.gedanken", manifest.getAttribute("package"))
        return manifest
    }

    private fun names(parent: Element, tag: String): List<String> {
        val nodes = parent.getElementsByTagName(tag)
        return (0 until nodes.length).map { (nodes.item(it) as Element).getAttributeNS(ANDROID_NS, "name") }
    }

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }
}
