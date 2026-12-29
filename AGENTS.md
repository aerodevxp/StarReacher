# AGENTS.md

Guidance for AI coding agents working in this repository.

## Project

**Star Reacher** (`com.starreacher.app`) is a single-module Android workout-tracking app.

- **Language / UI**: Kotlin + Jetpack Compose (Material 3), AndroidX ViewModel, coroutines/Flow.
- **Serialization**: `kotlinx.serialization.json` via the shared `AppJson` instance.
- **Min SDK 26**, compile/target SDK 36, JVM 17.
- **Build**: Gradle 8.14.3, AGP 8.13.2, Kotlin 2.2.21.

## Build and test

Requires JDK 17+ (21 recommended) and an Android SDK with platform 36 and build-tools 36.
`ANDROID_HOME` (or `sdk.dir` in `local.properties`) must point at the SDK.

```bash
./gradlew :app:testDebugUnitTest      # unit tests
./gradlew :app:assembleDebug          # debug APK -> app/build/outputs/apk/debug/app-debug.apk
```

There is no lint/format task configured; match the surrounding style.

**Releasing**: `scripts/release.sh [version]` bumps `versionName`/`versionCode` in
`app/build.gradle.kts`, runs the unit tests, commits, tags `v<version>` and pushes.
`.github/workflows/release.yml` then builds the APK and publishes the GitHub release that
`update/Updater.kt` reads. CI signs with the committed `keystore/debug.keystore` so
updates install over existing installs; an optional `DEBUG_KEYSTORE_BASE64` secret
overrides it.

## Architecture

Source root: `app/src/main/java/com/starreacher/app/`

- `StarReacherApplication.kt` — owns the single `AppRepository` and injects it into the `ViewModel`.
- `ui/StarReacherViewModel.kt` — `AndroidViewModel` exposing `StateFlow`s for programs, settings,
  sync, session, history, photos, chat, and busy/error flags. Screens are plain Compose functions
  that collect these flows.
- `ui/StarReacherApp.kt`, `ui/WorkoutScreens.kt`, `ui/ProgressScreens.kt` — navigation + screens.
  `Starfield.kt` and `Theme.kt` cover visuals, `StarWidgets.kt` holds the shared `StarCard`,
  `StarTopBar` and `StarBottomBar` (the bottom bar is the Workouts / Cardio / Nutrition / Profile
  tab strip). There is no Navigation library; the current screen is a `sealed interface Screen`
  held in the ViewModel.
- `data/AppRepository.kt` — single entry point for the UI and the AI agent. Implements `AgentHost`;
  owns stores and exposes suspend helpers.
- `data/WorkoutStore.kt` — filesystem persistence (see below). Use this for all file I/O.
- `data/*` — serializable models (`Models.kt`, `SessionModels.kt`, `History.kt`, `Profile.kt`,
  `AppSettings.kt`), plus pure helpers (`RestTimes.kt`, `ProgressDigest.kt`, `HistoryCalc`,
  `PhotoProcessing.kt`, `Cardio.kt`, `Health.kt`, `TrackMath.kt`, `ProgramEdit.kt`, `WeighIn.kt`,
  `Diet.kt`).
- `ai/` — OpenAI-compatible client and agents: `AiClient`/`OpenAiClient`, `AiModels`,
  `WorkoutAgent` (tool-calling; the model can edit/create programs and import markdown through
  `AgentHost`), `CoachAdvisor` (post-session notes), `ProgramPlanner` (new program iterations from
  history + profile + photos), `ModelCatalog` (`GET /models` for the Settings model picker).
- `importer/MarkdownImporter.kt` — converts pasted markdown notes into programs.
- `update/Updater.kt` — GitHub release check (`/releases`) with an Atom-feed fallback
  (`/releases.atom`, used when the unauthenticated API hits its 60/hour 403), plus APK download
  and install via `FileProvider`.
- `nutrition/OpenFoodFacts.kt` — barcode lookup (`/api/v2/product/<code>.json`) and name
  search against OpenFoodFacts; free, no API key. Search queries Search-a-licious
  (`search.openfoodfacts.org/search`, a wide 40-hit page) and ranks locally with `rankByQuery`
  so food-name matches come before brand/contributor hits; `/cgi/search.pl` is the fallback when
  that returns nothing. Per-100 g values are scaled to the product's serving size when it names
  one. Parsing is pure (`parseProduct`/`parseSearch`, which accepts both `hits` and `products`
  arrays) and covered by `OpenFoodFactsTest`; `lookup`/`search` do the OkHttp calls.
- `sync/` — `RemoteStorage` interface (`FtpRemoteStorage`, `SmbRemoteStorage`) and `SyncEngine`.
- `location/` — `LocationTracker` streams platform location fixes for GPS cardio distance;
  `RunService` holds a silent foreground notification so a GPS run survives the screen going off.
  `data/Cardio.kt` also holds `TrackPoint`/`RouteMath`, the pure route append (deduped, capped) and
  projection used by the in-app route map.
