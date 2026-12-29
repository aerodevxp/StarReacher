# Star Reacher

*Reach for the stars — an Android workout app for tracking ambitious, progressive training.*

An Android workout app with:

- **Workout programs** stored on-device as JSON (`filesDir/starreacher/workouts/<id>.json`).
- **Markdown import** for hand-written workout notes (per-set checklists and one-line-per-exercise lists).
- **Backup sync over FTP(S) or SMB/SMB2/3** — the device is the primary store and the remote acts as a backup. Settings are synced too (without secrets). If the remote copy of a file is newer, it is imported to the device. Deleting a program, session or photo deletes the remote copy too, unless that remote copy was edited since the last sync (then the edited one wins and is pulled back down). Deletions are remembered in `sync_state.json` until they actually reach the server, so a listing that misses a folder can never resurrect a deleted file. Up to 3 weekly `backups/starreacher-<year>-W<week>.zip` archives are kept on the remote.
- **AI coach** over any OpenAI-compatible chat API (default: Venice.ai), able to edit the selected program, create new programs, and import markdown. Settings loads the endpoint's model list (`GET /models`) the first time it opens (and *Fetch models* refreshes it) so you can pick a model instead of typing its name.

## Build

Requirements: JDK 17+ (21 recommended), Android SDK with platform 36 and build-tools 36.

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

The debug APK lands in `app/build/outputs/apk/debug/app-debug.apk`.
`ANDROID_HOME` (or `sdk.dir` in `local.properties`) must point at an Android SDK.

## Workout mode

Tap **Start** on any day in a program to run a guided session:

- **Set → rest → set**, one set at a time. When a set is marked done the rest timer starts, then the
  next set is selected automatically. Moving to a new exercise adds the "transition extra" rest
  (default 60s on top of that exercise's own rest) so you have time to change equipment.
- Rest durations come from each exercise's `Rest` field (`2-3 min` → 150s, `60-90 sec` → 75s, ranges
  use the midpoint). Exercises without a parseable rest fall back to the default rest in Settings.
- The timer is stored as `(remaining, startedAt)` and derived from the wall clock, so pausing,
  `+30s`, and killing the app mid-rest all resume with no drift. A short vibration fires when rest
  ends.
- **Rest notification** - an ongoing "Rest" notification shows a self-ticking countdown (a
  chronometer, so it keeps counting with the screen off without the app refreshing it every
  second), the progress bar and what is up next. It is silent by design: the end-of-rest alert is
  the sound/vibration the app plays itself.
- Controls: **Add set**, **Undo set**, **Skip exercise**, **Finish workout**, **Discard workout**.
  Finishing early keeps the completed sets and records anything left as skipped.
- The screen stays awake for the duration of the session.

Extras that come with it:

- **Persisted session** (`active_session.json`): if Android kills the app mid-workout, the programs
  list shows a *Workout in progress* card and you resume exactly where you were.
- **Last time** hints: while you train an exercise, the weight×reps from its most recent session is
  shown above the inputs.
- **History** (calendar icon on the programs list): every finished session with duration, sets,
  reps, volume, and per-exercise breakdown. Entries are stored as `history/<id>.json`.
- **PR detection**: a set is flagged `PR` when its numeric weight beats the best previously recorded
  weight for the same exercise (first ever weight is a baseline, not a PR). PRs show on the summary
  and in history.
- **Start next day** on the summary: jumps straight into the next trainable day of the same program.
- **Undo last set and reopen**: from the summary, removes the history entry and reopens the session
  with the last set un-marked.
- Settings → **Workout mode**: default rest seconds, transition extra seconds, and whether rest
  continues automatically when it ends.

History (`history/*.json`) and the active session are included in backup sync, so sessions recorded
on another device merge in on the next sync like programs do.

## Building a program by hand

Tap **+** on the programs screen and leave the markdown field empty to start an empty program, then
build it up on the program screen:

- **Add day** appends a day, **Add exercise** takes the name, **set count**, and optional scheme
  (`4×6-8`), rest (`2-3 min`) and notes. The set count is clamped to 1-20 and pre-creates
  `Set 1` ... `Set N`.
- On an exercise card, **− Set** / **+ Set** grow or shrink the set list. Growing appends fresh
  sets; shrinking drops from the end; surviving sets keep their weight, reps and notes and are
  never renumbered.
