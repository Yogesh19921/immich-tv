# Immich TV (unofficial) for Fire TV

A native Fire TV / Android TV client for a self-hosted [Immich](https://immich.app) server: browse your
timeline, albums, people and places, search, play videos, view memories, show a slideshow and use it as the
screensaver. Everything the mobile app does except upload and backup. Look and feel are modeled on
Amazon Photos for Fire TV, wearing Immich's colors.

> Status: work in progress. See `NOTICE.md` for licensing and third-party credits.

## Requirements

- A Fire TV running **Fire OS** (Android based): Fire TV Stick 4K / 4K Max / 4K Plus, Fire TV Cube, Fire TV Omni /
  4-Series TVs, or any Android TV. Newer sticks that run **Vega OS** cannot run Android apps.
- Immich server **v3.x**.
- Developer tooling: JDK 17, Android SDK (platform 37.1, build-tools 36+).

## Build and install

```bash
scripts/deploy.sh            # debug build -> install -> launch on the Fire TV
scripts/deploy.sh release    # R8-minified build
FIRETV=192.168.1.50:5555 scripts/deploy.sh   # another device
```

`scripts/env.sh` pins JDK 17 and locates the Android SDK. Enable *Developer options > ADB debugging* on the Fire TV
and run `adb connect <ip>:5555` once.

The interactive map uses MapLibre Native, whose native libraries add about 18 MiB to the APK (2.4 MiB without them).
`./gradlew assembleRelease -Pimmichtv.map=false` (or `immichtv.map=false` in `~/.gradle/gradle.properties`) builds
without it; the map entry then shows a "not included" message.

## Project layout

| Path | Purpose |
|---|---|
| `app/` | UI (Jetpack Compose for TV), navigation, playback, screensaver |
| `core/` | Immich API client, models, auth/session, settings |
| `tools/` | Asset and translation generators |
| `scripts/` | Build, deploy and device helper scripts |