- `notify/` — rest-timer, check-up, weigh-in and gym-day notifications. `CheckupScheduler` and
  `HabitScheduler` arm inexact `AlarmManager` alarms; `CheckupAlarmReceiver` and `HabitReceiver`
  post them and re-arm after reboot/app update. The check-up reminder is a persistent nudge: once
  overdue, `CheckupNotifier` posts an ongoing notification that `CheckupScheduler` re-posts every
  30 minutes (and via the `ACTION_SWIPED` delete intent when swiped away) until the user logs a
  check-up, gives a reason (a `CheckupDeferral`), snoozes it (`checkupSnoozeUntil`, treated as
  handled until it expires), or the day ends. The first post of the day alerts; re-posts are
  silent (`setSilent`). `CheckupCadence` holds the day-key rules (`activeNudgeDay`, `overdue`,
  `nextMorning`, `eveningSnoozeUntil`). The rest notification ticks itself via a chronometer
  (`RestNotifier.updateRest`), so the ViewModel only reposts it on content changes or every 10 s.
  The food-log reminder is a single evening alarm (`DietScheduler`/`DietAlarmReceiver`/
  `DietNotifier`) that `DietReminder.shouldFire` gates on the `DayLog` for today and
  `dietLastNotifiedDay`; it stays silent once the day is marked logged and re-arms for tomorrow.
- `widget/` — `StarWidgetProvider` draws the home-screen widget with `RemoteViews` (calories,
  latest weigh-in, next gym reminder).

## Persistence and sync

Everything lives under `filesDir/starreacher/` so each file can sync independently:

- `workouts/<id>.json`, `history/<id>.json`, `photos/<id>.jpg` + `photos/<id>.json`,
  `cardio/<id>.json`, `checkups/<id>.json`, `deferrals/<id>.json`, `weighins/<id>.json`,
  `foods/<id>.json`, `diary/<id>.json`, `daylogs/<dayKey>.json` (the id is the day key
  `2026-12-29`, one `DayLog` per day holding the `logged` flag that gates the timeline)
- `settings.json`, `sync_state.json`, `active_session.json`, `active_cardio.json`

Rules to preserve when editing data code:

- The **device is the primary store**; the remote is a backup. A deletion on the device is
  propagated to the remote when the remote copy still matches the hash recorded in
  `sync_state.json` (or the hash captured in the `pendingDeletes` tombstone); if the remote copy
  was edited since, it wins and is downloaded instead. Tombstones expire after 45 days and are
  written by `WorkoutStore.recordPendingDeletes` on every repo delete.
- `SyncEngine` writes one zip per ISO week to `backups/starreacher-<year>-W<week>.zip` before any
  upload or remote delete, and prunes everything but the newest 3. `RemoteStorage.delete` returns
  false when a backend cannot delete, which surfaces as a sync error rather than silent data loss.
- Secrets (`AppSettings.password`, `aiApiKey`) are **never uploaded**: `syncedCopy()` blanks them and
  `SyncEngine` merges them back on import. Never introduce new fields that leak credentials into
  synced files.
- Writes go through `WorkoutStore` (mutex + `Dispatchers.IO` + atomic write helper). Don't add
  ad-hoc file I/O in UI code.
- `SyncEngine` compares local hash, remote hash, and the last-synced hash in `sync_state.json` to
  decide upload/download/conflict (newer modification time wins).

## AI integration

- Calls go through the `AiClient` interface so tests can fake it; `OpenAiClient` uses OkHttp. The
  endpoint is any OpenAI-compatible chat API (default: Venice.ai).
- `WorkoutAgent` enforces a `maxToolRounds` cap and routes all mutations through `AgentHost`.
  Keep the agent data-driven and defensive: model JSON replies are parsed defensively (fenced or
  bare objects) and replies with no usable sets must be rejected.
- Prompts forbid inventing numbers and estimating body-fat/medical claims from photos.

## Testing

- Plain JUnit 4 tests in `app/src/test/java/com/starreacher/app/`. No Robolectric or instrumented
  tests; `unitTests.isReturnDefaultValues = true` lets android-stub types behave as no-ops.
- Async tests use `kotlinx-coroutines-test` (`runTest`).
- Storage tests create a temp `WorkoutStore` (`Files.createTempDirectory(...)`). Sync tests use an
  in-memory `RemoteStorage` (`FakeRemote` in `SyncEngineTest.kt`).
- `app/src/test/resources/fixtures/` holds markdown samples for `MarkdownImporterTest`.

Run `./gradlew :app:testDebugUnitTest` after any change to data, sync, import, or AI code.

## Conventions

- Kotlin official style; 4-space indent, trailing commas are common.
- UI state is exposed as immutable `StateFlow`; mutating code stays in the ViewModel/Repository,
  not in composables.
- Panels use `StarCard`, not Material `Card`, and screens use `StarTopBar` so the starfield shows
  through; all surface containers are set to navy in `Theme.kt` so Material defaults never fall
  back to purple-grey.
- Prefer pure helper objects (`RestTimes`, `ProgressDigest`, `HistoryCalc`) for logic that can be
  unit-tested without Android.
- Do **not** commit `local.properties`, build output, signing keys, or `.env`-style files; they are
  covered by `.gitignore`.
