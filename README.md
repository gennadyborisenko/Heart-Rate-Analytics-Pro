# Heart Rate Analytics Pro

Native Android app (Kotlin) for live heart-rate monitoring over Bluetooth Low Energy,
workout recording, profile-based Karvonen pulse zones, lap tracking, CSV export, history
archive and Google Health Connect sync. UI follows the Google Health / Material You (M3)
style.

## Stack

| Layer | Tech |
| --- | --- |
| Language | Kotlin 1.9.22 |
| UI | Material Components 1.11 (M3), ViewBinding, MPAndroidChart 3.1.0 |
| Architecture | MVVM, Coroutines / StateFlow |
| Storage | Room 2.6.1 (`sessions`, `heart_rate_records`, `laps`) |
| SDK | compileSdk/targetSdk 36, minSdk 26, edge-to-edge insets via `BaseActivity` |
| Integrations | Health Connect `connect-client` 1.1.0-alpha06 |
| Background | Foreground service (`connectedDevice`), silent `IMPORTANCE_LOW` notification |

Project layout: `HeartRatePro/` (Gradle root, app module in `HeartRatePro/app`).

```
HeartRatePro/app/src/main/java/com/heartrateanalytics/pro/
├── data/      AppDatabase (+migrations), HrDao, entities
├── service/   BleService (scan / connect / reconnect / recording / laps / notification)
├── ui/        MainActivity, ProfileActivity, HistoryActivity, DetailActivity, ViewModels
└── util/      HrSettings, PulseZoneCalculator, HealthConnectManager, CsvExporter
```

## Appearance

* Light and dark palettes live in `values/colors.xml` and `values-night/colors.xml`; the theme
  parent is `Theme.Material3.DayNight.NoActionBar`, so every `@color/…` reference flips with the
  system setting.
* `ThemePrefs` stores System / Light / Dark and applies it through
  `AppCompatDelegate.setDefaultNightMode` in `BaseActivity` before `enableEdgeToEdge()`, so the
  window is decorated with the right palette and system-bar icons get the matching contrast.
* The choice is picked in the profile («Тема оформления»), next to the language row.
* Chart colours are read from resources (`chart_line`, `chart_grid`, `chart_text`), and the zone
  chip picks a dark or white label from the WCAG luminance of its background colour.

## Steps and cadence

* `StepTracker` prefers the hardware pedometer (`TYPE_STEP_COUNTER`, then
  `TYPE_STEP_DETECTOR`) and falls back to a hysteresis peak detector on the raw
  accelerometer when a device has neither, so cadence stays available on budget phones.
* Steps are counted only during a workout; each lap stores its own step count and
  `cadence = steps / split · 60` (spm). The session keeps the total.
* `LapAccessibilityService` is an optional, off-by-default accessibility service
  (`flagRequestFilterKeyEvents`, no window content, no event collection) that lets the same remote
  mark laps with the screen locked, where Android would otherwise hand the keys to the keyguard.
  It steps aside whenever one of our Activities is in front (`UiPresence`), so dialog and text-field
  exceptions stay in the Activity. The guide screen shows the live state and opens the system
  accessibility settings.
* Remote keys (volume/enter/camera/headset) are decided by `LapKeyPolicy`: while a workout is
  recording the Activity consumes **both** the down and the up event, so pressing the remote no
  longer changes media volume while music is playing. Keys fall through when the workout is
  stopped, the switch is off, a dialog is open or a text field has focus.
* `ACTIVITY_RECOGNITION` is requested when the workout starts. Refusing it is not fatal:
  the workout runs, laps are stored without steps, and the CSV columns stay `0`.
* Lap CSV gained `Steps` and `Cadence` columns; the detail screen shows
  «N шагов · M шаг/мин» per lap and the total in the header.

## Learned step length (calibration)

* `StrideLength` turns steps into distance: a calibration run is `known distance / steps`, and
  several runs give a distance-weighted mean plus a spread. With 3+ runs whose cadence differs by
  at least 12 spm it also fits `step = intercept + slope · cadence` (slope must be positive,
  below 0.02 m/spm, r² ≥ 0.3), otherwise it stays with the flat mean.
* Runs with fewer than 100 steps or an impossible step length (outside 0.35–2.5 m) are ignored.
* The user marks a workout as a calibration in the detail screen («Указать точное расстояние»):
  on a stadium he enters the real distance (laps × lap length), the app divides it by that
  session's steps and stores it in `step_calibrations` (Room v4).
