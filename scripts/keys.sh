#!/usr/bin/env bash
# Send remote-control keys to the Fire TV, one per argument, with a short pause between them.
#   scripts/keys.sh DOWN DOWN RIGHT SELECT BACK
# Names: UP DOWN LEFT RIGHT SELECT BACK HOME MENU PLAY FF RW WAKE, or any raw KEYCODE_* / number.
# Set KEY_DELAY (seconds, default 0.45) to slow down or speed up.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=scripts/env.sh
source "$ROOT/scripts/env.sh"

DELAY="${KEY_DELAY:-0.45}"
adb connect "$FIRETV" >/dev/null

for name in "$@"; do
  case "$name" in
    UP) code=KEYCODE_DPAD_UP ;;
    DOWN) code=KEYCODE_DPAD_DOWN ;;
    LEFT) code=KEYCODE_DPAD_LEFT ;;
    RIGHT) code=KEYCODE_DPAD_RIGHT ;;
    SELECT) code=KEYCODE_DPAD_CENTER ;;
    BACK) code=KEYCODE_BACK ;;
    HOME) code=KEYCODE_HOME ;;
    MENU) code=KEYCODE_MENU ;;
    PLAY) code=KEYCODE_MEDIA_PLAY_PAUSE ;;
    FF) code=KEYCODE_MEDIA_FAST_FORWARD ;;
    RW) code=KEYCODE_MEDIA_REWIND ;;
    WAKE) code=KEYCODE_WAKEUP ;;
    *) code="$name" ;;
  esac
  adb -s "$FIRETV" shell input keyevent "$code"
  sleep "$DELAY"
done