- The pencil on an exercise card edits its name, scheme, rest and notes; tap a set to edit its
  weight, reps and note.
- The day header carries its own controls: arrows move the day up or down (its exercises travel
  with it), the pencil renames it, and the bin deletes it after confirming. The last remaining day
  cannot be deleted, so a program always has somewhere to train.

## Coach notes

When a session is finished, the AI coach can review it and leave a short note with concrete
feedback for the next workout (what to load, what to push, what to fix).

- **Automatic cadence** — by default a note is written after every 2nd finished session
  (Settings → *Coach advice every N sessions*). Set it to 1 for a note after every workout, or turn
  it off with the *Suggest advice after sessions* switch.
- **On demand** — every session in History (expand it) and the finish summary have an *Ask the
  coach* / *Refresh* button. Notes can be regenerated at any time.
- **Context sent to the model** — the finished session's sets in order (weight×reps, PR flags,
  notes), totals, skipped exercises, the planned day from the program, and up to 3 earlier sessions.
  The system prompt forbids inventing numbers; the coach is told to stay within ~110 words and 2–4
  bullets.
- **Storage** — the note lives on the history entry (`advice`, `advisedAt` in `history/<id>.json`),
  so it shows up in the workout summary, in History, and syncs with your backups like everything else.
- **Failures** — if the request fails (missing key, network, API error), the error is shown on the
  card with a *Try again* button; nothing is written to history.
- Notes are computed on the same OpenAI-compatible endpoint configured in Settings → **AI coach**.

## AI program iterations

From any program's overflow menu choose **New AI iteration**. The coach designs the next version of
that program from what you actually did:

- **Logged workouts** — recent sessions plus a per-exercise progression digest (best set per
  session, oldest to newest, with the best weight and change since the first shown session).
- **Profile and goals** — name, current/goal body weight, height, training goal, physique focus and
  free-form notes, on their own **Profile** screen (person icon on the main screen), together with the
  weigh-in ledger and the weight graph.
- **Progress photos (optional)** — the 4 most recent photos are sent as image parts to a
  vision-capable model, together with their date, body weight and note. The prompt forbids
  estimating body-fat percentage or making medical claims from them.
- **Your note** — an optional "focus on" field per iteration.

The result is a **new program**, not an overwrite: fresh ids, `parentId` pointing at the base
program, `iteration` incremented, and a `· vN` suffix on the name. The summary the model returns is
shown as a banner at the top of the new program. The reply is parsed defensively (fenced JSON or a
bare program object, any surrounding prose ignored); replies with no usable sets are rejected.

Photos are managed behind the photo icon on the main screen: pick from the gallery (downscaled to
1280px, EXIF rotation fixed), label them with body weight/notes, delete them. They live in
`photos/<id>.jpg` + `photos/<id>.json` and are included in FTP/SMB backup sync.

## Cardio

A run/walk/cycle/hike timer with a calorie estimate, on its own **Cardio** pane (bottom bar).

- **Timer** - pick Run / Walk / Cycle / Hike, tap *Start*. The active run is persisted in
  `active_cardio.json` so the clock survives the app being killed.
- **Distance** - type the kilometres when you get back. Pace, speed and the calorie estimate
  update live.
- **Calories** - MET (Compendium of Physical Activities pace bands) x resting energy rate x hours.
  The rate is Mifflin-St Jeor (sex-neutral midpoint, age assumed 30) when a height is known, and
  the plain 1 kcal/kg/h convention otherwise. Needs a weight: the newest check-up wins (weight and
  height), otherwise Settings -> *Profile and goals* -> *Body weight* / *Height*, parsed from
  `82 kg` / `180 lbs` / `5'11` / `180 cm`. Without a weight the screen shows `-` instead of
  inventing a number.
- **GPS auto-distance** - tick *Auto-track distance (GPS)* before starting and the kilometres are
  measured from location fixes (platform `LocationManager`, no map or network needed). Fixes less
  accurate than 60 m are dropped, sub-3 m jitter is ignored, and jumps faster than 20 m/s or gaps
  over 60 s re-anchor instead of adding distance. Needs the location permission; distance stays
  manual if it is denied.
- **Route map** - the accepted fixes are saved with the run and drawn as a route in the run card
  (and live on the active run), north up, with start and finish dots. The map is a plain Canvas
  projection of your own points (no map tiles or network), longitude scaled by cos(latitude) so
  the shape is not stretched east-west.
