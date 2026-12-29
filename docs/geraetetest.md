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

## Runde 2 (mit der Korrektur aus Runde 1)

Der Nutzer meldete: alles geklappt, nur nach dem Neustart habe die App mehrmals nichts gehört. Das Protokoll zeigt mehr.

| Probe | Ergebnis | Beleg |
|---|---|---|
| A. Kachel während einer Aufnahme in der App | **Fehler gefunden** | 22:21:56: "Test 6, App" gespeichert, die Aufnahme der Kachel scheiterte diesmal mit Fehler 11 (Dienst getrennt). Ein siebter Testsatz fehlt in der Datenbank. |
| B. Flugmodus über die Kachel | gespeichert | Start über die Kachel 22:22:22, Ende durch die Stille-Uhr, "Text Test 8. Flugmodus!". Dass der Flugmodus an war, sagt nur der Nutzer, das Protokoll des Systems ging mit dem Neustart verloren. |
| C. Abhaken und Rückgängig | Abhaken belegt | Fünf Testeinträge zwischen 22:22:51 und 22:22:53 abgehakt. Ein Rückgängig ist in den Daten nicht zu sehen. |
| D. Größte Schrift | bestanden laut Nutzer | Keine Auffälligkeit gemeldet. Sonst ist auf dem Handy 130 % eingestellt. |
| E. Neustart | **Fehler gefunden** | Alle Einträge noch da. Drei Aufnahmen über die Kachel (22:25:12, 22:25:29, 22:25:46) blieben leer: Die App gab nach 5 s ohne bereites Mikrofon auf. Die Verbindung zum Erkenner endete jeweils erst 13,1 bis 13,2 s nach dem Öffnen des Mikrofons, vermutlich lädt er so lange das Sprachmodell. Jeder Abbruch ließ ihn von vorn beginnen. Nach dem Tippen eines Eintrags ging es wieder, "Test 9. Neustart?" um 22:26:31. |

**Behoben nach Runde 2:** Die App wartet jetzt bis zu 40 s auf den Erkenner und sagt nach 2 s, dass er noch lädt. Fehler 11
führt wie Fehler 8 zu einem neuen Versuch, solange noch nichts erkannt ist. Das Protokoll nennt Abhaken und Rückgängig.

## Runde 3

Noch offen: A und B zusammen, C mit Rückgängig, E.
