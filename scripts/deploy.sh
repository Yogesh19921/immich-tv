#!/usr/bin/env bash
# Build, install and launch the app on the Fire TV.
#   scripts/deploy.sh            # debug build
#   scripts/deploy.sh release    # R8-minified build (signed with the debug key unless keystore.properties exists)
#   scripts/deploy.sh perf       # release-like build that keeps the debug screens, for profiling
# Environment: FIRETV_IP in scripts/local.env (or FIRETV=host:port, see scripts/env.sh), NO_LAUNCH=1 to skip launching,
# NO_AOT=1 to skip the ahead-of-time compile step.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=scripts/env.sh
source "$ROOT/scripts/env.sh"
require_firetv

VARIANT="${1:-debug}"
case "$VARIANT" in
  debug)   TASK=":app:installDebug";   PKG="app.immichtv.debug" ;;
  release) TASK=":app:installRelease"; PKG="app.immichtv" ;;
  perf)    TASK=":app:installPerf";    PKG="app.immichtv.perf" ;;
  *) echo "usage: $0 [debug|release|perf]" >&2; exit 2 ;;
esac

adb connect "$FIRETV" >/dev/null
if ! adb -s "$FIRETV" get-state >/dev/null 2>&1; then
  echo "Fire TV $FIRETV is not reachable over ADB." >&2
  exit 1
fi

# AGP installs to the device named by ANDROID_SERIAL.
ANDROID_SERIAL="$FIRETV" "$ROOT/gradlew" -p "$ROOT" "$TASK"

# Fire OS 6 (Android 7.1) installs adb-delivered apps as "interpret-only" and compiles them lazily
# (idle + charging) at best. Compose is dramatically smoother when fully compiled ahead of time.
# Set NO_AOT=1 to skip.
if [ "${NO_AOT:-0}" != "1" ]; then
  adb -s "$FIRETV" shell cmd package compile -m speed -f "$PKG" >/dev/null 2>&1 \
    && echo "AOT-compiled $PKG (compilation_filter=speed)" \
    || echo "AOT compile skipped (not supported on this device)"
fi

if [ "${NO_LAUNCH:-0}" != "1" ]; then
  adb -s "$FIRETV" shell am force-stop "$PKG" >/dev/null 2>&1 || true
  adb -s "$FIRETV" shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  echo "Launched $PKG on $FIRETV"
fi
