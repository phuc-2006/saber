---
name: android-verification-workflow
description: Build, test, lint, and compatibility verification workflow for Saber Native Android (saber-android/). Use before finishing any feature phase or commit in saber-android/.
---
# Saber Native Android Verification Workflow

Always execute these verification checks in `/home/vanphuc/saber/saber-android` after completing a milestone or before reporting completion.

## 1. Build & Unit Test Gate
```bash
# Compile all modules and produce app-debug.apk
./gradlew :app:assembleDebug

# Run all JVM unit tests across app, core:*, engine:ink, feature:*
# (includes Robolectric screenshot + real-user QA audit suites)
./gradlew testDebugUnitTest

# Run Android Lint on the app module
./gradlew :app:lintDebug
```

## 2. Instrumented (M1) Gate — real MainActivity on emulator
M1 journeys live in `app/src/androidTest/` (`SaberM1MainActivityTest`) and run
through the real `MainActivity` + NavHost on an emulator AVD
(`saber_api36`, API 36 google_apis x86_64, created with avdmanager).

Prerequisites (one time): Android SDK at `~/Android/Sdk`
(`platforms;android-36`, `build-tools;36.0.0`, `platform-tools`, `emulator`,
`system-images;android-36;google_apis;x86_64`), `local.properties` with
`sdk.dir`, JDK 21. Harness: `app/src/androidTest/.../harness/`
(`HiltTestRunner`, `TestDatabaseModule` in-memory Room + isolated DataStore,
`CleanAppDataRule`, `TestSeed`). Orchestrator execution is **enabled**
in `app/build.gradle.kts` via `androidTestUtil` orchestrator +
test-services deps (plain `androidTestImplementation` does not install
those APKs and the shell executor aborts with 0 tests). Isolation also
comes from `CleanAppDataRule` (`finished()` cleanup) + in-memory Room.

```bash
# Start the emulator headless (KVM required), wait for boot:
emulator -avd saber_api36 -no-window -no-audio -gpu swiftshader_indirect -no-snapshot-save &
adb wait-for-device && adb shell getprop sys.boot_completed   # expect 1

# Run all M1 journeys (daemon off: emulator + Gradle daemon contend for RAM):
./gradlew :app:connectedDebugAndroidTest --no-daemon --max-workers=4

# Run a single journey:
./gradlew :app:connectedDebugAndroidTest --no-daemon --max-workers=4 -Pandroid.testInstrumentationRunnerArguments.class=com.saber.android.SaberM1MainActivityTest#journey01_coldStartHomeListsSeededNotesAndSearchFilters
```

CI mirror: `.github/workflows/android-native-instrumented.yml`
(`reactivecircus/android-emulator-runner`, manual dispatch + `v2.*` tags).

## 3. Mandatory Test Coverage by Layer
- **`engine:ink`**: Unit tests for `OneEuroStabilizer`, `HoldToDrawRecognizer`, `ScribbleToEraseDetector`, `SmartEraser` (stroke & pixel-split modes), `HandwritingStraightener`, `InsertSpaceEngine`, and `ViewportTransformController` (zoom clamping, coordinate round-trip).
- **`core:sbn-codec`**: Round-trip tests reading real `.sbn2` sample files from `../test/sbn_examples/`, verifying pages, stroke counts, Float32 point coordinates, colors, and PDF/background metadata survive read -> domain -> write -> read without loss.
- **`core:database` & `feature:*`**: Coroutines/Flow ViewModel tests and Room DAO tests verifying folder hierarchy, colored folders, tags, FTS search, trash/restore, multi-note tabs, and undo/redo history stacks.
- **`app` (M1 instrumented)**: cold-start Home + search, create-note → draw → back → persisted stroke, recreate survival, trash via selection pill, `.sbn2` import through the picker contract, rotation, export-to-disk. Finger drawing needs `OneFingerMode.DRAW` seeded first (emulator has no stylus).

## 4. APK Artifact & Cleanliness Checks
- Confirm `saber-android/app/build/outputs/apk/debug/app-debug.apk` exists and inspect its size & manifest via `~/Android/Sdk/build-tools/36.0.0/aapt2 dump badging saber-android/app/build/outputs/apk/debug/app-debug.apk`.
- Confirm `git status` contains no build artifacts (`build/`, `.gradle/`, `local.properties`, AVD files) and no secrets.
