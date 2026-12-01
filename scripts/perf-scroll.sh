#!/usr/bin/env bash
# Scroll-performance probe for an app already open on the Fire TV.
#   scripts/perf-scroll.sh <package> [key-count=40] [keycode=KEYCODE_DPAD_DOWN] [interval-seconds=0.25]
# Prints cold memory, then jank statistics (dumpsys gfxinfo) and memory after the scroll.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=scripts/env.sh
source "$ROOT/scripts/env.sh"
require_firetv

PKG="${1:?usage: perf-scroll.sh <package> [count] [keycode] [interval]}"
COUNT="${2:-40}"
KEY="${3:-KEYCODE_DPAD_DOWN}"
INTERVAL="${4:-0.25}"

adb connect "$FIRETV" >/dev/null
A=(adb -s "$FIRETV" shell)

mem() {
  "${A[@]}" dumpsys meminfo "$PKG" | tr -d '\r' | grep -E "Java Heap:|Native Heap:|Graphics:|TOTAL PSS:|TOTAL:|Views:|Activities:" | sed -E 's/^ +//' | head -8
}

echo "== memory before =="; mem
"${A[@]}" dumpsys gfxinfo "$PKG" reset >/dev/null 2>&1 || true
echo "== sending $COUNT x $KEY every ${INTERVAL}s =="
"${A[@]}" "for i in \$(seq 1 $COUNT); do input keyevent $KEY; sleep $INTERVAL; done"
sleep 1
echo "== gfxinfo =="
"${A[@]}" dumpsys gfxinfo "$PKG" | tr -d '\r' | grep -E "Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile|99th percentile|Number Missed Vsync|Number High input latency|Number Slow UI thread|Number Slow bitmap uploads|Number Slow issue draw commands|Number Frame deadline missed" | sed -E 's/^ +//'
echo "== memory after =="; mem
