package de.martin.gedanken

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.w3c.dom.Element

/**
 * Alles bleibt auf dem Handy: Das zusammengeführte Manifest darf keine INTERNET-Berechtigung enthalten,
 * auch keine, die eine Bibliothek mitbringt. Die Pfade übergibt app/build.gradle.kts.
 */
class ManifestPermissionTest {

    @Test
    fun `Debug-Manifest hat keine INTERNET-Berechtigung`() = assertNoInternet("debug")

    @Test
    fun `Release-Manifest hat keine INTERNET-Berechtigung`() = assertNoInternet("release")

    private fun assertNoInternet(variant: String) {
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

        val permissions = listOf("uses-permission", "uses-permission-sdk-23").flatMap { tag ->
            val nodes = manifest.getElementsByTagName(tag)
            (0 until nodes.length).map { (nodes.item(it) as Element).getAttributeNS(ANDROID_NS, "name") }
        }
        assertFalse("Berechtigungen: $permissions", "android.permission.INTERNET" in permissions)
    }

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }
}
