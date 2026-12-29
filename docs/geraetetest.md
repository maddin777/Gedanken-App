# Gerätetest

Pixel 7 Pro, Android 17 (CP4A.261205.008.B2), 29.12.2026. Der Nutzer hat gesprochen und getippt. Die Belege stammen aus
dem Android-Protokoll des Handys und aus der Datenbank der App. Eigene Gedanken des Nutzers stehen hier nicht, nur die
Testsätze.

## Runde 1 (Stand Einheit 6)

| Probe | Ergebnis | Beleg |
|---|---|---|
| 1. Kachel bei gesperrtem Handy, mit "Fertig" | bestanden | Sperre laut System von 22:06:06 bis 22:06:33 aktiv, Aufnahme ab 22:06:14, gespeichert 22:06:23, Bildschirm schließt 2 s später, die Liste wurde nicht geöffnet. Eintrag: "Test 1 gesperrt." |
| 2. Kachel bei entsperrtem Handy, ohne weiteren Tipp | bestanden | Aufnahme ab 22:06:43, Ende durch die Stille-Uhr 22:06:52, gespeichert 22:06:53, Liste öffnet sich sofort und nimmt nicht neu auf. Eintrag: "Test 2. Kachel!" |
| 3. Kachel während einer Aufnahme in der App | **Fehler gefunden** | 22:07:20: Aufnahme der App gespeichert ("Test 3, App Test!"). Der Start danach scheiterte mit Fehler 8 (Erkenner belegt), erst ein zweiter Start der Kachel 0,2 s später lief ("Test 4. Kachel!"). |
| 4. Flugmodus, ohne weiteren Tipp | nur über das App-Symbol belegt | Flugmodus laut System von 22:07:48 bis 22:08:08, Aufnahme ab 22:07:51, gespeichert 22:08:04 ("Test 5. Flugmodus!"). Gestartet wurde über das App-Symbol, gefordert ist die Kachel. |

Bei gesperrtem Handy war das Mikrofon 0,16 s nach dem Start des Bildschirms offen. Kein Absturz.

**Behoben nach Runde 1:** Ist der Erkenner noch belegt, versucht es die App bis zu 15-mal im Abstand von 0,2 s, bevor sie
einen Fehler meldet (drei neue Tests in CaptureFlowTest). Proben 3 und 4 werden wiederholt.

## Runde 2

Noch offen: Proben 3 und 4, Abhaken und Rückgängig, große Schrift, Neustart des Handys.
