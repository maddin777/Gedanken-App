# Fehlerlog

> Jeder Fehlschlag des Agenten wird hier zu einer Harness-Aenderung (Skill `/harness-fehler`).
> Regel: Der letzte Fehler hat einen Vertrag, ein Werkzeug, einen Check oder eine Berechtigung geaendert.

| Datum | Symptom | Sehen / Tun / Erkennen? | Harness-Teil | Aenderung |
|---|---|---|---|---|
| 29.12.2026 (nachgetragen 31.12.) | v0.1: Neustart-Fehler nach falscher Vermutung korrigiert (fec49d8), der Nutzer musste vergeblich neu starten und testen | Erkennen: keine Probe, die den Fehler vor der Korrektur zeigte | Arbeitsweise, Werkzeug | `CLAUDE.md` Regel 8 "Erst nachstellen, dann beheben". Geräteprobe `SpeechOnDeviceProbe` gibt es seit Einheit 7 |
| 29./30.12.2026 (nachgetragen 31.12.) | v0.1: Unabhängige Prüfung erst in Einheit 8, zweimal DURCHGEFALLEN (Gesprochenes ging ohne Meldung verloren) | Erkennen: Prüfung kam zu spät | Vertrag, Prüfer | `harness-vertrag`: Ausfälle vorab als Kriterien, `harness-stille-fehler` direkt nach der riskantesten Einheit |
| 31.12.2026 | Fehlerlog war trotz beider Fälle leer, Regel 7 nicht befolgt | Erkennen: nichts fragte danach | Ausgang | `harness-abschluss`: ohne Eintrag wird der Vertrag nicht geschlossen (Anweisung, kein Hook) |
| 31.12.2026 | v0.1 und v0.2 in einer Sitzung, sechsmal zusammengefasst | Sehen: Details können beim Zusammenfassen verloren gehen | Zustand | `harness-vertrag`: neuer Vertrag, neue Sitzung |