- **GPX export** - finished runs with a route get a share icon; it writes the route as a GPX 1.1
  file (`cache/exports/…gpx`) and opens the system share sheet, so it can be imported into Strava,
  Komoot and friends. No route (or a single fix) means no icon.
- **Pause / auto-pause** - *Pause* stops the clock without counting that stretch. With GPS on, a run
  that stops moving for 25 s pauses itself and resumes on the next real fix, like a running watch.
- **Weekly totals** - a *This week* card adds up kilometres and estimated kcal for the current ISO
  week.
- **Manual entries** - the + in the top bar adds a run timed elsewhere (duration, distance, note).
- While GPS is measuring, a silent foreground notification (*Run tracking*) keeps the tracker alive
  with the screen off; it goes away when the run ends.
- Finished runs live in `cardio/<id>.json` and sync with the rest of the data.

## Check-ups

Body measurements every few weeks, behind the **Check-ups** card on the main screen.

- Fields: body weight, height, body fat %, resting HR, waist, notes - all free text. Accepts
  `180 lbs` / `82 kg`, `5'11` / `180 cm`, `17%`, `85 cm` and converts when a number is needed.
- **Persistent reminder** - on the **Profile** screen under *Reminders*: on/off and *Remind every
  N days* (default 30). Once the cadence has elapsed (newest check-up older than that, or N days
  after reminders were first enabled with no check-ups yet) **every day is a check-up day**: an
  ongoing notification stays in the shade all day, is re-posted every 30 minutes, and comes back
  if you swipe it away. It goes away only when you log a check-up, give a reason for skipping
  today, turn reminders off, or the local day ends — and it returns the next morning while still
  overdue. It is driven by inexact `AlarmManager` alarms, so it works with the app closed and is
  re-armed after a reboot or app update. Tapping it opens the Check-ups screen.
- Saving a check-up with a weight also updates the profile body weight, so the AI coach, the
  calorie estimate and the program planner stay in step.
- **Photo** - the check-up dialog can *Take picture* (camera, via a `FileProvider` cache path) or
  *Choose* from the gallery. It is stored as a progress photo sharing the check-up id and linked
  through `Checkup.photoId`.
- **Skipping with a reason** - *Skip today's check-up…* (the notification's *Give a reason*
  action or the button on the Check-ups screen) opens a dialog with quick-pick reason chips
  (No scale, Travelling, Injured / unwell, Too busy, Other) plus optional free-text details. The
  structured code and text live in `deferrals/<id>.json`, are listed on the Check-ups screen, and
  are passed to the AI coach and the program planner so it knows why check-ups were missed.
- **Remind me tonight** - the notification's *Remind tonight* action (or the dialog button) hides
  the nudge until 19:00 (or two hours if it is already evening), then it comes back on its own.
  The snooze counts as handled for the day, so nothing fires in between.
- **Weight graph** - the check-up/weigh-in series plotted as a line with high/low value ticks on
  the left and the first/last dates under the baseline. A check-up photo is pinned to its point;
  otherwise the nearest progress photo within 7 days is drawn instead of the dot. Check-up rows
  also show BMI when both weight and height parse.

## Profile, weigh-ins and reminders

The person icon on the main screen opens **Profile**, which now owns what used to be scattered
through Settings and the old photos screen:

- **Profile and goals** - name, body weight, height, goal weight, training goal, physique focus and
  notes. They still live in `settings.json` (`profile`), so the AI coach, the planner and the
  cardio calorie estimate read them unchanged.
- **Weigh-ins** - *Log weigh-in* adds a dated reading (`weighins/<id>.json`). Weigh-ins and
  check-up weights feed one series; the newest weigh-in wins over a check-up, which wins over the
  profile weight. Everything else (calorie baseline, graph) reads from that.
- **Weight graph** - the series plotted with high/low ticks and first/last dates. A progress photo
  taken within 3 days of a weigh-in is drawn on that point, so every picture is correlated with a
  weight entry; a check-up's own photo always wins for its point.
- **Training card** - totals, this week's count, volume and PRs from your history.
- **Weekly review** - a *This week vs last week* card compares workouts, volume, PRs, cardio
  kilometres and weigh-ins between the current and previous ISO week.
