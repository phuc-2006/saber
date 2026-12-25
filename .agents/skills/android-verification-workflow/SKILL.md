---
name: android-verification-workflow
description: Build, test, lint, and compatibility verification workflow for Saber Native Android (saber-android/). Use before finishing any feature phase or commit in saber-android/.
---
# Saber Native Android Verification Workflow

Always execute these verification checks in `/home/antigravity/phuc-2006/saber/saber-android` after completing a milestone or before reporting completion.

## 1. Build & Unit Test Gate
```bash
# Compile all modules and produce app-debug.apk
./gradlew :app:assembleDebug

# Run all JVM unit tests across app, core:*, engine:ink, feature:*
./gradlew testDebugUnitTest

# Run Android Lint on the app module
./gradlew :app:lintDebug
```

## 2. Mandatory Test Coverage by Layer
- **`engine:ink`**: Unit tests for `OneEuroStabilizer`, `HoldToDrawRecognizer`, `ScribbleToEraseDetector`, `SmartEraser` (stroke & pixel-split modes), `HandwritingStraightener`, `InsertSpaceEngine`, and `ViewportTransformController` (zoom clamping, coordinate round-trip).
- **`core:sbn-codec`**: Round-trip tests reading real `.sbn2` sample files from `../test/sbn_examples/`, verifying pages, stroke counts, Float32 point coordinates, colors, and PDF/background metadata survive read -> domain -> write -> read without loss.
- **`core:database` & `feature:*`**: Coroutines/Flow ViewModel tests and Room DAO tests verifying folder hierarchy, colored folders, tags, FTS search, trash/restore, multi-note tabs, and undo/redo history stacks.

## 3. APK Artifact & Cleanliness Checks
- Confirm `saber-android/app/build/outputs/apk/debug/app-debug.apk` exists and inspect its size & manifest via `/opt/android-sdk/build-tools/35.0.0/aapt2 dump badging`.
- Confirm `git status` contains no build artifacts (`build/`, `.gradle/`, `local.properties`) and no secrets.
