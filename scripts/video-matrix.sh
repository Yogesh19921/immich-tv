#!/usr/bin/env bash
# Plays test clips on the Fire TV and records what happens, to check how videos of every kind are shaped on screen.
#   scripts/video-matrix.sh hevc-rot90.mp4 real-iphone-hevc-portrait.mp4 ...
# For each clip (a file in tools/mock-immich/testdata/, see make_test_video.sh and fetch_demo_clips.py):
#   - tells the mock server to play that clip for every video (/__clip),
#   - starts the test build fresh, opens the Videos tab, the first video, and plays it,
#   - saves a screenshot, the player's own report (adb logcat -s PlayerInfo) and the geometry of the video layer
#     that SurfaceFlinger composes, into $OUT (default: a temp dir, printed at the end).
# Needs: the mock server running (/usr/bin/python3 tools/mock-immich/server.py), the perf build (scripts/deploy.sh perf)
# signed in to it (server <mac-ip>:2283), and a Fire TV that may be woken up. The mock's default clips come back at the end.
# Env: MOCK (default http://<mac-ip>:2283), PKG (default app.immichtv.perf), OUT, WAIT_PLAY (seconds, default 5),
#      MODE=slideshow to play the clips in the slideshow instead of the player (no PlayerInfo line then).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=scripts/env.sh
source "$ROOT/scripts/env.sh"
require_firetv

PKG="${PKG:-app.immichtv.perf}"
MAC_IP="$(ipconfig getifaddr en0 2>/dev/null || ipconfig getifaddr en1 2>/dev/null || echo 127.0.0.1)"
MOCK="${MOCK:-http://$MAC_IP:2283}"
OUT="${OUT:-$(mktemp -d /tmp/video-matrix.XXXXXX)}"
mkdir -p "$OUT"
WAIT_PLAY="${WAIT_PLAY:-5}"
[ "$#" -gt 0 ] || { echo "usage: $0 <clip.mp4> [more clips...]" >&2; exit 2; }

A=(adb -s "$FIRETV")
adb connect "$FIRETV" >/dev/null
trap 'curl -s -m 3 -X POST "$MOCK/__clip" >/dev/null || true' EXIT

for clip in "$@"; do
  echo "=== $clip"
  curl -s -m 5 -X POST "$MOCK/__clip?name=$clip" >/dev/null
  "$ROOT/scripts/keys.sh" WAKE >/dev/null 2>&1 || true
  "${A[@]}" logcat -c
  "${A[@]}" shell am force-stop "$PKG"
  "${A[@]}" shell am start -n "$PKG/app.immichtv.MainActivity" >/dev/null
  sleep 8
  KEY_DELAY=0.5 "$ROOT/scripts/keys.sh" UP RIGHT RIGHT SELECT   # the Videos tab
  sleep 4
  # TILE=n opens the n-th video of the grid (0 = first) instead of the first one; the mock's #n videos are vertical or
  # landscape by n % 10 (see routes_video.py), e.g. TILE=1 is #18, a vertical one.
  for ((tile = 0; tile < ${TILE:-0}; tile++)); do KEY_DELAY=0.4 "$ROOT/scripts/keys.sh" RIGHT; done
  KEY_DELAY=0.5 "$ROOT/scripts/keys.sh" SELECT                    # the first video opens in the viewer
  sleep 3
  if [ "${MODE:-player}" = slideshow ]; then
    # Options panel (Up) > Slideshow (second entry): the slideshow plays the Videos list from this video on.
    KEY_DELAY=0.5 "$ROOT/scripts/keys.sh" UP
    sleep 1.5
    KEY_DELAY=0.5 "$ROOT/scripts/keys.sh" DOWN SELECT
  else
    KEY_DELAY=0.5 "$ROOT/scripts/keys.sh" SELECT                  # play it
  fi
  sleep "$WAIT_PLAY"
  "$ROOT/scripts/screenshot.sh" "$OUT/$clip.jpg" >/dev/null || echo "(no screenshot)"
  "${A[@]}" logcat -d -s PlayerInfo:I | tail -1 | sed 's/^.*PlayerInfo: //' | tee "$OUT/$clip.info"
  # The decoder's own view of the stream (width/height of its output, before any rotation of the layer).
  "${A[@]}" logcat -d | grep -E "updateFormatChanged" | tail -1 | sed 's/^.*updateFormatChanged/decoder output:/' | tee -a "$OUT/$clip.info" || true
  # Where SurfaceFlinger puts the video (the app's SurfaceView layer): the layer's position and size on the 1920x1080 UI,
  # the decoder buffer's crop and the buffer transform (4 = turned 90 degrees by the compositor), and the hardware
  # composer's frame on the 4K display. These differ from the screenshot's story if a vendor video path misplaces it.
  "${A[@]}" shell dumpsys SurfaceFlinger | tr -d '\r' > "$OUT/$clip.sf"
  {
    grep -A12 "^+ Layer .*(SurfaceView - $PKG" "$OUT/$clip.sf" | grep -E "layerStack=|activeBuffer|mCurrentCrop" \
      | sed -E 's/^ +//; s/, finalCrop=.*(isOpaque)/, \1/; s/, alpha.*//' | head -3 || true
    sed -n '/HWC layers:/,/h\/w composer state/p' "$OUT/$clip.sf" | grep -A1 "SurfaceView - $PKG" | tail -1 \
      | sed -E 's/^ +/hwc: /; s/ +/ /g' || true
    # A TextureView has no layer of its own (the video is drawn into the app's window), so nothing is listed then.
  } | tee "$OUT/$clip.layer" || true
  KEY_DELAY=0.4 "$ROOT/scripts/keys.sh" BACK BACK >/dev/null 2>&1 || true
done
echo "saved to $OUT"
