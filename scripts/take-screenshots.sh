#!/usr/bin/env bash
# Takes the sample screenshots of the README (docs/screenshots/*.jpg) from the test build of the app.
#   MOCK_DATA=1 scripts/take-screenshots.sh [out-dir]
#
# The pictures end up in the repository, so this must NEVER run against a real library: it refuses unless MOCK_DATA=1
# says that the app is signed in to the mock server (tools/mock-immich) and not to anybody's photos.
#
# Setup (see docs/DEVELOPMENT.md): the mock server running with the drawn photos
#   .venv-tools/bin/python tools/mock-immich/make_scenic_photos.py
#   /usr/bin/python3 tools/mock-immich/server.py --port 2283
# the test build installed on the device and signed in to it (scripts/deploy.sh perf), and FIRETV pointing at the device.
# An Android TV emulator at 1920x1080 / 320 dpi gives the same pictures as a Fire TV (FIRETV=emulator-5554, server
# address 10.0.2.2:2283 inside the emulator). Env: PKG (default app.immichtv.perf), WIDTH (1280), SHOT_QUALITY (85).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=scripts/env.sh
source "$ROOT/scripts/env.sh"
require_firetv

[ "${MOCK_DATA:-}" = 1 ] || { echo "Refusing: set MOCK_DATA=1 to confirm the app shows the mock server's pictures, not a real library." >&2; exit 2; }

PKG="${PKG:-app.immichtv.perf}"
OUT="${1:-$ROOT/docs/screenshots}"
export SHOT_QUALITY="${SHOT_QUALITY:-85}"
WIDTH="${WIDTH:-1280}"
mkdir -p "$OUT"
adb connect "$FIRETV" >/dev/null 2>&1 || true

keys() { KEY_DELAY=0.4 "$ROOT/scripts/keys.sh" "$@"; }
shot() { "$ROOT/scripts/screenshot.sh" "$OUT/$1.jpg" "$WIDTH" >/dev/null && echo "  $1.jpg"; }
# A fresh start puts focus on Home, so every key sequence below starts from the same place.
restart() {
  adb -s "$FIRETV" shell am force-stop "$PKG"
  adb -s "$FIRETV" shell am start -n "$PKG/app.immichtv.MainActivity" >/dev/null
  sleep 9
}
# Top bar: Home Photos Videos Albums People Places Library, then Slideshow, Search, Settings.
tab() { restart; keys UP "$@" SELECT; sleep 5; }

echo "Taking screenshots into $OUT"
restart; shot home
tab RIGHT; shot photos
tab RIGHT RIGHT RIGHT; shot albums
tab RIGHT RIGHT RIGHT RIGHT; shot people

restart; keys UP RIGHT RIGHT RIGHT RIGHT RIGHT RIGHT RIGHT RIGHT SELECT; sleep 4   # Search
adb -s "$FIRETV" shell input text "sunset"; sleep 1; adb -s "$FIRETV" shell input keyevent KEYCODE_ENTER; sleep 5; shot search

tab RIGHT; keys RIGHT RIGHT RIGHT SELECT; sleep 5; keys DOWN; sleep 2.5; shot viewer-info   # fourth photo, then its info panel

restart; keys UP RIGHT RIGHT RIGHT RIGHT RIGHT RIGHT RIGHT SELECT; sleep 5; shot slideshow  # Slideshow icon
# A burst of captures to catch the dissolve between two photos: the frame that differs most from both neighbours.
adb -s "$FIRETV" shell 'rm -f /sdcard/burst_*.png; i=0; while [ $i -lt 40 ]; do i=$((i+1)); screencap -p /sdcard/burst_$i.png; done'
BURST="$(mktemp -d /tmp/burst.XXXXXX)"
for i in $(seq 1 40); do adb -s "$FIRETV" pull "/sdcard/burst_$i.png" "$BURST/" >/dev/null 2>&1 || true; done
adb -s "$FIRETV" shell 'rm -f /sdcard/burst_*.png'
PYTHON="$ROOT/.venv-tools/bin/python"; [ -x "$PYTHON" ] || PYTHON=python3
"$PYTHON" - "$BURST" "$OUT/slideshow-fade.jpg" "$WIDTH" "$SHOT_QUALITY" <<'EOF'
import re, sys
from pathlib import Path
from PIL import Image, ImageChops, ImageStat

burst, out, width, quality = Path(sys.argv[1]), sys.argv[2], int(sys.argv[3]), int(sys.argv[4])
files = sorted(burst.glob("burst_*.png"), key=lambda p: int(re.search(r"(\d+)", p.stem).group(1)))
small = [Image.open(f).convert("L").resize((160, 90)) for f in files]
change = [0.0] + [ImageStat.Stat(ImageChops.difference(small[i], small[i - 1])).mean[0] for i in range(1, len(small))]


def pillarboxed(frame):  # a portrait photo on the wide screen has black bars at the sides: it makes a poor example
    return ImageStat.Stat(frame.crop((0, 0, 6, frame.height))).mean[0] < 12


middle = range(1, len(small) - 1)
wide = [i for i in middle if not any(pillarboxed(small[j]) for j in (i - 1, i, i + 1))] or list(middle)
best = max(wide, key=lambda i: min(change[i], change[i + 1]))
frame = Image.open(files[best]).convert("RGB")
frame.resize((width, round(width * frame.height / frame.width)), Image.LANCZOS).save(out, quality=quality)
print(f"  slideshow-fade.jpg (frame {best + 1} of {len(files)})")
EOF
rm -rf "$BURST"

restart; keys UP RIGHT RIGHT RIGHT RIGHT RIGHT RIGHT RIGHT RIGHT RIGHT SELECT; sleep 3   # Settings
keys DOWN; sleep 1.5; shot settings-photos
keys DOWN DOWN; sleep 1.5; shot settings-screensaver
adb -s "$FIRETV" shell am force-stop "$PKG"
echo "Done."