- **Photos** - the progress photo list is still reachable from the Profile header.
- **Reminders** - the shared reminder settings block (check-up, weigh-in, gym days) and the daily
  nutrition targets. Settings keeps the backup, AI and update sections only.

Reminders are inexact `AlarmManager` alarms re-armed on boot and app update. A weigh-in reminder
repeats every N days until a weigh-in is logged; the gym reminder fires on the selected ISO
weekdays at the chosen hour/minute (no days picked means every day). Both are backed by
`notify/HabitScheduler`, `notify/HabitReceiver` and `notify/HabitNotifier`.

## Nutrition (beta)

**Nutrition (beta)** is its own pane: the **Nutrition** tab in the bottom bar on Workouts, Cardio
and Profile opens a small food library (`foods/<id>.json`) plus a diary (`diary/<id>.json`) and
daily calorie/protein targets.

- **Barcode scan** - the barcode button opens the camera through `zxing-android-embedded`. A code
  already in the library logs one serving straight away; otherwise it is looked up on
  **OpenFoodFacts** and the matched product is saved to the library and logged. Only a code
  OpenFoodFacts does not know opens the add-food dialog prefilled with it.
- **Auto-search** - typing in the search box queries the library immediately and OpenFoodFacts
  after a short pause (the last keystroke wins, stale replies are dropped). The Search-a-licious
  endpoint is queried plainly and the hits are ranked locally by food-name match (exact, prefix,
  contains, then all words), so brand or contributor hits sink below foods whose names actually
  match. Saved foods are listed first, then OpenFoodFacts hits that are not already in the
  library. An empty box lists your
  **last 5 logged foods** instead of the whole library. Values are converted from the per-100 g
  figures OpenFoodFacts stores to the serving size the entry names (or left per 100 g when it
  names none). Tap a hit to save it and log one serving. OpenFoodFacts is contributor-entered
  data, so check the label when it matters.
- **Food dialog** - name, brand, serving label, kcal and protein/carbs/fat. The serving **must**
  name a weight or volume ("100 g", "250 ml"); a unit-less label like "1 serving" is rejected so
  servings and grams can always be converted. OpenFoodFacts entries fill the weight/volume from
  `serving_quantity` or the `serving_size` text.
- **Log dialog** - type servings or grams; the two convert through the food's serving weight, and a
  known volume (ml) is shown read-only. Tap a food to open it.
- **Today card** - kcal against the target with a progress bar, protein/carbs/fat cells, and one
  progress bar per macro that has a target set.
- **Targets** - calories, protein, carbs and fat targets set from the card or from Profile →
  *Reminders*, or use the suggested calorie target derived from weight, height and the goal text
  (Mifflin-St Jeor, sex-neutral midpoint, age 30). The maths is a beta estimate, not medical
  advice.
- **Mark day as logged** - a card under the diary flips a per-day `DayLog` flag (`daylogs/<dayKey>.json`,
  id is the day key). Until the day is marked logged it does not count toward the timeline and the
  reminder still fires.
- **Timeline heatmap** - a GitHub-style calendar in the Timeline card colours each day by its
  calorie deficit (green) or surplus (orange) against the target. **Week/Month/Year** switches the
  zoom; tap a cell for that day's kcal, macros, nearest weight and logged status. Only days marked
  logged are coloured.
- **Log-food reminder** - one evening notification (default 19:00, hour configurable in Profile →
  *Reminders*) that fires if the day isn't marked logged yet. Silent when the day is already
  logged.

## Home-screen widget

Long-press the home screen → Widgets → Star Reacher adds a widget showing today's calories against
the target, the latest weigh-in and the next gym reminder. It uses plain `RemoteViews` (no Glance),
refreshes on its 30-minute period and whenever data changes in the app, and opens the app on tap.

## Sound effects

Every sound is a file in `app/src/main/res/raw/`. Replace the matching file (keep the resource
name; any format `SoundPool` supports — `.wav`, `.mp3`, `.ogg` — is fine, just don't keep two
files with the same base name) and rebuild. No code change required.

| File | Plays when |
| --- | --- |
| `sfx_checkpoint.wav` | a set is marked done |
| `sfx_rest_done.wav` | the rest timer runs out |
| `sfx_finish_full.wav` | a workout ends with every planned set completed |
| `sfx_finish_partial.wav` | a workout ends early or with sets left over |

