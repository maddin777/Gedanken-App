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
| E. Neustart | **Fehler gefunden** | Alle Einträge noch da. Drei Aufnahmen über die Kachel (22:25:12, 22:25:29, 22:25:46) blieben leer: Zuerst vermutet: Die App gibt nach 5 s ohne bereites Mikrofon auf. (Diese Erklärung war falsch, siehe Runde 3.) Nach dem Tippen eines Eintrags ging es wieder, "Test 9. Neustart?" um 22:26:31. |

**Geändert nach Runde 2:** Die App wartet jetzt bis zu 40 s auf den Erkenner und sagt nach 2 s, dass er noch lädt. Fehler 11
führt wie Fehler 8 zu einem neuen Versuch, solange noch nichts erkannt ist. Das Protokoll nennt Abhaken und Rückgängig.

## Runde 3 (mit den Änderungen aus Runde 2)

| Probe | Ergebnis | Beleg |
|---|---|---|
| A und B. App-Aufnahme, dann Kachel, beides im Flugmodus | bestanden | Flugmodus alle 2 s abgefragt: an von 22:32:13 bis 22:32:48. "Test 10, App" um 22:32:33 gespeichert. Kachel: Fehler 11, neuer Versuch, Mikrofon nach 550 ms bereit, ohne weiteren Tipp "Test 11, Kachel" um 22:32:42 gespeichert, Liste öffnet sich. |
| C. Abhaken und Rückgängig | bestanden | Eintrag 14 um 22:33:03 abgehakt, 0,7 s später zurückgeholt, in der Datenbank wieder offen. |
| E. Neustart | **Fehler besteht weiter** | Alle 20 Einträge noch da. Kachel um 22:35:51, kein Wort erkannt, siehe unten. |

**Was nach dem Neustart passiert** (Protokoll des Erkenners von Google):

| Zeit | Ereignis |
|---|---|
| 22:35:51,4 | Erkenner beginnt, das Sprachmodell zu laden |
| 22:35:51,7 | Er meldet der App trotzdem "bereit", die App zeigt "Ich höre zu ..." |
| 22:35:56,7 | Er schließt nach 5,0 s das Mikrofon, kurz darauf meldet er einen Schreibfehler am vollen Tonpuffer. Die App erfährt davon nichts. |
| 22:36:01,7 | Die App hört nach 10 s ohne Wort auf |
| 22:36:11,5 | Das Sprachmodell ist geladen, 20 s nach dem Start. Die Aufnahme endet ohne Ergebnis. |

Die 13 s aus Runde 2 waren keine Ladezeit, sondern die Wartezeiten der App (10 s ohne Wort und 3 s Nachfrist). Die längere
Wartezeit aus Runde 2 hilft deshalb nicht. Ist das Modell einmal geladen, sollte die nächste Aufnahme klappen.

Noch offen: Warum das Mikrofon genau nach 5 s schließt. Möglich ist die von der App eingestellte Stille-Länge von 5 s. Die
20 s sind nur einmal gemessen, in Runde 2 scheiterte noch eine Aufnahme 34 s nach der ersten. Das Problem kann auch ohne
Neustart auftreten, wenn Android den Erkenner beendet hat, etwa bei der leeren Aufnahme vom 29.12.2026, 20:34:48.

## Umbau nach Runde 3: Die App nimmt selbst auf

Entscheidung des Nutzers: Die App nimmt den Ton selbst auf und reicht ihn an den Erkenner weiter. Der Ton liegt nur im
Arbeitsspeicher, nie in einer Datei. Lädt der Erkenner noch, wartet der Ton und wird nachgeliefert.

**Messungen am Pixel** (30 s Ton mit sieben Sätzen einer Computerstimme, ohne Mikrofon):

| Liefertempo | Ergebnis |
|---|---|
| 2-fach, 4-fach | alle sieben Sätze vollständig |
| 8-fach, 16-fach, alles auf einmal | ganze Sätze fehlen |
| 1 s Vorlauf, tröpfeln bis zum ersten Pegel, dann 3-fach | alle sieben Sätze, dreimal, auch bei entladenem Erkenner |
| 3,5 s Stau auf einmal, dann 3-fach | alle sieben Sätze |

Auf 0,2 s Ton allein meldete sich der entladene Erkenner 60 s lang nicht. Der Strom darf beim Laden also nie ganz stehen.

**Ganzer Ablauf mit echtem Erkenner** (`SpeechOnDeviceProbe`, das Mikrofon spielt die Sätze ab, 29.12.2026, 23:14 bis 23:17):

