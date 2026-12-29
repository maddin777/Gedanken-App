# Sprachprobe (Einheit 2)

**Urteil: bestanden.** 29.12.2026, 20:08 bis 20:11 Uhr, Pixel 7 Pro mit Android 17, gesprochen vom Nutzer im Flugmodus.

| Maßstab aus dem Vertrag | Ergebnis | |
|---|---|---|
| mindestens 8 von 10 Sätzen stimmen sinngemäß | 10 von 10 | erfüllt |
| kein Pausen-Satz (3, 6, 9) verliert Text | keiner | erfüllt |
| Mikrofon in höchstens 1 s bereit | 189 bis 241 ms | erfüllt |

Fehlermeldungen des Erkenners gab es keine. Rohprotokoll vom Handy: `docs/sprachprobe-rohdaten.tsv` (Versuch,
Satz, Millisekunden seit dem Tipp auf "Aufnehmen", Ereignis, Text).

## Soll und Ist

Gewertet ist je Satz der erste fertige Versuch, den der Nutzer nicht als Versprecher markiert hat. Diese Regel stand
vor der Probe fest. Das Ist ist unverändert aus dem Protokoll übernommen.

| Nr. | Soll | Ist | Mikrofon bereit | Sinngemäß |
|---|---|---|---|---|
| 1 | Ich muss morgen noch Milch und Brot kaufen. | Ich muss morgen noch Milch und Brot kaufen. | 210 ms | ja |
| 2 | Beim Zahnarzt anrufen und einen neuen Termin ausmachen. | Beim Zahnarzt anrufen und einen neuen Termin ausmachen. | 201 ms | ja |
| 3 (Pause) | Ich wollte Mama anrufen / und sie fragen, ob sie am Sonntag Zeit hat. | Ich wollte Mama anrufen. Und sie fragen ob sie am Sonntag Zeit hat? | 241 ms | ja |
| 4 | Die Winterreifen sind noch im Keller und müssen vor Freitag aufs Auto. | Die Winterreifen sind noch im Keller und müssen vor Freitag aufs Auto. | 189 ms | ja |
| 5 | Idee für ein Geschenk: ein Kochkurs für zwei Personen. | Idee für ein Geschenk, ein Kochkurs für zwei Personen. | 195 ms | ja |
| 6 (Pause) | Für das Treffen am Mittwoch brauche ich die Unterlagen / und den Schlüssel vom Büro. | Für das Treffen am Mittwoch brauche ich die Unterlagen. Und den Schlüssel vom Büro. | 201 ms | ja |
| 7 | Das Paket bis achtzehn Uhr bei der Post abholen. | Das Paket bis 18 Uhr bei der Post abholen. | 191 ms | ja |
| 8 | Die Stromrechnung überweisen, einhundertsiebenundzwanzig Euro. | Die Stromrechnung überweisen 127 Euro. | 220 ms | ja |
| 9 (Pause) | Wenn ich nach Hause komme, zuerst die Waschmaschine anstellen / und danach die Pflanzen gießen. | Wenn ich nach Hause komme, zuerst die Waschmaschine anstellen und danach die Pflanzen gießen. | 203 ms | ja |
| 10 | Nachschauen, warum das WLAN im Schlafzimmer so langsam ist. | Nachschauen warum das WLAN im Schlafzimmer so langsam ist? | 197 ms | ja |

Alle Wörter stimmen. Abweichungen gibt es nur bei Satzzeichen, Großschreibung nach der Pause und Zahlen als Ziffern.

## Nicht gewertete Versuche

Der Nutzer hat drei Versuche als Versprecher markiert:

| Nr. | Ist | Beobachtung |
|---|---|---|
| 1 | Um noch Milch und Brot kaufen. | Der Anfang fehlt. Aus dem Protokoll ist nicht zu erkennen, ob es ein Versprecher oder ein Fehler des Erkenners war. |
| 3 | Ich wollte Mama anrufen. | "Fertig" wurde vor dem zweiten Teil angetippt. |
| 9 | Wenn ich nach Hause komme, zuerst die Waschmaschine anstellen | "Fertig" wurde vor dem zweiten Teil angetippt. |

Zählt man bei Satz 1 streng den ersten Versuch, sind es 9 von 10, also immer noch bestanden. Bei 3 und 9 beendete der
Tipp auf "Fertig" die Aufnahme, nicht der Erkenner.

## Grenzfälle und was die Probe nicht zeigt

- **Automatisches Ende nach Stille ist ungeprüft.** Jede Aufnahme endete mit "Fertig". Ob der Erkenner nach den
  eingestellten 5 s Stille selbst abschließt, muss Einheit 4 am Gerät klären.
- **Länge der Pausen nur geschätzt.** Zwischen dem letzten Text vor und dem ersten Text nach der Pause lagen 4,5 s
  (Satz 3), 5,8 s (Satz 6) und 3,9 s (Satz 9). Darin steckt noch Sprech- und Rechenzeit. Bei Satz 9 waren es also
  etwa 3 s, vielleicht etwas weniger.
- **Startzeit nur in der laufenden App.** Gemessen ist vom Tipp auf "Aufnehmen" bis zum bereiten Mikrofon. Der Start
  über die Kachel kommt in Einheit 6 dazu.
- **Offline:** Im Protokoll steht `wlan=true`. Das ist kein Beleg für aktives WLAN, denn die Abfrage unterscheidet nicht
  zwischen "an" und "aus wegen Flugmodus". Das Systemprotokoll des Handys zeigt: WLAN ab 20:08:16 im Abbau, um 20:11:14
  noch getrennt, ab 20:11:16 wieder verbunden. Alle Aufnahmen lagen zwischen 20:08:26 und 20:11:07.
- **Umfang:** eine Person, ein Durchgang, vorgelesene Sätze.

## Folgen für die nächsten Einheiten

- Der Weg steht: `createOnDeviceSpeechRecognizer` mit `EXTRA_SEGMENTED_SESSION`, `de-DE`, Stille 5 s.
- Bei längeren Pausen liefert der Erkenner mehrere Teile. Die App muss sie zusammensetzen, der zweite beginnt mit
  einem Leerzeichen und großem Anfangsbuchstaben.
- Das Manifest braucht `<queries>` für `android.speech.RecognitionService`. Ohne ihn meldet Android, es gebe keine
  Spracherkennung auf dem Gerät, und das Anlegen des Erkenners wirft eine Ausnahme.
