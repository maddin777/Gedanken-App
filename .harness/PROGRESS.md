# PROGRESS

> Gedaechtnis ausserhalb des Kontextfensters. Was hier nicht steht, ist nicht passiert.
> Nach jeder fertigen Einheit aktualisieren. Eine frische Sitzung muss allein hieraus weitermachen koennen.

## Aktuell
Kein aktiver Vertrag, v0.2 ist abgeschlossen. Auf dem Pixel ist Version 0.2.0 (40aa1f4) installiert. GitHub ist auf Wunsch des Nutzers
seit 30.12.2026 öffentlich, gepusht bis 3d50742. Push nur auf Anweisung. Offene Kleinigkeiten stehen unter Entscheidungen.
Auf dem Handy liegt `files/sicherung-v0.1/` (Datenbank vor der Umstellung, 30 Einträge). Version 0.1 öffnet die neue Datenbank nicht.
Nach gewollten Änderungen am Aussehen Soll-Bilder neu aufnehmen (`gradlew testDebugUnitTest -PneueBilder`) und ansehen.
In der Datenbank auf dem Handy stehen echte Einträge des Nutzers: nur mit `adb install -r` aktualisieren, nie
deinstallieren oder App-Daten löschen.
Fehlersuche am Gerät: `adb logcat -s Gedanken` mitlaufen lassen (Abläufe ohne Text), der Speicher reicht nur 1,5 Minuten.

## Plan
<!-- Einheiten in Reihenfolge, jede klein und pruefbar: "- [ ] 1. Was | Beleg: welcher Test/Check".
     Wird mit dem Vertrag entworfen und vom Nutzer freigegeben. Abhaken mit [x] (+ Commit).
     Schritte aendern/ergaenzen/streichen: unter "Entscheidungen" begruenden und dem Nutzer berichten. -->
- [x] 1. App-Symbol öffnet die Liste statt der Aufnahme, Kachel unverändert. Dazu die offene Lücke: startet das Mikrofon gar nicht und geht der Bildschirm aus, bleibt ein Eintrag stehen | Beleg: CaptureLaunchTest, CaptureFlowTest
- [x] 2. "In Arbeit": neue Spalte mit Umstellung der Datenbank auf Version 2, ein Eintrag markierbar, steht oben | Beleg: MigrationTest (alle Einträge der Version 1 bleiben), ThoughtDaoTest, ListModelTest, ListScreenTest, ScreenshotTest
- [x] 3. ⏸ Rückblick "Geschafft" (Heute, Diese Woche), wieder öffnen möglich; danach Datenbank auf dem Handy sichern und App aktualisieren | Beleg: ReviewTest (Wochenanfang, Mitternacht, Zeitumstellung), ScreenshotTest, Einträge vor und nach dem Update gezählt
- [x] 4. ⏸ Drive-Probe mit Testdaten am Pixel: Datei anlegen, nach App-Neustart überschreiben, kürzerer Inhalt, offline schreiben, in Google Tabellen öffnen | Beleg: docs/driveprobe.md vollständig mit Urteil; wird bei beiden Urteilen abgehakt
- [x] 5. Abgleich nach Drive: Excel-Datei erzeugen, nach Änderungen schreiben, Fehler zeigen und nachholen, Einrichten und Abschalten | Beleg: XlsxTest, DriveSyncTest, ListScreenTest, ManifestPermissionTest (weiter kein INTERNET)
- [x] 6. Durchlauf am Gerät mit dem Nutzer, README und Projektkarte, Gesamt-Check, `/harness-abschluss` | Beleg: docs/geraetetest.md, check.ps1 Exit 0, Prüfer-Urteil BESTANDEN

## Erledigt
- 29.12.2026, Einheit 1: Projektgerüst und `check.ps1` (testDebugUnitTest, lintDebug, assembleDebug). Belege:
  check.ps1 Exit 0, auch mit falsch vorbelegtem JAVA_HOME und ANDROID_HOME. ManifestPermissionTest prüft Debug- und
  Release-Manifest. Gegenproben: kaputter Test macht check.ps1 rot (Exit 1), INTERNET im Manifest ebenso (beide
  Manifest-Tests rot). Beides zurückgenommen. Kalt dauert der Lauf knapp 3 Minuten, danach etwa 10 Sekunden.
