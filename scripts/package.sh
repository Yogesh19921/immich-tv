#!/usr/bin/env bash
# Builds the signed release APK and copies it to dist/ with its checksum.
#   scripts/package.sh            # uses keystore.properties when present, else the debug key (see make-release-keystore.sh)
#   scripts/package.sh -Pimmichtv.map=false   # without the map (about 18 MiB smaller)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=scripts/env.sh
source "$ROOT/scripts/env.sh"

"$ROOT/gradlew" -p "$ROOT" :app:assembleRelease "$@"

VERSION="$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' "$ROOT/app/build.gradle.kts" | head -1)"
SRC="$ROOT/app/build/outputs/apk/release/app-release.apk"
[ -f "$SRC" ] || { echo "release APK not found at $SRC" >&2; exit 1; }

mkdir -p "$ROOT/dist"
OUT="$ROOT/dist/immich-tv-$VERSION.apk"
cp "$SRC" "$OUT"
( cd "$ROOT/dist" && shasum -a 256 "immich-tv-$VERSION.apk" | tee "immich-tv-$VERSION.apk.sha256" )

if [ -f "$ROOT/keystore.properties" ]; then
  echo "Signed with the release key."
else
  echo "Signed with the DEBUG key (run scripts/make-release-keystore.sh first for a proper release key)."
fi
echo "Install: adb connect <fire-tv-ip>:5555 && adb install -r $OUT && adb shell cmd package compile -m speed -f app.immichtv"
ls -la "$OUT"
