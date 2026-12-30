# Drive-Probe

Frage: Kann die App eine Excel-Datei in Google Drive zuverlässig immer wieder überschreiben, ohne Internet-Berechtigung und nur
über die Dateiauswahl von Android? Geprüft mit einer getrennten Probe-App (`de.martin.driveprobe`) und erfundenen Einträgen.

## Wann bestanden (festgelegt am 30.12.2026, vor dem ersten Lauf)

**Bestanden**, wenn alles zutrifft:
- Es bleibt immer dieselbe Datei, es entstehen keine Doppel.
- Auf der Seite von Google liegt am Ende genau die letzte Fassung, Byte für Byte, auch wenn sie kürzer ist als die davor.
- Die Berechtigung gilt noch, nachdem Android die App beendet hat, und auch ohne sichtbare App bei gesperrtem Handy.
- Ohne Netz: Entweder kommt die letzte Fassung später von selbst an, oder das Schreiben scheitert so, dass die App es merkt.

**Durchgefallen** bei Resten alter Fassungen, Doppeln, verlorener Berechtigung oder einem gemeldeten Erfolg, der nie ankommt.

Fehlerfreies Schreiben und Zurücklesen am Handy zählt nicht als angekommen, das zeigt nur den örtlichen Stand der Drive-App.

## Schritte

| Nr | Schritt | Wer |
|---|---|---|
| 1 | Ort in Drive wählen, lange Fassung (300 Einträge) schreiben | Nutzer |
| 2 | App beenden, dann andere lange Fassung schreiben | per adb |
| 3 | Kurze Fassung (3 Einträge) | per adb |
| 4 | Bei gesperrtem Handy schreiben | per adb |
| 5 | Im Flugmodus zweimal verschieden schreiben, dann Flugmodus aus | Nutzer |
| 6 | Datei am PC in Google Tabellen öffnen | Nutzer |
| 7 | Datei in den Papierkorb legen, noch einmal schreiben | Nutzer und adb |
| 8 | Während der Probe ergänzt: Datei endgültig löschen, zweimal schreiben | Nutzer und adb |

## Ergebnis

Pixel 7 Pro, 30.12.2026, Drive 2.26.502.0. Rohdaten in `driveprobe-protokoll.txt`, Schreibcode in `driveprobe-code.txt`.

| Nr | Am Handy | Bei Google |
|---|---|---|
| 1 Anlegen | geschrieben in 69 ms, Berechtigung dauerhaft, Ort ist Drive | hochgeladen, Änderungszeit springt |
| 2 Nach dem Beenden der App | geschrieben, Berechtigung noch da, neuer Prozess | hochgeladen, Änderungszeit springt |
| 3 Kurze Fassung | 1753 statt 2723 Bytes, keine Reste | hochgeladen, Änderungszeit springt |
| 4 Gesperrt, ohne sichtbare App | geschrieben | hochgeladen, Änderungszeit springt |
| 5 Flugmodus, zwei Fassungen | beide ohne Fehler geschrieben (netz=false) | die zweite (`offline-b`) kam an, siehe unten |
| 6 In Google Tabellen geöffnet | danach wieder überschrieben | hochgeladen, Änderungszeit springt |
| 7 Papierkorb | Schreiben meldet Erfolg | kam in der weggeworfenen Datei an, **Byte für Byte gleich** (1805 Bytes, sha256 ab1a522e8027e39f…) |
| 8 Endgültig gelöscht | Schreiben meldet zweimal Erfolg | **kommt nie an**, Änderungszeit bleibt stehen |

**Beleg für das Ankommen:** Google Tabellen hat die Datei beim Öffnen neu gespeichert (8108 statt 1784 Bytes). Diese Fassung kam zurück
aufs Handy und enthält alle Zellen aus `offline-b`, mit Umlauten, Emoji und Zeilenumbruch. `=1+1` ist Text, keine Formel.

**Für den Einbau wichtig:**
- Ohne Netz meldet Drive Erfolg und lädt später hoch. Die App darf nur "an Drive übergeben" sagen, nicht "in Drive gespeichert".
- Liegt die Datei im Papierkorb, meldet das Schreiben trotzdem Erfolg, und keine Angabe von Drive verrät es.
- Google Tabellen speichert die Datei beim Öffnen um. Die App setzt sich beim nächsten Schreiben durch.

- **Ankunft erkennen:** Nach jedem Hochladen lag die Änderungszeit der Datei 1 bis 3 Sekunden nach dem Schreiben (nach dem Flugmodus
  107 Sekunden, dort womöglich durch Google Tabellen). Bei der gelöschten Datei blieb sie über 90 Sekunden und zwei Versuche
  unverändert. Damit kann die App melden, wenn etwas nicht ankommt.
- **Nachtrag vom selben Tag, Durchlauf mit der App:** Die 1 bis 3 Sekunden sind gegen die Uhr des Handys gemessen und taugen nicht als
  Regel. Drive nennt die Zeit des Servers, das Handy ging 1,6 Sekunden vor (gegen den PC gemessen, der auf 0,02 Sekunden stimmt). In
  der App lag die Änderungszeit einmal 0,16 Sekunden vor dem Ende des Schreibens. Verlässlich ist nur, dass sie springt.

Der Download kam vom Nutzer im Browser am PC, nach dem Wiederherstellen aus dem Papierkorb. Er sah in Drive immer nur eine Datei. Die
Drive-Verbindung von Claude fand die Datei nicht, vermutlich ein anderes Google-Konto.

Nicht geprüft: mehrere Tage Abstand, Neustart des Handys, voller Drive-Speicher, abgemeldetes Google-Konto.

## Urteil

**Bestanden für den normalen Gebrauch, mit einer Einschränkung.** Dieselbe Datei, keine Doppel, keine Reste, Berechtigung bleibt,
Inhalt beim Server Byte für Byte gleich, offline Geschriebenes kommt nach.

Die Einschränkung: Wird die Datei endgültig gelöscht, meldet Drive Erfolg, der nie ankommt. Das steht oben wörtlich als Grund fürs
Durchfallen. Es trifft nur diesen Fall und ist an der Änderungszeit erkennbar. Der Weg ist deshalb nur brauchbar, wenn die App die
Ankunft selbst nachprüft. Ob er so gebaut wird, entscheidet der Nutzer am Haltepunkt.
