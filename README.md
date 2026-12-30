# Gedanken

Android-App für Gedanken, die sonst weg wären: antippen, sprechen, fertig. Der Gedanke steht als Text in einer Liste und
verschwindet beim Abhaken.

Alles bleibt auf dem Handy. Die App hat keine Internet-Berechtigung, gespeichert wird nur Text. Der Ton liegt bis zur
Erkennung im Arbeitsspeicher und nie in einer Datei.

## Bedienung

| Was | Wie |
|---|---|
| Gedanken einsprechen | Kachel in den Schnelleinstellungen antippen und gleich sprechen. Oder die App öffnen und "Neuer Gedanke" antippen. Nach 6 Sekunden Stille oder mit "Fertig" wird gespeichert. |
| Gedanken tippen | "Tippen" antippen. |
| Abhaken | Kästchen vor dem Eintrag antippen. "Rückgängig" steht danach 5 Sekunden da und gilt für den zuletzt abgehakten Eintrag. |
| In Arbeit nehmen | Dreieck rechts am Eintrag antippen. Er steht dann ganz oben. Es ist immer nur einer, ein anderer löst ihn ab. Die zwei Striche beenden es. |
| Rückblick | Oben rechts "Geschafft" antippen. Du siehst, was du heute und diese Woche (ab Montag) abgehakt hast. Ein Häkchen wegnehmen holt den Eintrag zurück in die Liste. |
| Text korrigieren | Eintrag antippen. |

- **Gesperrtes Handy:** Die Kachel nimmt auch dann auf. Die Liste bleibt dabei verborgen.
- **Mittendrin weg:** Verlässt du die App, sobald "Ich höre zu" dasteht, erscheint die Aufnahme sofort in der Liste. Solange
  noch kein Wort erkannt ist, heißt sie "Aufnahme noch ohne Text", danach steht dort der Text. Hört die Erkennung keine
  Worte, verschwindet der Eintrag wieder. Das kann auch bei sehr undeutlicher Sprache passieren.
- **Wenn es nicht klappt:** "Aufnahme nicht erkannt" heißt, die Erkennung ist gescheitert. Bleibt "Aufnahme noch ohne Text"
  stehen, hat Android die App vorher beendet. In beiden Fällen ist der Ton weg, der Eintrag erinnert nur daran.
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
