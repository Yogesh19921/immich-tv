# Immich TV (unofficial) for Fire TV

A native Fire TV / Android TV app for **viewing** a self-hosted [Immich](https://immich.app) library on the big screen.
It is **view-only**: it browses and plays, and never uploads, edits, deletes, shares or otherwise changes anything on your
server (the HTTP client even refuses every request that could write). Look and feel are modeled on Amazon Photos for
Fire TV, wearing Immich's colors.

> See `NOTICE.md` for licensing and third-party credits. Not affiliated with the Immich project or Amazon.

## Screenshots

The pictures are samples drawn by `tools/mock-immich/make_scenic_photos.py` and served by the mock server, not a real
library. They are taken on an Android TV emulator at 1920 x 1080 / 320 dpi, which draws the same screens as a Fire TV
(`scripts/take-screenshots.sh` retakes them).

| | |
|---|---|
| ![Home](docs/screenshots/home.jpg)<br>**Home**: memories, photos and albums over a backdrop of the picture in focus | ![Photos](docs/screenshots/photos.jpg)<br>**Photos**: the whole timeline with year and month chips, favourites and video lengths |
| ![Albums](docs/screenshots/albums.jpg)<br>**Albums**: yours and shared ones, with filters and sorting | ![People](docs/screenshots/people.jpg)<br>**People**: named and unnamed faces |
| ![Search](docs/screenshots/search.jpg)<br>**Search**: smart search and filters by people, place, camera, date and more | ![Viewer](docs/screenshots/viewer-info.jpg)<br>**Viewer**: full-screen photo with its details, location, camera, albums and tags |
| ![Slideshow](docs/screenshots/slideshow.jpg)<br>**Slideshow** with the date and place of each photo | ![Cross-fade](docs/screenshots/slideshow-fade.jpg)<br>**Cross-fade** between two photos, in the slideshow and the screensaver |
| ![Photos and videos settings](docs/screenshots/settings-photos.jpg)<br>**Settings**: grid size, original photos, partners' photos, video compatibility | ![Screensaver settings](docs/screenshots/settings-screensaver.jpg)<br>**Screensaver**: what to show, time per photo, fade speed, preview |

## What it does

- **Home**: memories, people, places, albums and favourites rows with a hero backdrop.
- **Photos** (the whole timeline, year and month chips, a date label that follows focus) and **Videos**. The photos
  your partners share with you are part of the timeline, the slideshow and the screensaver (*Settings > Photos & videos >
  Show partners' photos*, on by default). Immich only includes a partner whose *Show in timeline* switch is on (in the
  Immich app or web: *Settings > Partner sharing*); this app is view-only and cannot change that.
- **Albums** (yours and shared ones; filter and sort), **People**, **Places**.
- **Library**: favourites, recently added, archive, folders, tags, the PIN-protected locked folder, map, slideshow.
- **Search**: smart (CLIP) search, file name, description and text-in-photo search, with filters for people, place,
  camera, date, media type, tags, star rating and display options.
- **Viewer**: full-screen photos with zoom and pan, motion photos, stacks, an info panel (details, camera, place, people,
  albums, tags) and video playback with transport controls and seeking.
- **Interactive map** of geotagged photos (clusters, pan and zoom, open the photos of an area).
- **Slideshow** (random, timeline, album, person, memories) with cross-fades between photos, and a Fire TV
  **screensaver** (a DreamService) that shows each photo for 15 seconds by default.
- **Settings**: grid size, image quality, partner photos, video compatibility mode, slideshow and screensaver options
  (what to show, time per photo, fade speed, date and place overlay), cache, licenses.

Not included on purpose: upload and backup, and everything that changes the library (favouriting, archiving, deleting,
album, people, tag and sharing management, multi-select). That code exists in the repository but is switched off; see
"Build" below.

## Requirements

- A Fire TV running **Fire OS** (Android based): Fire TV Stick 4K / 4K Max / 4K Plus, Fire TV Cube, Fire TV Omni /
  4-Series TVs, or any Android TV. Newer sticks that run **Vega OS** cannot run Android apps. Tested on a Fire TV Stick 4K
  (1st gen, Fire OS 6 / Android 7.1), the slowest supported device.
- Immich server **v3.x** (developed against v3.4.2), reachable from the TV (LAN address or HTTPS). Sign in with email and
  password.
- To build: JDK 17, Android SDK (platform 37.1, build-tools 36+).

## Install on the Fire TV (sideload)

1. On the Fire TV: *Settings > My Fire TV > Developer options*: turn on **ADB debugging**. Note the IP address
   (*My Fire TV > About > Network*).
2. On your computer:

```bash
adb connect <fire-tv-ip>:5555
adb install -r dist/immich-tv-0.1.3.apk
adb shell cmd package compile -m speed -f app.immichtv    # do this after every install
```

The last command matters on Fire OS 6 (Android 7.1): apps installed over adb are only interpreted until it is run, which
makes scrolling janky. The app then shows up in the *Your Apps & Channels* row.

3. Open **Immich TV**, enter the server address (`192.168.1.10:2283` or `photos.example.com`), email and password.
   Select a text field to open the on-screen keyboard.

**Screensaver:** *Settings > Screensaver* in the app shows the one-time steps for your TV (a Fire OS limitation: it takes
an `adb` command or the system screensaver settings).

## Remote control

D-pad moves focus, **Select** opens. In the viewer: Left/Right page, Select zooms a photo or plays a video, **Up** (or
Menu) opens Options (slideshow, info), **Down** opens Info, Back closes the panel and then the viewer. Play/Pause, rewind
and fast-forward work in the video player.

**Videos look wrong?** Vertical phone videos are drawn so that they stay upright on TVs whose video hardware ignores the
"rotate" flag. If any video still looks squeezed, stretched or sideways, turn on *Settings > Photos & videos > Video
compatibility mode* (every video is then drawn inside the app's own window; a little more work for the stick, but
right on every TV we know of). To report what the player sees, press **Menu** while a video plays: it shows the stream's
size and rotation, the decoder and how the picture is drawn.

## Build

```bash
cp scripts/local.env.example scripts/local.env   # once: set FIRETV_IP to your Fire TV's address (not committed)
scripts/package.sh                       # R8-minified release APK -> dist/immich-tv-<version>.apk (+ checksum)
scripts/deploy.sh                        # debug build -> install -> AOT compile -> launch on the Fire TV
scripts/deploy.sh perf                   # R8 build with the debug key, the closest to what ships
FIRETV=192.168.1.50:5555 scripts/deploy.sh   # another device, without touching local.env
```

`scripts/env.sh` pins JDK 17, locates the Android SDK and reads the device address (`FIRETV_IP`, `FIRETV_PORT`, or
`FIRETV=host:port`) from the environment or `scripts/local.env`. The release APK is signed with your debug key unless you run
`scripts/make-release-keystore.sh` first (then every release uses that key; back it up, an app signed with another key
cannot update an installed one).

Build flags (`-P...` on the Gradle command line or in `~/.gradle/gradle.properties`):

| Flag | Default | Effect |
|---|---|---|
| `immichtv.manage` | `false` | `true` builds in the editing and management features (viewer actions, multi-select, album / people / tag / sharing management, bin, partners, locked-folder PIN setup). With `false` the code is stripped by R8 and the HTTP client refuses every write. |
| `immichtv.map` | `true` | `false` leaves out MapLibre Native, which adds about 18 MiB to the APK (2.4 MiB without it); the map entry then shows a "not included" message. |

## Project layout

| Path | Purpose |
|---|---|
| `app/` | UI (Jetpack Compose for TV), navigation, playback, screensaver |
| `core/` | Immich API client, models, auth/session, settings |
| `tools/` | Asset and translation generators |
| `scripts/` | Build, deploy and device helper scripts |