- 29.12.2026, Einheit 2: Sprachprobe am Pixel 7 Pro im Flugmodus, Urteil bestanden: 10 von 10 Sätzen sinngemäß richtig,
  kein Pausen-Satz verliert Text, Mikrofon nach 189 bis 241 ms bereit. Belege: `docs/sprachprobe.md`,
  `docs/sprachprobe-rohdaten.tsv`, check.ps1 Exit 0 (9 Tests), Gegenprobe ohne `<queries>` rot.
- 29.12.2026, Einheit 3: Tabelle `thought` mit Room, `ThoughtDao`, `groupByDay`. Belege: ThoughtDaoTest (6, gegen eine echte
  Datenbankdatei), DateGroupingTest (6, mit Mitternacht, Jahreswechsel, beiden Zeitumstellungen, leerer Liste), check.ps1
  Exit 0 mit 21 Tests. Gegenproben: falsche Sortierung, 24-Stunden-Rechnung, fehlender Erledigt-Filter und Ändern
  aller Zeilen machen je genau den passenden Test rot.
- 29.12.2026, Einheit 4: Aufnahme-Ablauf (`speech`, `capture`), Probe entfernt. Belege: CaptureFlowTest (18), check.ps1
  Exit 0 mit 34 Tests, Gegenprobe mit vier eingebauten Fehlern, jeder macht seinen Test rot. Am Pixel, laut Protokoll:
  "Fertig" speichert (20:36), Stille beendet und speichert (21:17:32), Verlassen mitten im Satz speichert (21:17:50).
- 29.12.2026, Einheit 5: Liste (`list`, `ui`) als Ruhezustand der App. Belege: ListModelTest (8), ListScreenTest (9, ganze App
  mit gespieltem Erkenner), ScreenshotTest (8 Soll-Bilder in docs/screenshots, angesehen), check.ps1 Exit 0 mit 61 Tests.
  Gegenprobe: acht eingebaute Fehler, jeder fällt auf. Am Pixel aktualisiert, startet ohne Absturz, alle Einträge noch da.
  Die Liste selbst ist am Gerät noch nicht angesehen (Einheit 7).
- 29.12.2026, Einheit 6: Kachel `CaptureTile` öffnet `CaptureActivity`, die sofort zuhört. Belege: CaptureLaunchTest (12, echte
  Activities und Kachel), ManifestPermissionTest (nur dieser Bildschirm darf über die Sperre), check.ps1 Exit 0 mit 75
  Tests. Gegenprobe: acht eingebaute Fehler, jeder fällt auf. Am Pixel aktualisiert, Android kennt die Kachel.
  Am Gerät noch nicht geprüft: Kachel antippen, gesperrtes Handy, zweite Aufnahme während einer laufenden (Einheit 7).
- 29.12.2026, Einheit 7: Gerätetest in vier Runden mit dem Nutzer, am Ende alles bestanden: Kachel entsperrt und gesperrt,
  Flugmodus, Abhaken mit Rückgängig, größte Schrift, Neustart. Dabei gefunden und behoben: belegter Erkenner beim Ablösen
  (Fehler 8 und 11), verlorene Aufnahme nach einem Neustart, verlorener Satz beim schnellen Verlassen der App. Belege:
  docs/geraetetest.md, check.ps1 Exit 0 (99 Tests), 12 eingebaute Fehler alle erkannt, `SpeechOnDeviceProbe` am Pixel grün.
- 30.12.2026, Einheit 8 (Commits 1d1ab5c bis zum Abschluss): README, vier notierte Schwächen behoben, `/harness-abschluss`.
  Prüfer: zweimal DURCHGEFALLEN, dann BESTANDEN (4c4e795), stille Fehler zuletzt ohne schweren Befund. Belege: check.ps1 Exit 0
  mit 132 Tests, Gegenproben unter Entscheidungen, Geräteprobe mit echtem Mikrofon bestanden (docs/geraetetest.md, Runde 5).
- 30.12.2026, v0.2 Einheit 1: Das App-Symbol zeigt die Liste, nur die Kachel nimmt sofort auf. Öffnet das Mikrofon gar nicht und
  sieht niemand die Meldung, bleibt "Aufnahme nicht erkannt" stehen (Punkt a aus der dritten Prüfung). Belege: check.ps1 Exit 0
  mit 136 Tests, vier eingebaute Fehler alle erkannt. Am Gerät noch nicht geprüft, das kommt nach Einheit 3.
