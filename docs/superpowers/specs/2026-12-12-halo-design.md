# Halo – Design

Stand: 2026-12-12. Android-App für die Amazfit Helio Strap, die Zepp ersetzt.

## Absicht

Eine eigene App für die Helio Strap mit drei Funktionen, die Zepp nicht oder schlecht kann:
ein smarter Wecker (auch nach Schlafdauer), bessere nachträgliche Trainingserkennung, und
die grobe Uhrzeit per Vibration am Band. Alles bleibt auf dem Handy.

## Grundlage

Halo ist ein Fork von [unstrap](https://github.com/sayed0am/unstrap) (MIT/Apache-2.0, Stand
Commit vom 2026-12-08). unstrap ersetzt Zepp bereits vollständig: Kopplung (Auth-Key einmal über
Zepp), verschlüsseltes Protokoll, History-Sync, Live-Puls, Workouts, Wecker aufs Band,
eigene Vibrationsmuster, Workout-Vorschläge aus der History, Firmware-Updates.
Alle bisherigen unstrap-Funktionen bleiben erhalten.

### Approaches (gewählt: 1)

1. **unstrap forken und drei Funktionen ergänzen** – gewählt. Das Schwierige (Protokoll,
   Sync) ist auf echter Hardware geprüft; Nachteil: großes fremdes Projekt.
2. Eigene schlanke App nur mit unstraps `protocol/`-Modul – eigene Optik, aber Sync,
   Speicherung und Schlafanzeige neu bauen.
3. unstrap installieren und Funktionen upstream vorschlagen – kaum Arbeit, aber keine eigene App.

Ein Neubau ohne unstrap scheidet aus (Monate Reverse Engineering).

## Ziele

### 1. Smarter Wecker

Zwei Modi, beide mit Weckfenster (einstellbar **30–60 min**, Standard 30):

- **Feste Uhrzeit** (z. B. 7:00): Fenster liegt *vor* der Uhrzeit (6:30–7:00).
- **Schlafdauer** (Standard 8 h, einstellbar): Ab 4:00 liest das Handy die Minutendaten
  vom Band und bestimmt die Einschlafzeit. Liegt noch kein Schlaf vor, prüft es alle
  30 min erneut. Zielzeit = Einschlafzeit + Dauer; das Fenster liegt *nach* der Zielzeit.
  - **„Spätestens um“** mit eigenem An/Aus-Schalter (an an Uni-Tagen, am Wochenende aus).
    Ist er an, endet das Fenster spätestens dann.

Wecklogik im Fenster:
- Das Handy verbindet sich, holt alle 2–3 min die neuen Minuten-Datensätze
  (ACTIVITY, `02-history-sync.md` §3.1: Modus REM/NREM/wach, `sleepProbDeep`,
  `sleepProbRem`, Bewegung, Puls) und hört den Live-Puls mit (`01` §5.6).
- Geweckt wird, sobald das Band nicht Tiefschlaf vermutet *und* Bewegung oder ein
  Pulsanstieg vorliegt (2 Minuten in Folge). Spätestens am Fensterende.
- **Persönliche Basislinie:** Aus den eigenen vergangenen Nächten (Schlafphasen des
  Bandes, SLEEP_RESULT §3.3, plus Minutenpuls) lernt die App, wie Puls und Bewegung in
  deinem Leicht- vs. Tiefschlaf aussehen, und nutzt das als Schwellen. Bis genug Nächte
  da sind (Vorschlag: 3), gilt allein die Phase des Bandes.
- Wecken = Dauer-Vibration (`0x001A 03`) bis zum Ausschalten in der Handy-Benachrichtigung
  oder höchstens ein paar Minuten. Antippen des Bandes stoppt diese Vibration nicht
  (am Band getestet, siehe `01` §5.8).
- **Absicherung:** Zusätzlich wird ein normaler Bandwecker gesetzt (feste Uhrzeit: auf
  die Uhrzeit; Schlafdauer: auf „spätestens um“, falls an, sonst auf Fensterende sobald
  berechnet). Den stoppt Doppeltippen wie gewohnt; er wird gelöscht, wenn das Handy schon
  geweckt hat.

