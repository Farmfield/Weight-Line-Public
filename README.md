# Weight Line Public

**[Download the latest signed APK](https://github.com/Farmfield/Weight-Line-Public/releases/latest)** · [Changelog](CHANGELOG.txt)

Farmfield maintains this project independently. You’re welcome to clone, fork, modify and redistribute it under the [MIT license](LICENSE). This repository does not accept external contributions or issue submissions.

Open-source Android weight-management companion built around **Health Connect**. It is designed for intentional fat loss and long-term maintenance, not athletic performance. Nutrition goals stay fixed when exercise changes; activity adds to the deficit but never to the daily food allowance.

- **Package:** `se.farmfield.weightline.public`
- **App label:** Weight Line Public
- **Version:** 1.0.4 (versionCode 5)
- **Requires:** Android 14+ (API 34) with platform Health Connect
- **UI:** Kotlin, Jetpack Compose, Material 3
- **Storage:** Room (local Health Connect cache), DataStore (settings and scenarios), Android Keystore-encrypted report/token storage
- **Binary:** single universal release-signed sideload APK, no ABI splits. It contains no app native code; two small AndroidX helper libraries (`libandroidx.graphics.path.so`, `libdatastore_shared_counter.so`) are bundled for all four ABIs (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`) by Compose/DataStore.

Weight Line Public is the public, open-source edition of Weight Line. It is a separate app with its own package id so it can coexist with the private build, and it uses **no Google Cloud, no Google Drive, no Google Sheets API, no Google OAuth client and no Google Play services auth dependency**. Reports read the compiled health record from the local `.xlsx` workbook written by [Health Bridge Public](https://github.com/Farmfield/Health-Bridge-Public), which you choose once on the phone using Android's Storage Access Framework (read-only). The workbook is never modified by Weight Line Public.

Everything else keeps feature parity with the private 2.1.6 app: Today, Forecast, History, Settings, home-screen widget, local Health Connect cache, optional Zepp Cloud workouts and sleep (your own account), optional ChatGPT reports (your own account, experimental), dated and ongoing notes, encrypted report archive, PDF export, charts and calculations.

The only network requests are the ones you explicitly trigger: the optional Zepp Cloud sign-in/fetch and the optional ChatGPT sign-in/report flow, both using your own account. There is no analytics, no tracking and no background upload.

## Features

### Health Connect and local cache

Read-only access to nutrition, weight, body fat, lean mass, body water, bone mass, steps, distance, exercise sessions, active calories, total calories burned and basal metabolic rate. No health record is ever written or modified. Missing values stay missing and are not turned into zero; overlapping activity intervals are de-duplicated.

- **Bounded historical backfill:** long ranges are read in bounded windows, newest first, with each successful window persisted immediately. Dense activity categories use 31-day windows; other categories split adaptively (newest half first) when Health Connect reaches its per-request record limit. A failed older range preserves the recent cache and existing cached data, while successful windows complete the backfill in the same refresh. Range deletes use half-open `[start, end)` windows so boundary records are not lost.
- **Mirrored nutrition and workouts:** automatic mode matches mirrored records across different sources deterministically (time, source, record id) and one-to-one per serving/session. Repeated identical servings within one source are preserved (for example one source with two servings and another with one mirror yields two, independent of input order). Workout mirrors must share exercise type and overlap strongly (at least 75% of the longer session, with close start/end times); distinct adjacent short sessions are never merged. Preferred-source selections remain verbatim.

### Dashboard

- Today header with previous/next date navigation (tap a past date to return to today) and a single **Nutrition** card with calorie and macro rings, fixed intake goal, today's meals and the Meal Log button. Exercise is shown as deficit-only and is never added to the food allowance.
- Current weight, target, remaining weight, progress, start weight, total change, seven-day average and regression-based weekly trend, plus a 30-day weight chart, 14-day forecast card, energy balance, steps/distance/exercise/calories, and body-composition estimates.
- Read-only Meal Log listing today's meals with calories, fiber, macro rings and a shortcut to the editable food list in **Health Bridge Public** (`se.farmfield.healthbridge.public`) when installed.
- Informational warnings for old weigh-ins, incomplete data and unusually large sustained deficits.

### History and Forecast

- History periods 7/14/30/90/180/all with charts for actual and seven-day-average weight, intake and expenditure, accumulated deficit, macros, fat mass, lean mass, walking distance, exercise expenditure and an overlaid deficit/weight chart. Optional previous-forecasts overlay with accuracy summary. Forward accuracy compares only dates after the forecast creation date: the anchor/creation date is excluded so an already-known starting weight cannot bias the average error downward.
- Three independent forecast models with visible disagreement: **Historical trend** (Theil-Sen over recent weigh-ins), **Recent deficit** (complete logged days converted at 7,700 kcal/kg) and **Planned deficit** (editable planned scenario with walking capped at 150 min/day and intake 800–2,500 kcal/day). Read-only planned scenario card with Edit/Save/Cancel/Remove; three seeded presets. All three share one anchor resolution (`ForecastAnchor`) using the latest allowed weigh-in independently of the recent aggregation window, so a weigh-in older than 45 days still anchors the widget, dashboard and saved forecast snapshots consistently. Widget and saved snapshot reads use time-bounded Room queries (plus one latest-weight query) instead of loading complete history tables.
- Separate **Calibration** diagnostic and **Maintenance** mode (seven-day rolling average vs configurable range). Calibration never applies suggestions automatically.

### Widget

- Compact and expanded RemoteViews layouts switched by resizing; weight, target, calories vs goal, projected deficit, dietary/exercise split, macros, last-updated status, manual refresh button and a 14-day illustrative forecast chart.
- Automatic periodic updates are disabled (`updatePeriodMillis="0"`). Manual refresh uses a single expedited WorkManager job. Background reads require Health Connect background-read permission; otherwise the widget renders cached data and explicitly marks it as cached/background off.

### Local health file (Health Bridge Public workbook)

Weight Line Public reads the local `.xlsx` file produced by **Health Bridge Public**. Health Bridge Public keeps its own persisted file preferences; Weight Line Public does not share those preferences, so you pick the same workbook once in Weight Line Public: **Settings → Local health file → Choose file** (or **Change file**).

**Synced with Health Bridge Public 1.0.0** (commit `3565086`): Weight Line Public's reader and mapping are verified against synthetic workbooks emitted by that release's actual `XlsxWriter`/`ExportTables`/`WorkoutExport` code (56/92/35/27 column headers and Read Me notes). See `HealthBridgePublicSyncTest` (committed synthetic fixture generated by the real writer) and the optional on-device `LocalWorkbookDeviceTest`.

- The picker uses `ACTION_OPEN_DOCUMENT` with the `.xlsx` MIME type. Only **read** access is taken with `takePersistableUriPermission`; write access is never requested and the document is never opened for writing. The document URI and display name are stored in Weight Line Public's own preferences.
- The card shows the file name, last modified time, validation status (for example `Valid: Daily sheet found (… data rows, … sheets, timezone …)`) or a clear error. **Check again** forces a full re-validation; **Forget file** releases the persisted read permission and clears the selection.
- Replacement is validate-before-commit: the candidate workbook is fully parsed and validated (Daily plus present Measurements/Workouts headers and timezone consistency) before permissions or preferences change. A malformed or incompatible replacement is rejected with an error and the previous working file and permission stay selected. File selection, validation, forgetting and report generation are serialized; generation captures an immutable file selection and is blocked while a file check is in progress.
- Validation uses the same shared routine as report generation (required `Daily` date column, optional present `Measurements`/`Workouts` `local_date` columns, and timezone consistency across Daily and Workouts), so Settings cannot display a workbook as valid that generation would reject or show a different timezone. A small metadata/validation cache avoids re-reading the entire workbook on every app resume; report generation always reads the file afresh and **Check again** always re-validates.
- Workbook sheets (Health Bridge Public layout, in order):

  | Sheet | Columns | Used by Weight Line Public reports |
  | --- | --- | --- |
  | `Daily` | 56 | **Required.** Daily totals, sleep, heart rate, HRV, SpO2, blood pressure, weight/body composition, nutrition, workouts, `source_apps`, `timezone`, `last_synced_at`. |
  | `Weekly` | 92 | Ignored by reports. |
  | `Measurements` | 35 | Used when present: individual records (`type` = `nutrition`, `sleep`, `blood_pressure`, etc.) for food names, sleep timing and blood-pressure context. |
  | `Workouts` | 27 | Used when present: exercise sessions with activity, elapsed minutes, distance/energy subtotals, heart-rate sample summary and status columns. |
  | `Read Me` | 3 | Ignored by reports. |

- The public workbook contains **no `Lab Results` or `Lab Context` tabs and no shared Google Drive notes**. Report summaries mark labs, lab context and shared cloud notes explicitly as **unavailable**; they are never invented. Local dated and ongoing report notes still apply as in the private app.
- Dates in the workbook are calendar dates in the timezone captured by Health Bridge Public on first sync (`timezone` column on `Daily`/`Workouts`). Weight Line Public resolves the zone from that column (falling back to the device zone if no timezone cell exists), freezes one report window using `LocalDate.now(zone)`, excludes today (end exclusive), prefetches the previous comparison period, and reuses the same window for row filtering, snapshot building and Zepp enrichment.
- If a file is chosen but is missing, unreadable, its permission was revoked, it is corrupt/truncated or invalid (for example no `Daily` sheet or no `date` column), **report generation stops with a clear error** and does not silently fall back. If no file is chosen, reports use the local Health Connect cache fallback and state that sleep, vitals, labs, lab context and shared notes are unavailable.

#### Internal XLSX reader

The reader is pure Kotlin/Java with no Apache POI or third-party dependency: ZIP central-directory parsing plus standard SAX OOXML parsing of `xl/workbook.xml`, its relationships, optional `xl/sharedStrings.xml` and worksheet XML. Only workbook metadata, shared strings and the requested worksheets are decompressed; unused sheets (such as Weekly, Read Me or other worksheets) are never loaded into memory. Each extracted part is verified against its declared uncompressed size and CRC-32. It supports inline strings (`inlineStr`), shared strings (including rich-text runs and ignoring phonetic runs), numbers, booleans, error/formula values, XML entities, sparse rows and cells and empty cells. Zip64/multi-disk archives, corrupt compressed data and missing/truncated parts fail clearly. Limits are 32 MB file, 256 archive parts, 16 MB per part, 64 MB total uncompressed, 100,000 rows and 128 columns, enforced from the central directory before decompression plus bounded extraction.

### Report

The Report tab adds an optional analytical report without changing the local-first health pages.

- Equal-width period chips: **1v / 2v / 1m / 3m / 6m / All**. Only completed calendar days are included; today is excluded until complete.
- **Generate health report** and **Generate weight report** prepare a date-filtered snapshot from the chosen local health file (or the local Health Connect cache when no file is chosen) and send it to ChatGPT for interpretation. The prepared-source note is included in the snapshot. A chosen-but-failed local file read stops generation with the error instead of silently producing a partial report; no file selected uses the local Health Connect fallback with the "sleep/vitals/labs/lab context/shared notes unavailable" notice. Generation requires at least one usable in-period observation after local and Zepp evidence are assembled; supported observations exclude date/metadata-only Daily rows, coverage counters, unsupported Measurements types and empty workout rows while preserving measured zeros and nutrition-only observations. Zepp-only workouts or sleep can still produce a report. Unreadable stored notes stop generation instead of silently omitting corrections.
- **Unified report window contract:** daily observations, Measurements context, notes, Zepp workouts and Zepp sleep all use the same `[start, endExclusive)` completed-day window. For `All`, the start is resolved from Daily, Workouts, Measurements, Zepp workouts and Zepp sleep before notes and sleep reconciliation are filtered. If no local or workout start date exists at all, Zepp sleep uses the documented 90-day fallback and the report includes an explicit All-history sleep coverage warning.
- **Local fallback scoping:** date-only/empty rows are not evidence; partial-energy days are reported separately as recorded subtotals and are excluded from the complete-day paired energy balance; basal metabolic rate is included only when its latest record falls inside the selected completed-day window; source-app counts are limited to apps observed in the selected completed days (nutrition sources are not part of daily aggregates). Report notes are dated completed-day context; a quick note is explicitly labelled as today's current context.
- The general health report covers the selected period as a whole (overview, patterns and trends, cardio and training, follow-up) and treats intentional dieting as expected context. The weight report focuses on weight-loss progress, nutrition, training, energy deficit and body composition with a shorter cardio subsection. The verdict-first, constructive tone and report structure match private 2.1.6.
- Sleep is attributed to wake date; records under 180 minutes are treated as naps or incomplete captures and excluded from nightly sleep and stage averages (still listed in Measurements context). When Zepp Cloud is connected, nightly sleep is fetched for the report period and replaces only a missing or partial night for the same wake date; a complete workbook night stays authoritative, and Zepp sleep is never added to workbook totals. Sleep fetch outcomes are explicit (success, empty result, authentication failure, network failure, parse failure): failures add a coverage warning to the report instead of being silently treated as missing data, and coroutine cancellation is preserved.
- The saved report uses the Weight Line chart set: weight plus 7-day mean, intake plus total burn, daily steps and exercise bars, body-composition lines and (for health reports) sleep, resting HR, HRV, SpO2 and blood pressure with true gaps for missing readings. Charts are drawn from saved series and survive restart.
- **Share PDF** and **Save PDF** export the full report text and charts. Sharing uses a unique cache PDF file (never text-only); saving uses Android's document picker. Old share files are cleaned up after a week.
- Optional **Zepp Cloud** connection in Settings enriches both report kinds with workout heart rate, speed, distance and derived gradient. Downloads happen only when generating a report. See below.
- Report notes are stored in Android Keystore-encrypted storage on their own page. Loading, decrypting, saving and deleting notes (and ChatGPT/Zepp session storage) run on an IO dispatcher rather than the main thread. Ordinary dated notes are included only when their date falls inside the completed-day report window `[start, endExclusive)` (a note dated on the exclusive end date is current-day context, not a completed-day observation); ongoing notes are sent with every report. The quick note is sent as explicitly labelled current context. Notes can be added, edited and deleted individually; unreadable note storage blocks generation and new writes instead of being replaced. They are passed as untrusted context with their dates attached.
- A quick-note field above the generate buttons is saved with today's date automatically when generating a report; a failed save keeps the draft and does not start generation.
- Every generated report is saved in an encrypted local archive. The index holds only display metadata; bodies, prepared evidence and chart series stay in Keystore-encrypted files. Corrupt/missing indexes are rebuilt from encrypted files, and orphaned entries are dropped. Long-press selection with Select all and confirmed deletion runs off the UI thread, removes files first and reports partial failures.

### Optional Zepp Cloud (own account)

- Optional connection in Settings uses your own Zepp account email/password/country. The password is used only for the login request and never stored; the session token is encrypted with Android Keystore AES-GCM under Weight Line Public's own preference/alias names. Logging out clears the token.
- Fetching runs only when generating a report, for the selected completed-day period and an equal preceding comparison period. History is paged and de-duplicated; incomplete workouts are excluded; a cap of 1,000 workouts protects memory and request volume. Raw GPS coordinates and credentials never enter report evidence.
- Each workout is decoded and analyzed before downloading the next: HR and speed means use independent clocks and time weights without bridging gaps over five seconds; distance/elevation come from centimetres; minute bins estimate gradient with coverage checks; comparable-effort bands require stable pace and >=80% HR/speed coverage; cardiac drift is reported only for 15+ continuous minutes of flat, stable effort with sufficient coverage and <=10% speed variation. Sparse coverage, missing gradient and failed detail downloads are labelled. This integration is unofficial and may stop working or require reauthentication if Zepp changes its service.
- Zepp sleep parse ignores naps/partial captures (under 180 minutes), uses recorded awake time and never treats an unknown awake duration as asleep.

### Optional ChatGPT reports (own account, experimental)

- Connect your own ChatGPT account in Settings through an experimental sign-in flow using a loopback redirect on `127.0.0.1` with an ephemeral port. Credentials/tokens are encrypted with Android Keystore; only the session token/registration data is stored. Sign-in is experimental and OpenAI may change it.
- Only the prepared health snapshot, the selected local health record/workbook summary and your local notes are sent to OpenAI when you tap Generate (or Test). The local health file itself and raw Zepp data are never uploaded. No background requests or scheduled reports occur.
- This is not affiliated with or endorsed by OpenAI.

### Settings

All defaults are editable: age, height, sex, fallback current weight, target weight, baseline expenditure, intake target, preferred deficit range, macro targets, exercise correction factor, operating mode, maintenance range, theme, preferred data sources, widget add/background status, local health file, ChatGPT and Zepp connections, history reload and progress-start reset.

## Install from GitHub Releases

1. Open the [Releases](../../releases) page and download `weight-line-public-<version>.apk` from the latest release.
2. Allow installation from unknown sources for your browser/file manager if Android asks.
3. Open the APK to install. The package id `se.farmfield.weightline.public` is separate from the private `se.farmfield.weightline` build, so both can coexist; the public app does not touch the private app's database or settings.
4. On first launch grant Health Connect read access, then optionally choose your Health Bridge Public `.xlsx` in **Settings → Local health file**.

**Release signing:** from 1.0.3 onward, GitHub Actions builds the signed release variant (`:app:assembleRelease`) and attaches that APK plus its SHA-256 checksum. The release keystore is stored outside this repository (in GitHub Actions secrets `WEIGHTLINE_RELEASE_KEYSTORE_BASE64`, `WEIGHTLINE_RELEASE_STORE_PASSWORD` and `WEIGHTLINE_RELEASE_KEY_PASSWORD`; alias `weightline`). CI verifies the APK signer certificate against the permanent SHA-256 fingerprint `972760e983da66ac1a2d8478f4a1338c713f10ad4c9444c33990340b502ad5e5` before publishing, so later releases install over earlier release-signed copies and keep local encrypted reports, notes, cache and settings.

Releases 1.0.0 and 1.0.1 were debug-signed by per-runner CI keystores; **installing 1.0.3 or newer over a 1.0.0/1.0.1 installation requires a one-time uninstall of the old public app** because the signing certificate changed. After that, permanent-key upgrades are supported. For local signed release builds, place a git-ignored `keystore.properties` at the repository root (or set `WEIGHTLINE_RELEASE_STORE_FILE`, `WEIGHTLINE_RELEASE_STORE_PASSWORD`, `WEIGHTLINE_RELEASE_KEY_ALIAS`, `WEIGHTLINE_RELEASE_KEY_PASSWORD`) and run `.\gradlew.bat :app:assembleRelease`; verify with `pwsh -File tools/verify-apk.ps1 -Apk app/build/outputs/apk/release/app-release.apk -ExpectedSignerSha256 <digest>`. No signing key is stored in this repository. The APK is suitable for sideloading, not for Play Store submission.

## Build from source

Requirements: JDK 17, Android SDK platform 35 and build-tools 35. Gradle wrapper 8.10.2 is included.

```powershell
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:assembleDebugAndroidTest
```

On macOS/Linux:

```bash
chmod +x gradlew
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Verify package, label, version, universal ABI coverage and signature with:

```powershell
pwsh -File tools/verify-apk.ps1
```

The script checks package `se.farmfield.weightline.public`, label `Weight Line Public`, version from `app/build.gradle.kts`, minSdk 34 / targetSdk 35, required APK entries, signature with `apksigner`, and that any native libraries are limited to the expected AndroidX helper libraries with all four ABIs present (single universal APK, no ABI splits).

Android SDK location is taken from `ANDROID_SDK_ROOT` / `ANDROID_HOME` or a local (git-ignored) `local.properties` with `sdk.dir=...`.

## Privacy and data handling

- **No backend, no analytics, no ads, no tracking, no background uploads.**
- **Local health file:** accessed only through the document URI you chose with Android's Storage Access Framework, using a persisted read-only permission. Weight Line Public never opens it for writing or modifies it. Uninstalling the app removes its local preferences/databases; the workbook remains where you saved it. Health Bridge Public's own preferences are not accessed or shared.
- **Health Connect:** read-only for the categories you grant. Local cache, scenarios, settings, reports and notes stay on the device; report files/notes/tokens are encrypted with Android Keystore AES-GCM. Weight Line Public never creates or modifies health records.
- **Zepp Cloud (optional):** talks only to Zepp's HTTPS endpoints using the credentials you enter. The password is never stored; the session token is encrypted with Android Keystore. Logging out clears it. Unofficial integration.
- **ChatGPT (optional):** talks only to OpenAI endpoints using your own account; tokens are encrypted with Android Keystore. The prepared snapshot and local notes are sent only when you generate/test; no health page uploads anything. Not affiliated with OpenAI.
- **Internet permission:** used only by optional Zepp Cloud and ChatGPT requests. Health Connect, dashboard, history, forecast, widget, local health file reading, charts, archive and PDF export work without internet.
- **No Google Drive/Sheets/Google Cloud:** no Google account, OAuth client, Drive/Sheets API or Google Play services auth library is used or included. `com.google.android.apps.healthdata` package visibility/queries are only for platform Health Connect.

## Requirements and compatibility

- Android 14 (API 34) or newer with Health Connect available. The app uses platform `android.health.connect` APIs (compile/target SDK 35), so older Android versions are not supported.
- Kotlin/Jetpack Compose app using native Android views for the widget; no NDK and no app native code. The released APK is universal (single APK with all four ABIs for the two AndroidX helper libraries listed above; no ABI splits).
- No Google Drive/Sheets/Google Cloud integration and no Play services auth dependency. Platform Health Connect is the only health data source besides the user-chosen local workbook.
- The local Health Bridge Public workbook must use the public edition's sheet layout (`Daily`, `Weekly`, `Measurements`, `Workouts`, `Read Me`). Workbooks from other sources with a compatible `Daily`/`Measurements`/`Workouts` header layout also work, while `Weekly` and `Read Me` are ignored.

## Repository layout

```
app/src/main/java/se/farmfield/weightline/
  data/                  Health Connect repository, settings, Room entities/DAOs, scenarios
  domain/                Pure energy, trend, aggregation, prediction, calibration and accuracy logic
  health/                Health Connect permissions, read-only reader, permissions rationale
  report/                Local workbook reader/mapper, report snapshot, prompt, ChatGPT client,
                         encrypted archive, PDF exporter, Zepp session store
  ui/                    Compose theme, components, screens and ViewModels
  widget/                RemoteViews renderer, bitmap charts, widget updater/provider
app/src/test/java/...     JUnit tests incl. XLSX reader, workbook mapping, evidence guard,
                         report notes, calculation engines and Zepp parsing/analysis
app/src/androidTest/...   Instrumented tests for encrypted report archive, PDF export and
                         Zepp session store (compile with :app:assembleDebugAndroidTest)
app/schemas/             Room database schemas (versions 1 and 2)
tools/verify-apk.ps1     APK identity/label/version/universal/signature verification
.github/workflows/       CI and tagged release workflows
```

## Testing

`.\gradlew.bat :app:testDebugUnitTest` runs JUnit tests covering the local XLSX reader (sheet lookup through workbook relationships, inline and shared strings, rich-text runs, numbers, booleans, XML entities, sparse/empty cells, corrupt/truncated/incomplete archives, corrupt compressed entry CRC/size checks and size limits), Health Bridge Public workbook-to-snapshot mapping (Daily/Measurements/Workouts semantics, shared validation of headers/timezones, timezone resolution, frozen completed-day cutoff, today excluded, labs/lab context/shared notes explicitly unavailable), observation-based report evidence (date/metadata-only and unsupported rows rejected, measured zeros and nutrition-only accepted, Zepp-only guard), bounded history range splitting and recent-first persistence, forecast accuracy excluding the anchor date, shared forecast anchor resolution, deterministic one-to-one nutrition/session deduplication (repeated servings preserved, adjacent short sessions kept), report window/resource scoping/BMR/partial-energy balance, note window boundaries, a fixture generated by the actual Health Bridge Public 1.0.0 writer/tables (`HealthBridgePublicSyncTest`), local-file bounded reading/error messages, report prompt separation of untrusted notes, encrypted report archive and PDF export, health calculation engines and Zepp decoding/analysis/sleep outcome classification. Instrumented tests include `LocalWorkbookDeviceTest` (reads the SAF-selected workbook through the real ContentResolver, prepares the report snapshot/prompt, verifies unavailability/evidence rules, invalid replacement retains the previous selection, saves/loads an encrypted report and PDF, and saves/deletes encrypted notes asynchronously; skipped when no local file is selected) and `RecentHealthDataDeviceTest` (bounded Room queries, overlapping activity boundary, old-weight forecast anchor and saved snapshot capture). `ZeppLiveFixtureTest` is environment-gated via `ZEPP_FIXTURE_DIR` and no private fixtures are committed.

CI (`.github/workflows/ci.yml`) runs unit tests, assembles the debug APK, verifies it with `tools/verify-apk.ps1` and uploads the artifact. Tagging `v*` runs `.github/workflows/release.yml`, which builds, verifies, stages `weight-line-public-<version>.apk` with its `.sha256` and attaches both to the GitHub Release.

## Credits and design

- UI follows the **Android Design Scheme** dark card visual language: near-black surfaces, large calorie and macro rings, orange app identity accents and teal/orange/purple/blue data colours. Dark is the default; a light theme and system theme remain available in Settings.
- Companion local workbook producer: **Health Bridge Public** (`Farmfield/Health-Bridge-Public`), whose `docs/health-export.md` documents the workbook layout and metric semantics.
- Zepp protocol research reference: [amazfit-mcp](https://github.com/fjuliofontes/amazfit-mcp). The native parser and analysis use synthetic fixtures in tests; never commit credentials, raw health responses or GPS data.
- Health Connect, Zepp, Amazfit and OpenAI are trademarks of their respective owners. This project is not affiliated with or endorsed by them. Zepp Cloud and ChatGPT integrations are unofficial and may change.
- Created by Farmfield-VFX.

## Known limitations

- **7,700 kcal/kg is a simplification.** Water, glycogen, gut content, adherence, changing expenditure and body-composition changes make real weight trajectories noisier than the forecast. The uncertainty band is illustrative, not statistical confidence.
- **Body composition is not a deficit input.** Bioimpedance readings vary with hydration, glycogen and measurement conditions; they are shown for long-term context but do not override the weight trend or energy-balance forecasts.
- **Calibration is confounded.** Food logging error, baseline error and activity error cannot be separated from weight data. Calibration suggestions are for manual consideration only and are never applied automatically.
- **Backfill limits.** Weight/body/nutrition history is requested up to about three years where Health Connect permits it; activity backfill is limited to about 400 days to keep manual refresh practical. A refresh with category errors is marked as a partial failure. `All` history shows what is cached, not necessarily everything Health Connect ever stored.
- **Health Connect source behaviour varies.** Some watches and phones write duplicate or overlapping steps/calories; Auto mode chooses one source per metric and de-duplicates overlapping intervals, but source selection may still be worth checking in Settings.
- **Background widget refresh depends on a special permission.** If denied, the widget shows cached data with an explicit marker. Open the app and refresh, or enable background access in Health Connect settings.
- **No automatic push from Health Bridge.** Weight Line Public reads nutrition records Health Bridge writes to Health Connect, but does not receive a push event. Tap refresh in Weight Line Public or on the widget after a Health Bridge sync.
- **Sparse weigh-ins.** About 2–4 weigh-ins per week still create uncertainty. The 14-day trend needs at least four points over five days to be usable and is labelled preliminary until coverage improves.
- **Activity estimates.** When no active-calorie record exists but steps/distance do, movement calories are estimated (0.5 kcal/kg/km) and labelled as estimated.
- **The local health file is user-managed.** Weight Line Public never writes or repairs the workbook. If Health Bridge Public replaces the file through a provider that changes its document URI or loses the persisted permission, choose the file again in Settings. A validation error or read failure stops report generation with a clear message; the local Health Connect fallback is used only when no file is chosen.
- **Labs, lab context and shared cloud notes are unavailable** in the public Health Bridge workbook and are explicitly marked unavailable rather than invented. Local dated/ongoing notes are included as before.
- **ChatGPT sign-in is experimental.** It uses an experimental loopback flow that can break if OpenAI changes its endpoints. Report generation requires a signed-in session, and a failed request leaves the previous saved report intact.
- **No medical claims.** Targets are user-configurable, not medical recommendations. Generated reports are interpretations of logged data, not diagnoses.
- **Upgrade signing / one-time migration.** Releases from 1.0.3 onward share a permanent release signing certificate stored outside the repository as CI secrets; release-signed upgrades retain app data. Releases 1.0.0/1.0.1 were debug-signed, so installing 1.0.3+ over either requires uninstalling the old public app once (private apps are separate packages and unaffected).

## License

MIT — see [LICENSE](LICENSE).