- 30.12.2026, v0.2 Einheit 2: "In Arbeit" mit Datenbank-Version 2 (Spalte `startedAt`). Belege: check.ps1 Exit 0 mit 148 Tests,
  MigrationTest legt eine Datei nach dem eingecheckten Schema 1 an und vergleicht danach jedes Feld aller Zeilen, `1.json`
  unverändert, acht eingebaute Fehler alle erkannt, vier Bilder angesehen.
- 30.12.2026, v0.2 Einheit 3 (2344fef): Rückblick "Geschafft", wieder öffnen mit "Rückgängig". Belege: check.ps1 Exit 0 mit
  161 Tests, ReviewTest (Montag 0 Uhr, Jahreswechsel, beide Zeitumstellungen), sechs eingebaute Fehler alle erkannt, Bilder
  angesehen, Einträge vor und nach dem Update gleich (docs/geraetetest.md).
- 30.12.2026, v0.2 Einheit 4: Drive-Probe am Pixel mit getrennter Probe-App und erfundenen Einträgen. Urteil: bestanden für den
  normalen Gebrauch, mit Einschränkung bei endgültig gelöschter Datei. Belege: docs/driveprobe.md, Rohdaten daneben, Download vom
  Server Byte für Byte gleich.
- 30.12.2026, v0.2 Einheit 5: Abgleich nach Drive (Paket `drive/`): `xlsx()` baut die Datei, `DriveSync` schreibt zwei Sekunden nach
  jeder Änderung und beim Öffnen, prüft die Ankunft, warnt und holt nach. Bildschirm "Drive" zum Einrichten und Abschalten. Belege:
  check.ps1 Exit 0 mit 199 Tests, zwölf Gegenproben alle rot, Datei mit LibreOffice gelesen, Soll-Bilder angesehen. Am Gerät noch
  nicht probiert, das gehört zu Einheit 6.
- 30.12.2026, v0.2 Einheit 6 (c80ef63 bis zum Abschluss): Zwei Durchläufe am Gerät mit dem Nutzer, auch nach Neustart. Dabei die
  vorgehende Handy-Uhr gefunden und behoben. README und Projektkarte. Prüfer zweimal BESTANDEN, stille Fehler 0 hoch, vier Befunde
  behoben. Belege: docs/geraetetest.md, check.ps1 Exit 0 mit 209 Tests, 28 Gegenproben für den Abgleich alle rot.

## Entscheidungen
- 30.12.2026, v0.2, Prüfung von 4879782: BESTANDEN (frischer Klon, 201 Tests, zehn Gegenproben rot), stille Fehler 0 hoch, 3 mittel,
  1 niedrig. Vier
  Befunde auf Wunsch des Nutzers behoben: Die Zeit mit WLAN zählt über Neustarts der App (`onlineMillis`). Nach beschädigter Liste
  wird keine gefüllte Datei mehr angenommen (`hasContent`). Scheitert das Speichern des Merkzettels, gilt der alte Stand weiter,
  und es steht da. Wer weggeht, während das Mikrofon noch hängt (ab 1 s), findet einen Eintrag.
  Bewusst offen: (1) Nach Rückkehr ins WLAN kann kurz eine falsche Warnung stehen. (2) Kommt Fassung A erst nach dem Schreiben von
  B an, gilt B als gespeichert, auch bei richtiger Uhr. (3) Uhr geht vor und nur mobile Daten: bleibt auf "Unterwegs".
  (4) Drive-Aufrufe ohne Zeitgrenze. (5) Nach einer Neuinstallation überschreibt die leere Liste eine alte Tabelle, wenn man sie
  wählt, das steht in der README.
  Nachprüfung von 40aa1f4: BESTANDEN. Ebenfalls offen: (6) Nennt Drive nach beschädigter Liste und Abschalten keine Größe, gilt die
  alte Tabelle als leer und ließe sich überschreiben. Beobachtet wurde bei beschriebenen Dateien immer eine Größe. (7) Nach vollem
  Speicher verschwindet der rote Text bei "Nochmal versuchen" erst nach dem Schreiben, und ein alter Hinweis bleibt daneben stehen.
  (8) Kein eigener Test dafür, dass eine neue Fassung `onlineMillis` zurücksetzt.
