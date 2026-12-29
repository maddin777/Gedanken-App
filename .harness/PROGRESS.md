# PROGRESS

> Gedaechtnis ausserhalb des Kontextfensters. Was hier nicht steht, ist nicht passiert.
> Nach jeder fertigen Einheit aktualisieren. Eine frische Sitzung muss allein hieraus weitermachen koennen.

## Aktuell
29.12.2026: Plan vom Nutzer freigegeben ("Passt, installieren"), Harness und git eingerichtet, noch kein Commit und kein App-Code.
Vertrag ist seit 29.12.2026 `aktiv`. Angehalten auf Wunsch des Nutzers, Einheit 1 ist nicht begonnen.
Nächster Schritt, sobald der Nutzer das Startzeichen gibt: den Harness-Stand committen, dann Einheit 1.
Bis `check.ps1` in Einheit 1 entsteht, meldet das Stop-Gate einen roten Check. Das ist erwartet.

## Plan
<!-- Einheiten in Reihenfolge, jede klein und pruefbar: "- [ ] 1. Was | Beleg: welcher Test/Check".
     Wird mit dem Vertrag entworfen und vom Nutzer freigegeben. Abhaken mit [x] (+ Commit).
     Schritte aendern/ergaenzen/streichen: unter "Entscheidungen" begruenden und dem Nutzer berichten. -->
- [ ] 1. Projektgerüst (Gradle-Wrapper, `:app` mit Compose, .gitignore) und check.ps1 mit Tests, Lint und Debug-Build | Beleg: check.ps1 Exit 0, ManifestPermissionTest (kein INTERNET), Gegenprobe: absichtlich kaputter Test macht check.ps1 rot
- [ ] 2. ⏸ Sprachprobe am Handy: vorläufiger Probe-Bildschirm, deutsches Sprachmodell vorher laden, dann spricht der Nutzer 10 feste Sätze im Flugmodus, 3 davon mit 3 s Pause | Beleg: docs/sprachprobe.md vollständig (Soll/Ist je Satz, Urteil bestanden oder durchgefallen); wird bei beiden Urteilen abgehakt, Maßstab siehe CONTRACT.md
- [ ] 3. Datenhaltung: Tabelle `thought`, speichern, ändern, abhaken, zurückholen, nach Datum gruppieren | Beleg: ThoughtDaoTest, DateGroupingTest (Mitternacht, Zeitumstellung, leere Liste)
- [ ] 4. Aufnahme-Ablauf mit Schnittstelle und Attrappe, Probe-Bildschirm entfernen: live mitlesen, automatisch speichern, Tippen als Ausweg | Beleg: CaptureFlowTest (Erfolg, Abbruch nach Teiltext speichert, nichts verstanden, Mikrofon verweigert, Sprachmodell fehlt, App verlassen)
- [ ] 5. Liste: Gruppen Heute/Gestern/Datum, Abhaken blendet aus, Rückgängig, Text bearbeiten, großer Aufnahmeknopf, Hell und Dunkel | Beleg: ListScreenTest, ScreenshotTest (Bilder in docs/screenshots)
- [ ] 6. Schnellstart: Kachel in den Schnelleinstellungen öffnet die Aufnahme und hört sofort zu; bei gesperrtem Handy ohne Liste | Beleg: CaptureLaunchTest (Start per Kachel-Intent beginnt Aufnahme, gesperrt zeigt keine Einträge)
- [ ] 7. ⏸ Durchlauf am Gerät mit Screenshots: Kachel, Sperrbildschirm, Flugmodus, Abhaken, Neustart des Handys, große Schrift | Beleg: docs/geraetetest.md mit Ergebnis je Punkt, danach check.ps1 Exit 0
- [ ] 8. README (Bedienung, Installation), Gesamt-Check, `/harness-abschluss` mit Prüfer und `harness-stille-fehler` für Aufnahme und Datenbank | Beleg: check.ps1 Exit 0, Prüfer-Urteil BESTANDEN

## Erledigt

## Entscheidungen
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
