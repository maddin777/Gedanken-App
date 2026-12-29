# PROGRESS

> Gedaechtnis ausserhalb des Kontextfensters. Was hier nicht steht, ist nicht passiert.
> Nach jeder fertigen Einheit aktualisieren. Eine frische Sitzung muss allein hieraus weitermachen koennen.

## Aktuell
Vertrag ist seit 29.12.2026 `aktiv`. Einheiten 1 bis 3 sind fertig. Die Datenhaltung steht im Paket `data`, die App benutzt
sie noch nicht. Als Nächstes Einheit 4 (Aufnahme-Ablauf), sobald der Nutzer das Startzeichen gibt.
Auf dem Pixel ist noch die Probe-App installiert, das Paket `probe` fliegt in Einheit 4 raus.

## Plan
<!-- Einheiten in Reihenfolge, jede klein und pruefbar: "- [ ] 1. Was | Beleg: welcher Test/Check".
     Wird mit dem Vertrag entworfen und vom Nutzer freigegeben. Abhaken mit [x] (+ Commit).
     Schritte aendern/ergaenzen/streichen: unter "Entscheidungen" begruenden und dem Nutzer berichten. -->
- [x] 1. Projektgerüst (Gradle-Wrapper, `:app` mit Compose, .gitignore) und check.ps1 mit Tests, Lint und Debug-Build | Beleg: check.ps1 Exit 0, ManifestPermissionTest (kein INTERNET), Gegenprobe: absichtlich kaputter Test macht check.ps1 rot
- [x] 2. ⏸ Sprachprobe am Handy: vorläufiger Probe-Bildschirm, deutsches Sprachmodell vorher laden, dann spricht der Nutzer 10 feste Sätze im Flugmodus, 3 davon mit 3 s Pause | Beleg: docs/sprachprobe.md vollständig (Soll/Ist je Satz, Urteil bestanden oder durchgefallen); wird bei beiden Urteilen abgehakt, Maßstab siehe CONTRACT.md
- [x] 3. Datenhaltung: Tabelle `thought`, speichern, ändern, abhaken, zurückholen, nach Datum gruppieren | Beleg: ThoughtDaoTest, DateGroupingTest (Mitternacht, Zeitumstellung, leere Liste)
- [ ] 4. Aufnahme-Ablauf mit Schnittstelle und Attrappe, Probe-Bildschirm entfernen: live mitlesen, automatisch speichern, Tippen als Ausweg | Beleg: CaptureFlowTest (Erfolg, Abbruch nach Teiltext speichert, nichts verstanden, Mikrofon verweigert, Sprachmodell fehlt, App verlassen)
- [ ] 5. Liste: Gruppen Heute/Gestern/Datum, Abhaken blendet aus, Rückgängig, Text bearbeiten, großer Aufnahmeknopf, Hell und Dunkel | Beleg: ListScreenTest, ScreenshotTest (Bilder in docs/screenshots)
- [ ] 6. Schnellstart: Kachel in den Schnelleinstellungen öffnet die Aufnahme und hört sofort zu; bei gesperrtem Handy ohne Liste | Beleg: CaptureLaunchTest (Start per Kachel-Intent beginnt Aufnahme, gesperrt zeigt keine Einträge)
- [ ] 7. ⏸ Durchlauf am Gerät mit Screenshots: Kachel, Sperrbildschirm, Flugmodus, Abhaken, Neustart des Handys, große Schrift | Beleg: docs/geraetetest.md mit Ergebnis je Punkt, danach check.ps1 Exit 0
- [ ] 8. README (Bedienung, Installation), Gesamt-Check, `/harness-abschluss` mit Prüfer und `harness-stille-fehler` für Aufnahme und Datenbank | Beleg: check.ps1 Exit 0, Prüfer-Urteil BESTANDEN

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

## Entscheidungen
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

## Blockiert

## Archiv (Plaene abgeschlossener Vertraege)
<!-- Ausserhalb von "## Plan", damit die Harness alte abgehakte Einheiten nicht als Haltepunkt des
     laufenden Vertrags liest. Beim Abschluss eines Vertrags seinen Plan hierher verschieben. -->
