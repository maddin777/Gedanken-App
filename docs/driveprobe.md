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

## Ergebnis

Noch nicht gelaufen.
