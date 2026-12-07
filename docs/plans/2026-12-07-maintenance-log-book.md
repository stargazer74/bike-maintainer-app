# Wartungsbuch in der App (#141) Implementation Plan

**Goal:** Die Fahrzeugseite zeigt die erfassten Wartungen. Ein Eintrag lässt sich öffnen, ändern (auch Messwerte) und löschen.

**Entscheidungen (2026-12-07):**
- Ändern und Löschen schon übertragener Einträge **nur online**, wie das Bearbeiten von Aufgaben: keine neue Art von
  Outbox-Eintrag, keine Konflikte mit der Web-App. Lesen geht offline (Zwischenspeicher, `callCached`).
- **Messwerte sind beim Bearbeiten änderbar** (z. B. Tippfehler in der Profiltiefe), vorbelegt über `Measurements.toDrafts`
  (gibt es seit app#70).
- `PUT` ersetzt den ganzen Eintrag. Material und Arbeitskosten kennt die App nicht: Vor dem Speichern wird der Eintrag
  frisch geladen, beides wird unverändert mitgeschickt.
- Eintrag inzwischen gelöscht (404): „Der Eintrag wurde in der Web-App gelöscht.“, zurück.
- Fahrzeugseite: die 5 neuesten Einträge, „Alle anzeigen“ klappt den Rest auf.
- Nicht dabei: „zuletzt am … bei … km“ auf der Aufgabenkarte (eigenes Ticket).

**Architecture:**
- `domain.MaintenanceLog` (id, Datum, km, Aufgaben-IDs, Notiz, Messwerte). Material und Kosten bleiben im Datenteil.
- `MaintenanceRepository`: `logs(vehicleId)` (`callCached`, Schlüssel `OfflineKeys.logs`), `storedLogs`,
  `log(vehicleId, logId)`, `updateLog(vehicleId, logId, …)` (GET + PUT mit übernommenen `materials`/`laborCost`),
  `deleteLog(vehicleId, logId)`. Nur online; ohne Verbindung `AppError.Network`.
- `VehicleViewModel` lädt die Einträge zusammen mit Fahrzeug und Aufgaben (sonst verschiebt das spät ankommende
  Wartungsbuch die Knöpfe darunter, Taps gehen verloren); ein Fehler blendet das Wartungsbuch nur aus.
- `LogMaintenanceRoute(vehicleId, pendingId, logId)`: mit `logId` bearbeitet das Formular einen übertragenen Eintrag
  („Wartung bearbeiten“), Speichern ruft `updateLog`, neu ist „Wartung löschen“ mit Rückfrage. Ergebnis `LogResult.CHANGED` bzw.
  `DELETED` an die Fahrzeugseite.

**Tests:** Repository gegen MockWebServer (Cache, Erhalt von Material/Kosten, 404), ViewModel-Tests mit Fakes,
Compose-Tests, Cucumber (`maintenance-log-book.feature`): Messwert korrigieren, Eintrag löschen, offline nur lesen.
`FakeBackend` bekommt GET/PUT/DELETE `/maintenance-logs/{logId}`. Der Testbildschirm der Szenarien ist 2000 dp hoch,
damit das Formular mit Messwerten und „Wartung löschen“ ohne Scrollen passt.

**Schritte:**
- [x] Domain-Modell, Repository-Methoden, Offline-Schlüssel, Fake-Repository, Tests
- [x] Wartungsbuch auf der Fahrzeugseite (ViewModel, Screen, Texte)
- [x] Formular im Bearbeiten-Modus mit Löschen (ViewModel, Screen, Navigation, Texte)
- [x] FakeBackend und Cucumber-Szenarien
- [x] `assembleDebug testDebugUnitTest koverVerifyDebug lintDebug` grün
