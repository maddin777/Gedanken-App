# Vertrag

Wird vor der Arbeit geschrieben (Skill `/harness-vertrag`), nicht danach. Der Plan dazu
steht in `.harness/PROGRESS.md` unter "Plan".
Status: `entwurf` | `aktiv` | `erledigt` | `inaktiv`.
- `entwurf`: Planungsphase - die Harness sperrt alle Aenderungen ausser an `.harness/`.
- `aktiv`: nur nach Freigabe durch den Nutzer (die Harness fragt beim Umschalten nach);
  Scope-Wand und Check-Gate greifen.
Den Block unten liest die Harness maschinell: `schluessel: wert` oder `schluessel:` mit
`- eintrag`-Zeilen darunter.

```harness
status: erledigt
ziel: Android-App "Gedanken" v0.1 - einen Gedanken mit einem Tipp einsprechen, er steht als Text in einer nach Datum sortierten Liste und verschwindet beim Abhaken
ergebnis: installierte Debug-APK auf dem Pixel 7 Pro des Nutzers, ein Commit pro Einheit
scope:
  - app/**
  - gradle/**
  - gradlew
  - gradlew.bat
  - build.gradle.kts
  - settings.gradle.kts
  - gradle.properties
  - check.ps1
  - .gitignore
  - README.md
  - CLAUDE.md
  - docs/**
nie:
  - local.properties
  - "**/*.jks"
  - "**/*.keystore"
  - "**/build/**"
fertig_wenn:
  - check.ps1 endet mit Exit 0 (Unit-Tests, Lint, Debug-Build); jetzt rot, weil es noch kein Projekt gibt
  - Test belegt - bricht die Aufnahme nach erkanntem Teiltext ab, ist dieser Text gespeichert
  - Test belegt - die Liste ist nach Datum gruppiert und sortiert, auch über Mitternacht und Zeitumstellung
  - Test belegt - ein abgehakter Eintrag ist aus der Liste weg und lässt sich kurz zurückholen
  - Test belegt - das zusammengeführte Manifest enthält keine INTERNET-Berechtigung
  - Am Gerät im Flugmodus - Kachel antippen, sprechen, Eintrag erscheint ohne weiteren Tipp (Protokoll in docs/geraetetest.md)
checks:
  - powershell -NoProfile -ExecutionPolicy Bypass -File check.ps1
haltepunkte: 2, 7
```

`haltepunkte`: `keine` | `jede_einheit` | Einheitsnummern (`2, 4`). Nach einer
Haltepunkt-Einheit (im Plan abgehakt) sperrt die Harness weitere Aenderungen, bis der
Nutzer mit "weiter" (oder ja/ok/passt/los) antwortet.

## Notizen

**Begriff:** Gewünscht war "TTS". Beschrieben ist Sprache zu Text, also Spracherkennung (STT). Geplant ist STT.

### Bedienung
1. Kachel in den Schnelleinstellungen oder App-Symbol antippen. Die Aufnahme läuft sofort.
2. Sprechen. Der erkannte Text läuft live mit.
3. Bei Sprechpause oder Tipp auf "Fertig" wird gespeichert. Keine Rückfrage, kein Titel, keine Kategorie. Kurze Vibration.
4. Die Liste zeigt offene Einträge, gruppiert in "Heute", "Gestern" und ältere Tage, neueste oben.
5. Abhaken lässt den Eintrag verschwinden. "Rückgängig" bleibt etwa 5 Sekunden sichtbar.
6. Eintrag antippen: Text korrigieren. Tippen statt Sprechen geht immer.

Leitregel: Ein Gedanke darf nie verloren gehen. Lieber ein halber Satz in der Liste als eine Fehlermeldung.