- 30.12.2026, v0.2 Einheit 5, Umsetzung: Neue Berechtigung `ACCESS_NETWORK_STATE` (nur nachsehen, ob es WLAN gibt), weiter kein
  INTERNET. Gewarnt wird erst, wenn eine Fassung zehn Minuten unterwegs ist und es in der Zeit insgesamt 30 Sekunden WLAN gab. Wer nur
  mobile Daten nutzt, bekommt deshalb nie die Warnung "kommt nicht an", nur "Unterwegs zu Drive".
- 30.12.2026, v0.2 Einheit 5, bekannte Grenzen: (1) Speichert Google Tabellen oder jemand anders die Datei, während eine Fassung
  unterwegs ist, kann "gespeichert" zu früh dastehen. (2) Geht die Uhr des Handys nach, kann
  bei schnellen Änderungen die Ankunft der vorigen Fassung als die der letzten gelten, die nächste Änderung prüft wieder. (3) Im Papierkorb wird die Datei weiter
  beschrieben, das ist nicht erkennbar. (4) War die Datenbank beschädigt, bleibt die Tabelle unberührt, bis ein neuer Ort gewählt ist.
- 30.12.2026, v0.2 Einheit 6, Fund am Gerät: Drive nennt als Änderungszeit die Zeit des Servers, die Uhr des Pixels ging 1,6 s vor.
  Android gleicht erst ab 2 s ab, das ist also normal. Der Vergleich "nach dem Schreiben" hätte dadurch nach dem Einrichten oder nach
  schnellen Änderungen eine dauerhafte falsche Warnung auslösen können. Jetzt: Ist nach einem Sprung unklar, für welche Fassung er
  gilt, schreibt die App nach 30 Sekunden einmal neu. Diese Fassung hat keinen Vorgänger, dann zählt jeder Sprung ohne Uhrvergleich.
- 30.12.2026, v0.2 Einheit 5, Tests: Wartet ein Robolectric-Test länger als etwa fünf Sekunden auf der gemeinsamen Uhr, brechen in
  den folgenden Kachel-Tests die Aufnahmen ab. Das Zeichnen wartet dort, bis die neue Uhr die alte eingeholt hat. Kürzer warten oder
  eine eigene Testuhr nehmen (ListScreenTest).
- 30.12.2026, v0.2, aus der Drive-Probe für Einheit 5: "OK" beim Schreiben heißt nur "an Drive übergeben". Angekommen ist es, wenn die
  Änderungszeit der Datei danach über den Schreibzeitpunkt springt. Bleibt das mit Netz aus, muss die App es sagen und anbieten,
  den Ort neu zu wählen. Im Papierkorb kommt alles an, die App kann ihn nicht erkennen, das gehört in die README. Der Nutzer
  hat den Weg am Haltepunkt bestätigt ("Weiter, einbauen").
- 30.12.2026, v0.2: "In Arbeit" gilt für die ganze Tabelle, auch für abgehakte Einträge. So bringt "Rückgängig" den Zustand
  zurück, außer es wurde inzwischen etwas anderes begonnen.
- 30.12.2026, v0.2: Der Nutzer will beim App-Symbol keine sofortige Aufnahme, nur bei der Kachel. Antippen des Symbols während
  einer Aufnahme in der App beendet sie, das Gesprochene wird wie beim Verlassen gesichert.
- 29.12.2026: Jede Aufnahme hat eigenen Text und eigene Uhren (`CaptureFlow.Take`). Wer sie verlässt (Zurück, Tippen, App
  weg), bekommt den Bildschirm sofort frei. Sie steht sofort als vorläufiger Eintrag in der Liste und wird im Hintergrund
  fertig erkannt.