| Probe | Ergebnis |
|---|---|
| Zwei Sätze mit 4 s Pause | bestanden, wortgleich als ein Eintrag |
| App verlassen, bevor ein Wort erkannt ist | bestanden, bei 0 Zeichen verlassen, "Milch kaufen?" gespeichert |
| Zweite Aufnahme beginnt, während die erste noch nicht erkannt ist | bestanden, die zweite hört sofort zu, beide Texte vollständig |
| Zweite Aufnahme gleich nach Abbruch der ersten (23:06, Stand davor) | bestanden, Fehler 11 abgefangen |

Gibt der Erkenner auf, bevor Text da ist, bekommt er den ganzen Ton ein zweites Mal. Das ist nur mit der Attrappe
geprüft, am Pixel trat es mit dem neuen Weg bisher nicht auf.

In Einheit 8 kam dazu, dass eine verlassene Aufnahme sofort als vorläufiger Eintrag in der Liste steht und im Hintergrund
fertig erkannt wird. Auch die Spracheingabe wurde dabei geändert (zweiter Versuch bis zum ersten Text, sofortige Meldung,
wenn Erkenner oder Mikrofon ausfallen). Proben mit diesem Stand (30.12.2026, 00:12 bis 00:14), alle vier bestanden: Pause im
Satz, zwei Aufnahmen überschneiden sich, verlassen bevor Text da ist, dazu neu `stilleVerlassen` (nichts gesagt und nach 0,5
oder 3 s verlassen, der vorläufige Eintrag verschwindet wieder). Mit echtem Mikrofon: Runde 5.

So läuft die Probe erneut (nie `connectedAndroidTest`, das löscht die App samt Einträgen):
`gradlew assembleDebugAndroidTest`, dann `adb install -r -t` mit der APK aus `app/build/outputs/apk/androidTest/debug`, dann
`adb shell am instrument -w de.martin.gedanken.test/androidx.test.runner.AndroidJUnitRunner`.

## Runde 4

Der Umbau ersetzt den Aufnahmeweg. Kachel, Sperrbildschirm und Flugmodus sind deshalb noch einmal zu prüfen, jetzt mit
echtem Mikrofon, danach der Neustart.

| Probe | Ergebnis | Beleg |
|---|---|---|
| Kachel im Flugmodus, entsperrt | bestanden, ein Wort fehlt | Flugmodus alle 2 s abgefragt: an von 23:17:56 bis 23:18:15. Kachel 23:17:57, Mikrofon nach 266 ms bereit, ohne weiteren Tipp um 23:18:11 gespeichert, Liste öffnet sich. Vorgegeben war "Test zwölf Flugmodus", gespeichert ist "12. Flugmodus!". |
| Kachel bei gesperrtem Handy | bestanden | 23:18:30 über der Sperre, "Test 13 gesperrt" um 23:18:40 gespeichert, Liste nicht geöffnet. |
| Neustart | **bestanden** | Alle 22 Einträge noch da. Kachel um 23:22:20, "Test 14, Neustart" vollständig um 23:23:05 gespeichert, siehe unten. |

**Neustart im Einzelnen:** Mikrofon nach 0,3 s bereit, der Erkenner arbeitete erst nach 20,7 s und war nach 29,4 s auf dem Stand.
Gespeichert wurde nach 44,4 s, darin 6 s Stille-Uhr. Der zweite Versuch mit dem ganzen Ton war nicht nötig. Nur die erste
Aufnahme nach einem Neustart dauert so lange, sonst arbeitet der Erkenner nach höchstens 1,3 s.

Zum fehlenden "Test": Ob es gesprochen wurde, ist nicht belegt. Mit der Computerstimme kam derselbe Satz sechsmal von sechs
vollständig an (0,2 s und 3 s Stille davor, `SpeechOnDeviceProbe.erstesWort`, 23:19 bis 23:20).

## Runde 5 (endgültiger Stand, 4c4e795)

30.12.2026, der Nutzer hat gesprochen, die Prüfsumme der App auf dem Handy war gleich der des geprüften Builds. Alle 23 Einträge
von vorher sind noch da, dazu genau die drei neuen.

| Probe | Ergebnis | Beleg |
|---|---|---|
| Kachel im Flugmodus, ohne weiteren Tipp | bestanden | "Test 15, Flugmodus", Aufnahme ab 00:26:31, vollständig. Dass Flugmodus und Kachel benutzt wurden, sagt der Nutzer. |
| Sprechen, sofort "Tippen", speichern | bestanden | "Test 16, tippen" um 00:27:05, auch das letzte Wort ist da, kein doppelter Eintrag. |
| Neustart, sprechen, Bildschirm sofort aus | bestanden | Neustart 00:27:26, Aufnahme ab 00:28:06. Der Erkenner war nach 46 s auf dem Stand, um 00:28:53 meldet das Protokoll "Text ergänzt": Aus dem vorläufigen Eintrag wurde "Test 17, Neustart". |

