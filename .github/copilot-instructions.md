# Copilot instructions for Immich TV (unofficial)

A native Fire TV / Android TV app (Kotlin, Jetpack Compose for TV, Media3) that **views** a self-hosted
[Immich](https://immich.app) library (API v3.x). It is **view-only**: it never changes anything on the server.
The slowest supported device is the Fire TV Stick 4K 1st gen: Fire OS 6, Android 7.1 / API 25, 32-bit, 1.5 GB RAM,
192 MB Java heap. `minSdk 25`, ABIs `armeabi-v7a` + `arm64-v8a`.

Read `docs/DEVELOPMENT.md` before adding a screen: architecture, UI conventions, testing on the device and the list of
platform traps. Read `NOTICE.md` before touching vendored or third-party code (the combined work is AGPL-3.0).

## Layout

- `:core` – Immich API client, models, data layer. No Compose.
- `:app` – UI (Compose for TV), navigation, playback, slideshow, screensaver (a `DreamService`), settings.
- `:mediaslider` – vendored View-based slideshow library (Apache-2.0). Local changes are marked `IMMICH-TV:`.
- `tools/` – API client generator, translation converter, `mock-immich` (a fake Immich server), `scripts/` – build,
  deploy and device helpers.
- Never hand-edit generated files: `core/.../api/generated` (`python3 tools/api-gen/generate.py`) and
  `app/src/main/res/values*/immich_strings.xml` (`tools/i18n-convert`).

## Build, test, run

Always `source scripts/env.sh` first (pins JDK 17, finds the Android SDK, and builds `FIRETV` (`host:port`) from `FIRETV_IP`
and `FIRETV_PORT`, which you set in the untracked `scripts/local.env`; copy `scripts/local.env.example`).

- Unit tests: `./gradlew :core:testDebugUnitTest :mediaslider:testDebugUnitTest :app:testDebugUnitTest`. After touching
  anything behind `BuildConfig.MANAGE_ENABLED`, run `:app:testDebugUnitTest` again with `-Pimmichtv.manage=true`.
- Quick compile: `./gradlew :app:compilePerfKotlin`. Release (R8) APK: `scripts/package.sh` -> `dist/immich-tv-<version>.apk`
  (bump `versionCode` / `versionName` in `app/build.gradle.kts`; `dist/` is not committed).
- On the Fire TV: `scripts/deploy.sh perf` builds the R8 test build (package `app.immichtv.perf`), installs it, AOT-compiles
  it (`cmd package compile -m speed -f`, required on Android 7.1 or everything is janky) and launches it. Drive and
  inspect it with `scripts/keys.sh`, `scripts/screenshot.sh`, `scripts/video-matrix.sh`, `scripts/perf-scroll.sh`.
- No real library needed: `/usr/bin/python3 tools/mock-immich/server.py --port 2283` (see the guide for test clips and the
  drawn sample photos). The public demo server (`demo.immich.app`) is a shared sandbox: read-only use only.
- README screenshots: `MOCK_DATA=1 scripts/take-screenshots.sh` (mock data only, never a real library; the pictures are
  committed).
- A computer with an Android emulator attached makes plain `adb` fail with "more than one device": use
  `ANDROID_SERIAL="$FIRETV"` or `adb -s "$FIRETV"`.

## Rules that are easy to break

- **View-only.** Every entry point to a write feature (button, tile, route) is hidden behind `BuildConfig.MANAGE_ENABLED`,
  not just disabled. A new write endpoint needs a decision in `core/.../net/ReadOnlyInterceptor.kt`; the view-only
  build's HTTP client refuses writes, and `adb logcat -s ReadOnly:W` must stay empty while you click through the app.
- **Focus is the UI** (D-pad only, 960 x 540 dp canvas). Every screen puts focus somewhere sensible when it opens,
  restores it when you come back, and never traps the user. Let an unconsumed Back key reach the navigator; use
  `BackHandler` for in-screen back. No `Modifier.blur`, no shadows, no per-item animations.
- **Strings:** use Immich's translated labels (`R.string.immich_*`) when one fits; new strings go in a new
  `values/strings_<feature>.xml`.
- **Performance budget:** small decoded images (thumbnail / preview sizes from `MediaUrls`), lazy lists, capped lists in
  memory. `java.time` works through desugaring; `String.format` needs an explicit `Locale`.
- **Tests:** add a few focused tests with every behaviour change (JUnit 4; focus/key behaviour with Robolectric as in
  `SettingsLayoutFocusTest`). A new setting needs a `RowId`, a row in `SettingsRows`, handling in `SettingsViewModel`
  and tests in `SettingsRowsTest` / `SettingsViewModelTest`.
- Kotlin official code style; comment only what needs it.

## Platform traps found on the real device

- **Vertical phone videos must not be drawn into a `SurfaceView` on TV hardware** (the rotation flag is ignored and the
  picture shows sideways and stretched). `PlayerScreen(textureView = ...)` and the slideshow's slide orientation use a
  `TextureView` for `AssetItem.isVertical`, and for every video when "Video compatibility mode" is on.
- The slideshow dissolves between pages (`FadePageTransformer`); a video page in a `SurfaceView` ignores alpha and keeps
  the slide.
- **Never run `screenrecord` while the Stick plays 4K video**: it took the Stick's system down and its ADB stayed dead
  until a power cycle. Use `screencap`.
- Immich only includes a partner's photos in the timeline when that partner's "Show in timeline" is on (server side).
- Screenshots of a real library show private photos: test with the mock server or the demo, never clear the app data or
  uninstall `app.immichtv` on someone's device (update in place with `adb install -r`).