- 29.12.2026: Erste unabhängige Prüfung: DURCHGEFALLEN, zu Recht. Beide Prüfer fanden Wege, auf denen Gesprochenes ohne
  Meldung fehlte. Behoben (6ee613e): vorläufiger Eintrag "Aufnahme noch ohne Text"; "Tippen" wartet auf das letzte Wort;
  steigt Erkenner oder Mikrofon aus, gibt es einen zweiten Versuch oder eine Meldung; eine beschädigte Datenbankdatei wird
  beiseitegelegt statt gelöscht; Text, der sich nicht speichern lässt, zeigt oder speichert die App beim nächsten Öffnen;
  check.ps1 ohne Gradle ist rot. Gegenproben, jeder eingebaute Fehler machte Tests rot: kein vorläufiger Eintrag (6),
  Tippen wartet nicht (2), Schweigen gilt als nichts gehört (2), Entwurf im geschlossenen Bildschirm (1), Neuanfang des
  Erkenners nicht gemeldet (1), vorzeitiges Ende gilt als fertig (2), Mikrofonausfall still (1), Erkenner bleibt offen (1),
  leeres Ergebnis löscht (1), beschädigte Datei gelöscht (1).
- 30.12.2026: Zweite Prüfung: DURCHGEFALLEN. Der vorläufige Eintrag vertrug sich nicht mit offenem "Text ändern". Behoben:
  Bearbeiten schreibt nur echte Änderungen und nur auf den Stand vom Öffnen (`replaceText`), sonst entsteht ein eigener
  Eintrag; ein Lesefehler beim Öffnen löscht die Datenbank nicht mehr; eine gescheiterte Aufnahme, deren Meldung niemand
  sah, bleibt als "Aufnahme nicht erkannt" stehen. Gegenproben, alle rot: unverändert trotzdem geschrieben, kein eigener
  Eintrag, doppeltes Speichern, Lesefehler löscht, Meldung ungesehen, Eintrag trotz getipptem Text, Mikrofonausfall als
  "nichts gehört", Tippfeld bleibt leer, Text nur im unsichtbaren Bildschirm.
- 30.12.2026: Dritte Prüfung (4c4e795): BESTANDEN, stille Fehler 0 hoch, 1 mittel, 1 niedrig. Nicht mehr nebenbei behoben,
  der Nutzer entscheidet: (a, mittel) Scheitert die Aufnahme, bevor das Mikrofon Ton liefert, und geht der Bildschirm aus,
  bleibt kein Eintrag. (b) Scheitert die Erkennung, nachdem der vorläufige Eintrag abgehakt oder geändert wurde, entsteht
  ein überflüssiger Eintrag "Aufnahme nicht erkannt", ebenso nach einem kurzen App-Wechsel bei stehender Meldung und beim
  "Zurück" von der Meldung. (c) Was in den Millisekunden während "Speichern" noch getippt wird, kann fehlen.
- 30.12.2026: Bekannt und offen gelassen, der Nutzer entscheidet: (1) Meldet der Erkenner "nichts gehört", verschwindet der
  vorläufige Eintrag, auch bei undeutlicher Sprache. Sonst bliebe bei jedem Öffnen ohne Sprechen ein leerer Eintrag. (2) Bricht
  der Erkenner nach Teiltext ab, steht ein halber Satz ohne Hinweis da. (3) Der Hinweis bei gescheiterter Textänderung
  läuft nach 5 s ab. (4) Text, der sich nicht speichern lässt, liegt nur im Arbeitsspeicher. (5) Wird die Datenbank im
  laufenden Betrieb beschädigt, scheitert Speichern sichtbar bis zum Neustart der App. (6) Dreht man das Handy während der
  Mikrofon-Frage, schließt sich der Aufnahme-Bildschirm.
- 29.12.2026: Einheit 7 ohne Bildschirmfotos vom Handy: In der Liste stehen echte Einträge des Nutzers. Belegt wird mit
  Protokoll und Datenbankzeiten, das Aussehen mit den Bildern in docs/screenshots.
- 29.12.2026: Beobachten: Einmal fehlte im Flugmodus das erste Wort ("12. Flugmodus!" statt "Test zwölf Flugmodus"). Ob es
  gesprochen wurde, ist offen. Mit der Computerstimme 6 von 6 richtig.
- 29.12.2026: Die App nimmt selbst auf und puffert den Ton im Arbeitsspeicher (Entscheidung des Nutzers), weil der Erkenner
  nach einem Neustart lange lädt. Nachgeliefert wird höchstens mit 3-fachem Tempo, ab 8-fach fehlen Sätze (gemessen).
  Stille zählt erst, wenn der Erkenner auf dem Stand ist. Belege in docs/geraetetest.md.
