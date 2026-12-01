#!/usr/bin/env bash
# Capture the Fire TV screen to a downscaled JPEG (the device renders 3840x2160 PNGs).
#   scripts/screenshot.sh /tmp/shot.jpg [max-width]      (SHOT_QUALITY=1-100, default 60)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=scripts/env.sh
source "$ROOT/scripts/env.sh"
require_firetv

OUT="${1:?usage: screenshot.sh <out.jpg> [max-width]}"
WIDTH="${2:-960}"
TMP="$(mktemp -t firetv-shot).png"
trap 'rm -f "$TMP"' EXIT

adb connect "$FIRETV" >/dev/null

# Never capture anything but our own app: the Fire OS screensaver shows the owner's personal photos.
# Our own dream (ImmichDreamService) is fine: it is reported by the dream manager.
FOCUS="$(adb -s "$FIRETV" shell dumpsys window | grep -m1 mCurrentFocus || true)"
DREAM="$(adb -s "$FIRETV" shell dumpsys dreams | grep -m1 mCurrentDreamName || true)"
case "$FOCUS$DREAM" in
  *app.immichtv*) ;;
  *) echo "refusing to capture: foreground window is not Immich TV (${FOCUS:-unknown})" >&2; exit 3 ;;
esac

adb -s "$FIRETV" exec-out screencap -p >"$TMP"
sips -Z "$WIDTH" -s format jpeg -s formatOptions "${SHOT_QUALITY:-60}" "$TMP" --out "$OUT" >/dev/null
echo "$OUT"
