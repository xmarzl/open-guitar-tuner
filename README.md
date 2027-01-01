# Opentuner

Android-Gitarrenstimmgerät im Aquarell-Look. Vollbild, nur Hochformat.

- **Obere Leiste:** Instrument, Tuning und Kammerton in Hertz (415–466 Hz) – jeweils antippen, die
  Auswahl öffnet sich als Aquarell-Popup. Instrumente: Gitarre, 7-Saiter, 12-Saiter, Bass (4/5 Saiten), Ukulele,
  Banjo, Mandoline, Violine, Bratsche, Cello.
- **Farbskala:** Der ganze Bildschirm ist rot – gelb – grün – gelb – rot. Der Balken über die volle
  Breite zeigt, wie weit die angeschlagene Saite vom Zielton entfernt ist (oben = zu hoch, unten = zu
  tief, ±50 Cent). Im grünen Bereich stehen die gemessene Frequenz und die Abweichung in Cent.
- **Saitenreihe:** Die Saite, die dem gemessenen Ton am nächsten liegt, wird hervorgehoben. Antippen
  hält eine Saite fest, dann wird nur gegen sie gemessen. Bleibt eine Saite kurz im grünen Bereich,
  wird sie von Hand eingekreist.
- **Zeitstreifen:** Der Verlauf der Note läuft von rechts (jetzt) nach links, wo er zu Staub zerfällt.
  In den Einstellungen (Schieberegler-Symbol) abschaltbar, Länge 1–10 Sekunden.
- **Alle Saiten (experimentell, in den Einstellungen einschaltbar):** Alle leeren Saiten einmal anschlagen und klingen lassen – jede Saite bekommt ihren
  eigenen Balken mit Cent-Wert. Die Saiten müssen auf etwa ±60 Cent vorgestimmt sein. Nicht für den
  12-Saiter und „Chromatisch“.
- **Reißwarnung:** Tunings, die Saiten zwei Halbtöne oder mehr über die Standardstimmung spannen,
  sind in der Auswahl und auf dem Hauptbildschirm markiert.
- **Dunkles Aquarell:** Mond/Sonne rechts unter der oberen Leiste schaltet um; Voreinstellung ist der Systemmodus.

Die Tonhöhe wird mit dem YIN-Algorithmus aus dem Mikrofonsignal bestimmt; die App braucht dafür
die Mikrofon-Berechtigung. Mindestversion: Android 9.

## Bauen

```
./gradlew assembleDebug        # APK unter app/build/outputs/apk/debug/
./gradlew testDebugUnitTest
```

## Automatische Updates

Jede Änderung auf dem Standard-Branch baut per GitHub Actions (`.github/workflows/release.yml`)
eine signierte APK und veröffentlicht sie als Release `v1.0.<Laufnummer>`. Die App fragt beim Start
das neueste Release ab, lädt eine neuere Version herunter und übergibt sie dem System-Installer.
Die installierte Version steht unten am Bildschirmrand.

- Das erste Update muss man am Handy bestätigen (inkl. „Unbekannte Apps installieren“ erlauben).
  Ab Android 12 laufen weitere Updates danach ohne Rückfrage.
- Debug-Builds aktualisieren sich nicht (anderer Signaturschlüssel).

Der Workflow braucht zwei Repository-Secrets (Settings → Secrets and variables → Actions):

| Secret | Inhalt |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | Keystore (PKCS12, Alias `release`), Base64-kodiert |
| `SIGNING_PASSWORD` | Passwort für Keystore und Schlüssel |

Alle Releases müssen mit demselben Schlüssel signiert sein, sonst lehnt Android das Update ab.