Keep each clip to a second or two. They are loaded once into a `SoundPool`
(`notify/Sfx.kt`) using `AudioAttributes.USAGE_GAME`, so they play on the media stream, follow
media volume, and are picked up by `scrcpy --audio-source=playback` when mirroring an emulator.
Each one has its own switch in Settings → Workout mode.

The checked-in files are synthesized placeholders (a retro arpeggio, a two-strike bell, and two
spoken announcer lines). Any real clips you want to use are yours to supply — drop them in. They
are all normalised to about -15 LUFS with a -1 dBFS ceiling, so the set-done chime no longer blasts
over the rest of them; re-normalise if you swap one out (`ffmpeg -i in.wav -af ebur128` to measure,
then a plain `volume=` gain).

## In-app updates

On app start the app silently checks once for a newer release (Settings → *Check for updates on
app start*, on by default) and shows a dismissible *Update available* card on the home screen.
Settings → **Updates** (or
the *Check for updates* button) reads the published releases from
`github.com/aerodevxp/StarReacher` via the GitHub API and offers the newest release whose version
is higher than the running `versionName` (a stable release beats a pre-release of the same number;
releases without an `.apk` asset or a version number are ignored). The unauthenticated GitHub
API allows only 60 requests an hour per IP and answers `403` once that is spent (the app shows
`GitHub returned 403 (rate limited)`); when that happens the check falls back to the release
Atom feed (`/releases.atom`), which is not capped, and builds the `starreacher-<version>.apk`
download URL from the tag the same way the release workflow names the asset. *Install* downloads the APK into
the app cache, shares it through a `FileProvider` (`com.starreacher.app.updates`), and hands it to
the system package installer — the first time, Android may ask you to allow **install unknown apps**
for Star Reacher.

To publish a release: tag it with a version (e.g. `v0.3.0`), set the release name to the same
version, and attach the built APK as an asset. Drafts and releases with no `.apk` are skipped.

## Releasing

Pushing a `v*` tag triggers `.github/workflows/release.yml`: it runs the unit tests, builds the
debug APK, and creates (or updates) a GitHub release with `starreacher-<version>.apk` attached.
That release is what the in-app updater (Settings → Updates) checks for.

```bash
scripts/release.sh              # bump minor, tag and push -> CI publishes the APK
scripts/release.sh 0.3.1        # explicit version
scripts/release.sh 0.4.0-alpha  # pre-release (published as a GitHub pre-release)
scripts/release.sh --dry-run    # preview only
```

The workflow refuses a tag whose name does not match `versionName` in `app/build.gradle.kts`.
CI signs with the same debug keystore as local builds (`keystore/debug.keystore` — the public
Android debug key, password `android`) so the published APK installs over an existing install;
Android and the in-app updater both reject APKs signed by a different key. If you ever rotate
to another key, put its base64 in the repository secret `DEBUG_KEYSTORE_BASE64` and it will
override the committed one.

## Sync model

Each sync compares three hashes per file: local content, remote content, and the hash recorded at the end of the previous sync (stored in `sync_state.json` on the device).

| Local | Remote | Result |
| --- | --- | --- |
| changed | unchanged | upload to remote |
| unchanged | changed | download to device |
| both changed | both changed | newer modification time wins (remote newer → device) |
| identical | identical | nothing |
| deleted | unchanged since last sync | delete from remote |
| deleted | edited remotely | edited remote copy is pulled back to the device |

- Deletions are tombstoned in `sync_state.json` (`pendingDeletes` + `pendingDeleteAt`) with the hash the file had when it was deleted. A tombstone removes the server copy on the next sync, still loses to a remote edit, and expires after 45 days. The home screen shows how many are still waiting.
- Workout files are plain `WorkoutProgram` JSON; copying one from another device's backup folder is enough to import it. Settings also has *Export data (zip)* and *Import data from zip* for moving everything without a backup server.

## Markdown import

Two formats are supported (see `Workout November 2026.md` and `Workout October 2026.md`):

- Checklist style: `## 📅 Tuesday — Legs`, `### Front Squat · 4×6-8 · Rest 2-3 min · 1-2 RIR`, `- [x] Set 1: 275 lbs × 8 reps`
- One-line style: `**FRIDAY — CHEST/TRICEPS**`, `- [x] Flat Barbell Bench Press — ... – 3×6-8 – @165 *(Rest 2-3 min · 1-2 RIR)*`