### 2. Trainingserkennung (nachträglich)

unstrap schlägt nach dem Sync bereits Trainings vor (`WorkoutSuggestions`: ≥ 10 min über
40 % Herzfrequenzreserve). Ergänzt wird:
- **Eigene Trainings-Pulsschwelle (bpm)** in den Einstellungen; ersetzt die berechnete
  Schwelle, weil Medikamente den Ruhepuls anheben. Leer = bisherige Berechnung.
- **Gym-Ort:** Ort einmal festlegen (aktueller Standort, Radius ~100 m). Aufenthalte dort
  werden mitgeschrieben (`LocationManager.addProximityAlert`, keine Play Services; braucht
  Standort „Immer erlauben“). Nach dem Sync wird innerhalb eines Aufenthalts die Zeit vom
  ersten bis letzten Minutenwert über der Schwelle (mind. 10 min) **automatisch** als
  Krafttraining gespeichert (`SavedWorkoutEditor.saveFromHistory`). Andere Orte bleiben
  Vorschläge zum Bestätigen.
- Nachträglich manuell eintragen gibt es bereits.

### 3. Uhrzeit per Vibration

- Automatisch zu festen Zeiten; einstellbar: An/Aus, Zeitraum (Standard 8–22 Uhr),
  Abstand (30/60/120 min, Standard 60).
- Muster über `0x0018` (MotorVibrate, `01` §5.8): **lang = Stunde (1–12), kurz = Viertel
  (0–3)**, auf die nächste Viertelstunde gerundet. 14:30 = 2× lang, Pause, 2× kurz.
- Ausgesetzt, wenn das Band nicht getragen wird, du schläfst oder ein Training läuft.

### 4. Eigene App

- Name **Halo**, eigene `applicationId` (installierbar neben/statt unstrap; Kotlin-Pakete
  `org.openstrap.*` bleiben, kein Massen-Umbenennen).
- In-App-Update zeigt auf `nphjfvp/FitBit` statt `sayed0am/unstrap` (`Releases.REPO`).
  Releases baut die vorhandene GitHub-Action bei einem Tag `vX.Y.Z`; dafür muss im Repo
  ein eigener Signier-Schlüssel als Secret hinterlegt werden (einmalig, durch den Nutzer).
- Lizenzdateien und Herkunftshinweis auf unstrap bleiben.

## Nicht-Ziele

- Uhrzeit per Antippen des Bandes (Band meldet Taps nicht ans Handy).
- Live-Trainingserkennung während des Trainings.
- Import der Zepp-Daten (Zepp-Export enthält nach aktuellem Wissen keine Schlafphasen pro
  Minute; die Basislinie kommt aus den eigenen Nächten).
- iOS, Parallelbetrieb mit Zepp (das Band hält nur eine Verbindung).

## Anti-Ziele

- Ein Wecker, der verschläft: Der Bandwecker als Absicherung ist Pflicht, wann immer die
  Zielzeit bekannt ist.
- Gesundheitsdaten verlassen das Handy.

## Randbedingungen

- Die erste Kopplung braucht einmal Zepp (Auth-Key); danach Zepp erzwungen beenden, Band dort
  nicht entkoppeln.
- Kein Android-SDK in der Entwicklungsumgebung: gebaut und getestet wird über GitHub Actions.
- Funktionen am Band (Vibration, nächtlicher Sync) lassen sich nur mit echter Strap prüfen.

## Offene Punkte für den Bauenden

- Ob die Minutendaten (`sleepProbDeep` usw.) nachts nahezu live verfügbar sind oder erst nach
  dem Aufwachen berechnet werden: am Band prüfen; Rückfall = Puls + Bewegung allein.
- Genaue Schwellen der Leichtschlaf-Regel und Vibrationslängen: aus Tests festlegen.
- Wie zuverlässig `addProximityAlert` im Hintergrund auslöst (Android drosselt Standort im
  Hintergrund); darum werden Start/Ende am Puls getrimmt.
- UI im Stil von unstrap (`docs/design/halo/`), Einstellungen neben den bestehenden Weckern.
