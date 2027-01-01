# Saber Native Android — M1 Instrumented Test

M1 = instrumented UI journeys through the **real** `MainActivity` + NavHost
(`home -> editor/{noteId}`) on an emulator. Robolectric suites
(`SaberRealUserQaAuditTest`, `SaberUiUxScreenshotTest`) stay as JVM unit
tests; M1 complements them by exercising the real activity lifecycle,
Hilt graph, Room file persistence, autosave and rotation.

## One-time machine setup

Prereqs already used by this repo: JDK 21. Additionally:

```bash
export ANDROID_HOME=~/Android/Sdk
# Android SDK (see ~/.agents skill android-verification-workflow for versions)
sdkmanager "platforms;android-36" "build-tools;36.0.0" "platform-tools" \
  "emulator" "system-images;android-36;google_apis;x86_64"

# AVD (pixel_6 profile, API 36 google_apis x86_64)
avdmanager create avd -n saber_api36 \
  -k "system-images;android-36;google_apis;x86_64" -d pixel_6

printf 'sdk.dir=%s\n' "$ANDROID_HOME" > saber-android/local.properties
```

## Run

```bash
cd saber-android
# terminal 1: emulator (KVM required)
emulator -avd saber_api36 -no-window -no-audio -gpu swiftshader_indirect -no-snapshot-save &
adb wait-for-device
adb shell getprop sys.boot_completed   # -> 1

# terminal 2: all M1 journeys
./gradlew :app:connectedDebugAndroidTest --no-daemon --max-workers=4

# single journey
./gradlew :app:connectedDebugAndroidTest --no-daemon --max-workers=4 \
  -Pandroid.testInstrumentationRunnerArguments.class=\
com.saber.android.SaberM1MainActivityTest#journey01_coldStartHomeListsSeededNotesAndSearchFilters
```

Reports: `app/build/reports/androidTests/connected/` and
`app/build/outputs/androidTest-results/connected/`.

## Harness (`app/src/androidTest/kotlin/com/saber/android/harness/`)

| File | Role |
|---|---|
| `HiltTestRunner` | Instrumentation runner; swaps in `HiltTestApplication` |
| `TestDatabaseModule` | In-memory Room + isolated Preferences DataStore (replaces production `DatabaseModule` bindings) |
| `CleanAppDataRule` | Wipes `filesDir/{notes,thumbnails,pdfs,images}`, `cacheDir/exports`, prod DB/DataStore files **after** each test (`finished()`) |
| `TestSeed` | EntryPoint to the app's singleton `NoteRepository`/`PreferencesRepository` for seeding/assertions |

Orchestrator execution is **enabled** via `androidTestUtil` deps
(`androidx.test:orchestrator` + `androidx.test.services:test-services`):
each test class runs in a clean process, so no state leaks between
journeys. Declaring them as plain `androidTestImplementation` is NOT
enough — Gradle only installs the orchestrator/test-services APKs when
they are `androidTestUtil` dependencies.
Tests seed via `TestSeed`, then `scenario.recreate()` so Home/Editor
observe the seeded DB.

Finger drawing needs `OneFingerMode.DRAW` seeded first (emulator has no
stylus): `TestSeed.preferences(ctx).setOneFingerMode(OneFingerMode.DRAW)`.

## Journeys (`SaberM1MainActivityTest`, 7)

1. Cold start → Home lists seeded notes → search filters/clears
2. Home → Quick Create → Editor → finger stroke → Back → stroke persisted
3. Open note → draw → activity recreate → stroke survives
4. Long-press select → Move to Trash → repository shows trashed
5. `.sbn2` import through the `OpenDocument` picker contract (intent stubbed;
   DocumentsUI itself is out of scope) → editor opens
6. Rotation landscape↔portrait preserves the open note
7. `exportSbn2` writes a non-empty file on disk

## CI

`.github/workflows/android-native-instrumented.yml` (manual dispatch +
`v2.*` tags) runs the same task via `reactivecircus/android-emulator-runner`.
The release workflow keeps using JVM tests only, so emulator time does not
slow tag builds.