- 29.12.2026: Beim Verlassen der App geht das Mikrofon sofort zu, das schon Gesprochene wird aber noch erkannt. Vorher ging
  verloren, was in den ersten Sekunden gesagt war. Restrisiko: Beendet Android die App, während der Erkenner noch lädt, ist
  der Ton weg, denn er wird nie als Datei gespeichert.
- 29.12.2026: Der 60-s-Hänger in ListScreenTest kam wieder. Eigentliche Ursache: Beim Schließen liegen gebliebene Nachrichten
  der Oberfläche. `closeAll` arbeitet sie jetzt ab (0 von 4 Läufen hängen, ohne das wieder reproduzierbar).
- 29.12.2026: Die Kachel hat einen eigenen Bildschirm in eigener Aufgabe. Er kennt die Liste nicht, sie kann also über der
  Sperre nicht erscheinen. Entsperrt öffnet sich nach dem Speichern die Liste, gesperrt steht 2 s "Gespeichert" da.
- 29.12.2026: Mikrofon nur über `GedankenApp.record`. Startet ein zweiter Bildschirm eine Aufnahme, wird die laufende vorher
  beendet und gespeichert. Tests, die Activities öffnen, müssen sie wieder schließen, sonst hängen spätere Compose-Tests
  im selben Prozess 60 s (42 von 42 Läufen, nach dem Aufräumen 0 von 42).
- 29.12.2026: Für Einheit 7: Zuerst die Kachel bei gesperrtem Handy prüfen. Folgt im Protokoll auf "Aufnahme beginnt" sofort
  "App verlassen während der Aufnahme", schließt Android den Bildschirm kurz beim Einblenden. Dann beide Überschneidungen
  mit dem echten Erkenner: Kachel während App-Aufnahme und umgekehrt (die Attrappe kennt kein "Erkenner belegt").
  Nach einem Neustart geht die Kachel vor dem ersten Entsperren nicht, weil die Datenbank dann noch verschlüsselt ist.
  Die Kachel nicht ohne Zustimmung des Nutzers per adb hinzufügen oder antippen, das schaltet sein Mikrofon ein.
- 29.12.2026: Der Bildvergleich lässt keine abweichenden Bildpunkte zu. Mit 0,05 % Spielraum fielen einzelne falsche Zeichen
  nicht auf. Testklassen laufen in bis zu drei Prozessen, check.ps1 braucht so 40 bis 50 statt 110 Sekunden.
- 29.12.2026: Verlässt man die App beim Ändern eines Eintrags, wird die Änderung gespeichert. Die Zurück-Taste und
  "Abbrechen" verwerfen sie. Beim Aufnehmen und Tippen speichert auch die Zurück-Taste.
- 29.12.2026: Für Einheit 6 beachten: Android startete die App zweimal über die Systemoberfläche (Absender
  com.android.systemui, 20:38:10 und 21:30:13), nicht über den Launcher. Auslöser ungeklärt, die Aufnahme lief dabei an.
  Dieser Start (CLEAR_TASK) legt eine zweite Activity mit eigenem CaptureFlow an, und die neue startet, bevor die alte
  stoppt. Test für Einheit 6: erneut starten, während aufgenommen wird. Der alte Text muss gespeichert sein, die neue
  Aufnahme darf weder als belegt scheitern noch von der alten abgebrochen werden.
- 29.12.2026: Offen für den Nutzer: "Rückgängig" gilt nur für den zuletzt abgehakten Eintrag. Wer zwei innerhalb von
  5 Sekunden abhakt, kann den ersten in der App nicht zurückholen (in der Datenbank bleibt er).
- 29.12.2026: Der Erkenner auf dem Pixel hört trotz eingestellter 5 s Stille nicht von selbst auf. Die Stille-Uhr der App
  beendet die Aufnahme, sie ist also nötig und keine reine Absicherung.
- 29.12.2026: Offen für den Nutzer: Die Vibration beim Speichern bleibt auf seinem Handy aus, weil dort das haptische
  Feedback bei Berührung abgeschaltet ist. Die App hält sich an die Einstellung.
- 29.12.2026: Offen: Um 20:35:42 meldete der Erkenner nach 3 s Aufnahme "nichts verstanden". Unklar, ob gesprochen wurde.
  In Einheit 7 darauf achten, ob kurze Sätze verloren gehen.
