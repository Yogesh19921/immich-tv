#!/usr/bin/env bash
# Capture the Fire TV screen to a downscaled JPEG (the device renders 3840x2160 PNGs).
#   scripts/screenshot.sh /tmp/shot.jpg [max-width]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=scripts/env.sh
source "$ROOT/scripts/env.sh"

OUT="${1:?usage: screenshot.sh <out.jpg> [max-width]}"
WIDTH="${2:-960}"
TMP="$(mktemp -t firetv-shot).png"
trap 'rm -f "$TMP"' EXIT

adb connect "$FIRETV" >/dev/null
adb -s "$FIRETV" exec-out screencap -p >"$TMP"
sips -Z "$WIDTH" -s format jpeg -s formatOptions 60 "$TMP" --out "$OUT" >/dev/null
echo "$OUT"