* The profile shows the learned step length and the number of runs, with a reset action; the
  detail screen shows the distance implied by the model («≈ 3,2 км по шагам»).

## Profile and zones

* `ProfileActivity` opens automatically on first launch and from the main screen
  (`Профиль и зоны`). Fields: name, age, height, weight, resting HR, training level,
  lap length, "remote marks a lap" switch.
* Max HR is estimated from age with the Tanaka formula `208 − 0.7 · age`, or set
  manually (switch off). Resting HR is entered by the user.
* Zones are Karvonen: `RHR + %·(MaxHR − RHR)`, with the percentage steps shifted by
  the training level (beginner 45/55/65/75/85 %, medium 50/60/70/80/90 %,
  trained 55/65/75/85/93 %).
* BMI is shown in the profile; session details show an estimated energy spend
  (MET per zone × weight × time).

## Laps

* Lap length (default 400 m) is configured in the profile.
* A lap can be marked with the on-screen `Круг` button or with a BLE camera remote:
  such remotes pair as HID keyboards and send volume/enter keys, which the app turns
  into a lap while a session is recording (repeats faster than 1.2 s are ignored).
  The in-app guide `Пульт для круга` (profile → «Как подключить пульт», and the link on
  the main lap card) explains pairing, the key codes and troubleshooting, with a
  remote → phone → lap diagram.
* Each lap stores split time, elapsed time, cumulative distance and average HR. The
  session details screen lists the laps and exports the splits as
  `train_<user>_<yyyy-MM-dd>_<n>_laps.csv` (`Lap,Elapsed,Split,DistanceMeters,AvgHr`).
* Exports are named `train_<user>_<yyyy-MM-dd>_<n>.csv`, where `<user>` is the profile
  name (sanitised, `user` when empty) and `<n>` is the ordinal of that workout within
  the day (1, 2, 3 …). The shared chart image uses the same base name.

## Localization

All user-visible text lives in resources: `res/values/strings.xml` (Russian, the
default), `res/values-en/strings.xml` (English) and `res/values-zh-rCN/strings.xml`
(Simplified Chinese). Nothing is hard-coded in Kotlin —
zone names, chart labels, distances, dates, kcal and BMI go through `UiText`, which
formats with the app configuration locale (`resources.configuration.locales[0]`)
instead of the process default.

Per-app language:

* `res/xml/locales_config.xml` lists `ru`, `en` and `zh-CN`; the manifest references it
  via `android:localeConfig`.
* The picker (Profile → «Язык интерфейса» / “App language”) calls
  `AppCompatDelegate.setApplicationLocales(...)`, and
  `AppLocalesMetadataHolderService` with `autoStoreLocales=true` keeps the choice
  across restarts on Android 12 and lower (Android 13+ stores it in the system).

Adding a language = new `values-<tag>/strings.xml` with the same keys plus one
`<locale>` entry in `locales_config.xml`; Android lint flags any missing translation.

## Build

Requirements: JDK 17+, Android SDK with platform **36** and build-tools 36.0.0,
Gradle 8.13 (wrapper), AGP 8.13.2. `compileSdk`/`targetSdk` are 36 — Google Play
rejects new uploads that target less than API 36 since 31 Aug 2026.

```bash
cd HeartRatePro
./gradlew assembleDebug              # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease            # signed when keystore.properties exists
./gradlew testDebugUnitTest          # zones, Tanaka estimate, laps CSV, kcal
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
* Session auto-migrates the database to schema v2 (adds the `laps` table) without
  losing recorded workouts.
* On finish the session is uploaded to Health Connect when the write permission is
  granted (permission is requested when the workout starts).

## Publishing

Store assets and the step-by-step card text live in `store/` and
[`PUBLISH-RUSTORE.md`](PUBLISH-RUSTORE.md): 512×512 icon, 1080×1920 screenshots,
ready short/full descriptions, category, age rating and moderation notes.
Privacy policy (RU + EN) is in `docs/privacy.html` and is meant to be served with
GitHub Pages (Settings → Pages → `main` / `/docs`).

## Permissions

`BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT` (Android 12+), legacy `BLUETOOTH`/`BLUETOOTH_ADMIN`
and `ACCESS_FINE_LOCATION` (≤ Android 11), `FOREGROUND_SERVICE`,
`FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS` (optional — refusing it only
hides the foreground notification),
`health.READ_HEART_RATE` / `health.WRITE_HEART_RATE`, `ACTIVITY_RECOGNITION` (optional —
step sensors only; without it cadence is unavailable).
