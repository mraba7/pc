# Android scaffold — how this directory came to be

This `gen/android` tree is normally produced by `pnpm tauri android init` (from
`@tauri-apps/cli`, already a devDependency), which clones Tauri 2's Android
template and fills in your `identifier`/name from `tauri.conf.json`.

It was **hand-authored** instead, because the sandbox this was written in has
no Android SDK/NDK and downloading one (`dl.google.com`) is blocked by the
environment's egress policy — there was no way to run the real generator or a
Gradle build here to verify the output.

## Before your first build

1. Run `pnpm tauri android init` yourself on a machine with Android
   Studio/SDK installed. If it refuses because this directory already
   exists, move this directory aside first (e.g. `mv gen/android
gen/android.handauthored`), run the init fresh, then port the
   intentional customizations below back in — they're small and isolated:
   - `app/src/main/AndroidManifest.xml`: the Leanback launcher
     `<intent-filter>`/`<category>`, `android:banner`, and the
     `android.software.leanback` / `android.hardware.touchscreen
required="false"` `<uses-feature>` entries.
   - `app/src/main/java/app/harbor/MainActivity.kt`: the D-pad-focus and
     hardware-key handling (see comments in that file — some of it depends
     on the exact `TauriActivity` API surface of whatever `@tauri-apps/cli`
     version you're on, and is flagged where it should be double-checked).
   - `app/build.gradle.kts`: `applicationId`/`versionCode`/`versionName`
     wiring and the TV banner resource reference.
2. The Gradle wrapper binary (`gradle/wrapper/gradle-wrapper.jar`) and the
   `gradlew`/`gradlew.bat` launcher scripts are **not included** here — those
   are binary/generated artifacts `tauri android init` (or `gradle wrapper`)
   produces; hand-typing them would just be a guess I can't verify. Get them
   from the real generator run in step 1.
3. AGP/Kotlin/Gradle version numbers in the build files here are a
   best-effort match for Tauri 2's current template, not something verified
   against a real build in this sandbox — let `tauri android init` correct
   them if they've drifted.

Everything else here (manifest structure, resource layout, icon references)
follows Tauri 2's documented Android project layout as closely as I could
without a way to compile-check it.