- 29.12.2026: Die App überwacht die Stille zusätzlich selbst (6 s ohne neuen Text, 10 s ohne erstes Wort), weil Erkenner
  die eingestellte Pausenlänge ignorieren dürfen.
- 29.12.2026: Die Aufnahme startet beim Öffnen über das App-Symbol, nicht beim Entsperren oder Zurückwechseln. Sonst
  ginge das Mikrofon an, ohne dass der Nutzer es will.
- 29.12.2026: Beim Verlassen der App wird auch ein halb getippter Text gespeichert. Es zählt der Beginn der Aufnahme als
  Datum, bei Getipptem der Moment des Speicherns.
- 29.12.2026: Kein `fallbackToDestructiveMigration`. Fehlt später eine Migration, scheitert die App laut, statt alle
  Gedanken still zu löschen. Das Datenbankschema liegt dafür in `app/schemas`.
- 29.12.2026: Gruppiert wird nach dem Kalendertag in der aktuellen Zeitzone des Handys. Auf Reisen kann ein Eintrag
  dadurch auf den Nachbartag rutschen.
- 29.12.2026: Das Manifest braucht `<queries>` für `android.speech.RecognitionService`. Ohne ihn findet Android 17 den
  Erkenner nicht, die Probe-App stürzte deshalb ab. Der Eintrag bleibt, ein Test sichert ihn ab.
- 29.12.2026: Für Einheit 4 am Gerät prüfen: Beendet der Erkenner nach 5 s Stille von selbst? In der Probe endete jede
  Aufnahme mit "Fertig". Außerdem die Teile nach langen Pausen sauber zusammensetzen (Leerzeichen, Großschreibung).
- 29.12.2026: Room, KSP und Robolectric kommen erst mit der Einheit dazu, die sie braucht, nicht schon ins Gerüst.
- 29.12.2026: Lint-Warnungen zu neueren Versionen (AGP, Compose BOM) bleiben stehen. Die Versionen sind laut Vertrag
  gewählt. Nur Lint-Fehler machen den Check rot, fest eingetippte Texte zählen als Fehler.
- 29.12.2026: `allowBackup=false`, also kein Google-Backup. Offen für den Nutzer: Bei einem Handywechsel kämen die
  Gedanken damit voraussichtlich nicht mit. Lint empfiehlt dafür `dataExtractionRules`, das ist noch nicht angelegt.
- 29.12.2026: Fragen 1 und 3 nach Vorschlag: sortiert wird nach Aufnahmedatum, die Aufnahme startet auch bei gesperrtem
  Handy, ohne die Liste zu zeigen. Der Nutzer hat nichts anderes gewünscht.
- 29.12.2026: Zielgerät ist das Pixel 7 Pro des Nutzers, daher minSdk 33 und Spracherkennung auf dem Gerät.
- 29.12.2026: Sprachprobe steht vor Datenbank und Oberfläche. Fällt sie durch, ändert sich die Technik, und alles davor
  Gebaute wäre auf Verdacht entstanden.
- 29.12.2026: Kachel statt Startbildschirm-Widget. Sie ist aus jeder App mit einem Wisch erreichbar.

## Sackgassen
- 29.12.2026: Länger auf "Mikrofon bereit" warten hilft nach einem Neustart nicht. Die Meldung kommt nach 0,6 s, obwohl das
  Modell noch nicht geladen ist. Die gemessenen 13 s waren die Wartezeiten der App selbst.

## Blockiert
Nichts. (Neustart-Problem aus Einheit 7 behoben, siehe docs/geraetetest.md, Runde 3 und 4.)

## Archiv (Plaene abgeschlossener Vertraege)
<!-- Ausserhalb von "## Plan", damit die Harness alte abgehakte Einheiten nicht als Haltepunkt des
     laufenden Vertrags liest. Beim Abschluss eines Vertrags seinen Plan hierher verschieben. -->
- 30.12.2026, Vertrag "Gedanken v0.1", 8 Einheiten: Projektgerüst, Sprachprobe, Datenhaltung, Aufnahme-Ablauf, Liste, Kachel,
  Gerätetest, README und Abschluss. Belege unter Erledigt.
