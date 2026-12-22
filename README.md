# Heart Rate Analytics Pro

Native Android app (Kotlin) for live heart-rate monitoring over Bluetooth Low Energy,
workout recording, Karvonen pulse-zone analytics, CSV export, history archive and
Google Health Connect sync. UI follows the Google Health / Material You (M3) style.

## Stack

| Layer | Tech |
| --- | --- |
| Language | Kotlin 1.9.22 |
| UI | Material Components 1.11 (M3), ViewBinding, MPAndroidChart 3.1.0 |
| Architecture | MVVM, Coroutines / StateFlow |
| Storage | Room 2.6.1 (`sessions`, `heart_rate_records`) |
| Integrations | Health Connect `connect-client` 1.1.0-alpha06 |
| Background | Foreground service (`connectedDevice`), silent `IMPORTANCE_LOW` notification |

Project layout: `HeartRatePro/` (Gradle root, app module in `HeartRatePro/app`).

```
HeartRatePro/app/src/main/java/com/heartrateanalytics/pro/
├── data/      AppDatabase, HrDao, entities
├── service/   BleService (scan / connect / reconnect / recording / notification)
├── ui/        MainActivity, HistoryActivity, DetailActivity, ViewModels, adapters, chart
└── util/      HealthConnectManager, PulseZoneCalculator, CsvExporter, HrSettings
```

## Build

Requirements: JDK 17+, Android SDK with platform 34 and build-tools 34.0.0.

```bash
cd HeartRatePro
./gradlew assembleDebug              # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease            # signed when keystore.properties exists
./gradlew testDebugUnitTest          # unit tests (Karvonen zones)
```

`local.properties` must point to the local SDK (`sdk.dir=...`); it is not tracked.

## Release signing

Create `HeartRatePro/keystore.properties` (ignored by git):

```properties
storeFile=../keystore/hrpro-release.jks
storePassword=...
keyAlias=hrpro
keyPassword=...
```

Without this file the release build falls back to the debug key so any clone can
assemble an installable APK.

## Behaviour notes

* Scanner filters by the standard Heart Rate service UUID `0000180d-…` and lists every
  discovered sensor; 10-second scan window, automatic reconnect with 5 s backoff.
* Recording writes raw samples (`Timestamp, HeartRate, Zone`) into Room per `sessionId`
  and exports `exports/hr_session_<id>.csv` on finish.
* Zones use Karvonen: `RHR + %·(MaxHR − RHR)`, defaults MaxHR 188 / RHR 60, editable
  in the app.
* On finish the session is uploaded to Health Connect when the write permission is
  granted (permission is requested when the workout starts).

## Permissions

`BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT` (Android 12+), legacy `BLUETOOTH`/`BLUETOOTH_ADMIN`
and `ACCESS_FINE_LOCATION` (≤ Android 11), `FOREGROUND_SERVICE`,
`FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS`,
`health.READ_HEART_RATE` / `health.WRITE_HEART_RATE`.
