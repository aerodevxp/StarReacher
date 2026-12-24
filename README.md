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
