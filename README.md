# Star Reacher

*Reach for the stars — an Android workout app for tracking ambitious, progressive training.*

An Android workout app with:

- **Workout programs** stored on-device as JSON (`filesDir/starreacher/workouts/<id>.json`).
- **Markdown import** for hand-written workout notes (per-set checklists and one-line-per-exercise lists).
- **Backup sync over FTP(S) or SMB/SMB2/3** — the device keeps its data; deletions are not propagated, the remote acts as a backup. Settings are synced too (without secrets). If the remote copy of a file is newer, it is imported to the device.
- **AI coach** over any OpenAI-compatible chat API (default: Venice.ai), able to edit the selected program, create new programs, and import markdown.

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
- **Profile and goals** — current/goal body weight, training goal, physique focus and free-form
  notes, entered in Settings → *Profile and goals*.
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

## Sync model

Each sync compares three hashes per file: local content, remote content, and the hash recorded at the end of the previous sync (stored in `sync_state.json` on the device).

| Local | Remote | Result |
| --- | --- | --- |
| changed | unchanged | upload to remote |
| unchanged | changed | download to device |
| both changed | both changed | newer modification time wins (remote newer → device) |
| identical | identical | nothing |

- `settings.json` is uploaded with `password` and `aiApiKey` blanked out. When a remote settings file is pulled, the blanked secrets are replaced with the device's own.
- Workout files are plain `WorkoutProgram` JSON; copying one from another device's backup folder is enough to import it.

## Markdown import

Two formats are supported (see `Workout November 2026.md` and `Workout October 2026.md`):

- Checklist style: `## 📅 Tuesday — Legs`, `### Front Squat · 4×6-8 · Rest 2-3 min · 1-2 RIR`, `- [x] Set 1: 275 lbs × 8 reps`
- One-line style: `**FRIDAY — CHEST/TRICEPS**`, `- [x] Flat Barbell Bench Press — ... – 3×6-8 – @165 *(Rest 2-3 min · 1-2 RIR)*`