### Annahmen (Nutzer kann widersprechen)
- Eine Aufnahme ergibt einen Eintrag.
- Alles bleibt auf dem Handy: kein Konto, keine Cloud, keine KI. Gespeichert wird nur Text, kein Ton.
- "Verschwindet" heißt ausgeblendet: In der Datenbank steht ein Erledigt-Zeitpunkt, sonst ginge "Rückgängig" nicht.
- Verteilung als APK, kein Play Store.

### Geklärt am 29.12.2026
1. Sortiert wird nach Aufnahmedatum. "Morgen" oder "Freitag" bleibt einfach Text im Eintrag.
2. Zielgerät: Pixel 7 Pro des Nutzers (Android 17 laut Gerätetest der HX60-Foto-App vom 14.12.2026).
3. Die Aufnahme startet auch bei gesperrtem Handy, ohne die Liste zu zeigen.

### Nicht in v0.1
Erinnerungen, Prioritäten, Kategorien, Suche, Statistik, Synchronisierung, Startbildschirm-Widget.

### Technik
- Kotlin, Compose, Room, ein Modul `:app`, Paket `de.martin.gedanken`. Kein Hilt, Abhängigkeiten von Hand übergeben.
- Versionen, die hier schon laufen (HX60-Foto-App, Trainingsplan-App): Gradle 8.10.2, AGP 8.7.3, Kotlin 2.0.21,
  KSP 2.0.21-1.0.28, Compose BOM 2024.10.01, Room 2.6.1, Robolectric 4.13 (auf sdk 34 festlegen), compileSdk 35.
- Tabelle `thought`: `id`, `text`, `createdAt`, `doneAt` (leer = offen).
- Spracherkennung hinter einer Schnittstelle, in Tests eine Attrappe. Echt: `SpeechRecognizer` auf dem Gerät.
- API-Stufen (aus `D:/Android/Sdk/platforms/android-35/data/api-versions.xml`): `createOnDeviceSpeechRecognizer` 31,
  `checkRecognitionSupport`, `triggerModelDownload` und `EXTRA_SEGMENTED_SESSION` 33. Daher minSdk 33.
- Die Kachel öffnet eine sichtbare Aufnahme-Activity, kein Hintergrunddienst. Ab API 34 nur
  `startActivityAndCollapse(PendingIntent)`, die alte Variante wirft bei targetSdk 34+ eine Ausnahme.
- Prüfen, ob das Manifest für den Erkennungsdienst einen `<queries>`-Eintrag braucht.

### Fallstricke auf diesem Rechner
- Standard-Java ist 25. `check.ps1` muss `JAVA_HOME=D:\Tools\jdk-17.0.21+9` **immer** setzen, nicht nur wenn leer
  (so macht es die Trainingsplan-App). `ANDROID_HOME=D:\Android\Sdk` ebenfalls, dann braucht es kein `local.properties`.
- Kein Emulator. Compose-Screenshots unter Robolectric mit `decorView.draw(Canvas)`, `captureToImage` läuft in eine
  Zeitüberschreitung (HX60-Foto-App, PROGRESS.md).

### Größtes Risiko
Die Spracherkennung liefert der Hersteller, nicht die App. Laut Android-Doku dürfen Erkenner die eingestellte
Pausenlänge ignorieren und dann mitten im Gedanken abbrechen. Deshalb kommt die Sprachprobe als Einheit 2 vor allem
anderen. Bestanden heißt: mindestens 8 von 10 Sätzen stimmen sinngemäß, kein Pausen-Satz verliert Text, das Mikrofon
ist in höchstens 1 s bereit. Einheit 2 wird auch bei "durchgefallen" abgehakt, sonst greift der Haltepunkt nicht.
Dann entscheidet der Nutzer dort:
- A: normaler Android-Erkenner. Kleiner Aufwand, der Ton kann aber an Google gehen. Das Flugmodus-Kriterium in
  `fertig_wenn` ist damit wohl nicht zu halten, also Vertragsänderung nötig.
- B: Offline-Modell in der App (Vosk oder whisper.cpp). Bleibt privat, die App wird größer, mehr Aufwand.
