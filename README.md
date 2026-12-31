# Open Guitar Tuner

Android-Gitarrenstimmgerät im Aquarell-Look. Vollbild, nur Hochformat.

- **Obere Leiste:** Tuning (antippen zum Wechseln) und Kammerton in Hertz (antippen zum Ändern, 415–466 Hz).
- **Streifen:** rot – gelb – grün – gelb – rot. Der Balken zeigt, wie weit die angeschlagene Saite
  vom Zielton entfernt ist (oben = zu hoch, unten = zu tief, ±50 Cent). Im grünen Bereich steht die gemessene Frequenz.
- **Saitenreihe:** die Saite, die dem gemessenen Ton am nächsten liegt, wird hervorgehoben.

Die Tonhöhe wird mit dem YIN-Algorithmus aus dem Mikrofonsignal bestimmt; die App braucht dafür
die Mikrofon-Berechtigung. Mindestversion: Android 9.

## Bauen

```
./gradlew assembleDebug        # APK unter app/build/outputs/apk/debug/
./gradlew testDebugUnitTest
```