Für Test 15 und 16 fehlt das Ablaufprotokoll (Datei leer, danach Neustart). Belegt sind Text und Zeit durch die Datenbank,
die Bedienung (Flugmodus, Kachel, kein weiterer Tipp, "Tippen") sagt nur der Nutzer. Mit Protokoll belegt ist derselbe Weg in
Runde 4 am Stand davor.

## Update auf 0.2.0 (30.12.2026)

Installiert mit `adb install -r` (Commit 2344fef), vorher alle drei Datenbankdateien im App-Ordner gesichert
(`files/sicherung-v0.1/`). Gezählt an einer Kopie, ohne Texte zu lesen. Die Prüfsumme umfasst Kennung, Text, Aufnahmezeit und
Erledigt-Zeit aller Einträge.

| | Datenbank | Einträge | offen | erledigt | Prüfsumme |
|---|---|---|---|---|---|
| vor dem Update | Version 1 | 30 | 4 | 26 | 52ef810a573e1c65 |
| nach dem ersten Öffnen | Version 2 | 30 | 4 | 26 | 52ef810a573e1c65 |

Die neue Oberfläche hat der Nutzer beim Durchlauf unten beurteilt.

## Abgleich mit Drive, Durchlauf 1 (30.12.2026, 6f6c59a)

Update mit `adb install -r`, davor und danach 30 Einträge, 2 offen, 28 erledigt, Prüfsumme e1725615d1e335f9.

| Probe | Ergebnis | Beleg |
|---|---|---|
| Ort in Drive wählen | bestanden | Protokoll: 30 Zeilen um 19:38:34 übergeben, 4 s später angekommen. |
| Aufnahme, danach in der Tabelle | bestanden | 19:38:51 gespeichert, 31 Zeilen übergeben, nach weiteren 4 s angekommen. |
| Zweite Aufnahme, laut Nutzer über die Kachel bei gesperrtem Handy | bestanden | 19:39:12 gespeichert, 32 Zeilen übergeben, nach 4 s angekommen. Datenbank danach: 32 Einträge. |
| Beide Texte stehen in der Tabelle | bestanden | Aussage des Nutzers, am PC in Drive angesehen. Die Tabelle selbst wurde hier nicht ausgelesen. |
| Neue Oberfläche | "Passt so" | Aussage des Nutzers. |

Dabei gefunden und behoben: Die Uhr des Handys ging 1,6 s vor, das hätte falsche Warnungen auslösen können (`.harness/PROGRESS.md`,
Entscheidungen).

## Abgleich mit Drive, Durchlauf 2 (30.12.2026, 4879782)

Update mit `adb install -r`, davor und danach 32 Einträge, 4 offen, 28 erledigt, Prüfsumme 415cba787113d122. Die Prüfsumme der App
auf dem Handy ist die des Builds.

| Probe | Ergebnis | Beleg |
|---|---|---|
| Zwei Einträge kurz nacheinander abhaken | bestanden | Protokoll: abgehakt 19:52:31 und 19:52:37, beide Fassungen nach 4 s angekommen. "In Drive gespeichert" sagt der Nutzer. |
| Neustart, dann Kachel | bestanden | Gestartet 19:53:07, Aufnahme 19:53:54, Mikrofon nach 0,2 s bereit. Der Erkenner arbeitete erst nach 36,8 s, der Text (26 Zeichen) ist um 19:54:34 gespeichert. |
| Abgleich nach dem Neustart, ohne neue Einrichtung | bestanden | 33 Zeilen um 19:54:36 übergeben, 8 s später angekommen. Datenbank: 33 Einträge, 3 offen, 30 erledigt. |
| Tabelle am PC: beide erledigt, neuer Eintrag drin | bestanden | Aussage des Nutzers. |

Am Gerät nicht erreicht: das zusätzliche Schreiben im Zweifelsfall. Die erste Fassung war schon angekommen, bevor die zweite
geschrieben wurde. Dieser Weg ist nur durch Tests belegt. Ebenfalls nicht geprüft: mehrere Tage Abstand, voller Speicher,
abgemeldetes Google-Konto.

## Letztes Update (30.12.2026, 40aa1f4)

Vier Schwächen aus der Prüfung behoben. Installiert mit `adb install -r`, davor und danach 33 Einträge, 3 offen, 30 erledigt,
Prüfsumme 7280ed5c965c4084. Die Prüfsumme der App auf dem Handy ist die des Builds. Die Behebungen selbst sind nur durch Tests
belegt: Gelöschte Datei, beschädigte Liste, voller Speicher und hängendes Mikrofon wurden am Handy nicht nachgestellt.
