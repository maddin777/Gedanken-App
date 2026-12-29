# Gedanken

Android-App für Gedanken, die sonst weg wären: antippen, sprechen, fertig. Der Gedanke steht als Text in einer Liste und
verschwindet beim Abhaken.

Alles bleibt auf dem Handy. Die App hat keine Internet-Berechtigung, gespeichert wird nur Text. Der Ton liegt bis zur
Erkennung im Arbeitsspeicher und nie in einer Datei.

## Bedienung

| Was | Wie |
|---|---|
| Gedanken einsprechen | Kachel in den Schnelleinstellungen oder App-Symbol antippen und sprechen. Nach 6 Sekunden Stille oder mit "Fertig" wird gespeichert. |
| Gedanken tippen | "Tippen" antippen. |
| Abhaken | Kästchen vor dem Eintrag antippen. "Rückgängig" steht danach 5 Sekunden da und gilt für den zuletzt abgehakten Eintrag. |
| Text korrigieren | Eintrag antippen. |

- **Gesperrtes Handy:** Die Kachel nimmt auch dann auf. Die Liste bleibt dabei verborgen.
- **Mittendrin weg:** Wer die App verlässt oder auf "Zurück" tippt, findet sofort einen Eintrag in der Liste. Solange noch
  kein Wort erkannt ist, heißt er "Aufnahme noch ohne Text", kurz darauf steht dort der Text. Bleibt er so stehen, hat die
  Erkennung nicht geklappt, oder Android hat die App vorher beendet. Der Ton ist dann weg, aber Datum und Uhrzeit nicht.
- **Nach einem Neustart:** Das Handy einmal entsperren, vorher geht die Kachel nicht. Die Spracherkennung lädt danach gut
  20 Sekunden. Sprechen geht trotzdem sofort, sobald "Ich höre zu" dasteht. Der Text kommt später.

### Kachel einrichten

Schnelleinstellungen ganz herunterziehen, auf den Stift tippen und "Neuer Gedanke" nach oben ziehen.

### Grenzen

- Deutsch ist fest eingestellt. Fehlt das Sprachmodell, bietet die App das Laden an. Dafür muss das Handy einmal online sein.
- Kein Backup: Beim Wechsel auf ein neues Handy kommen die Einträge nicht mit. Beim Deinstallieren gehen sie verloren.
- Geprüft auf einem Pixel 7 Pro mit Android 17. Nötig ist Android 13 mit Spracherkennung auf dem Gerät.

## Installieren

Nötig sind JDK 17 und das Android SDK. Die Pfade stehen in `check.ps1`.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File check.ps1
```

Das führt Tests und Lint aus und baut die App. Danach auf das verbundene Handy damit:

```powershell
D:\Android\Sdk\platform-tools\adb.exe install -r app\build\outputs\apk\debug\app-debug.apk
```

`-r` behält die Einträge. **Nie deinstallieren und nie `connectedAndroidTest` starten**, beides löscht die Liste.

## Entwickeln

| Thema | Datei |
|---|---|
| Ziel, Technik, Fallstricke | `.harness/CONTRACT.md` |
| Stand und Entscheidungen | `.harness/PROGRESS.md` |
| Spracherkennung am Handy | `docs/sprachprobe.md` |
| Gerätetest, Messungen, Probe am Gerät | `docs/geraetetest.md` |

Soll-Bilder nach gewollten Änderungen am Aussehen neu aufnehmen und ansehen: `gradlew testDebugUnitTest -PneueBilder`.
Abläufe am Gerät mitlesen, ohne Texte: `adb logcat -s Gedanken`.
