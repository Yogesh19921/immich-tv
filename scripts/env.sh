#!/usr/bin/env bash
# Source this file: `source scripts/env.sh`. Sets up JAVA_HOME (JDK 17) and ANDROID_HOME for Gradle.
# The default system JDK on this machine (27) is newer than AGP/Kotlin support, so JDK 17 is pinned.

if [ -z "${JAVA_HOME:-}" ] || ! "$JAVA_HOME/bin/java" -version 2>&1 | grep -q 'version "17'; then
  for candidate in \
    "/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home" \
    "/usr/local/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home" \
    "$(/usr/libexec/java_home -v 17 2>/dev/null || true)"; do
    if [ -n "$candidate" ] && [ -x "$candidate/bin/java" ]; then
      export JAVA_HOME="$candidate"
      break
    fi
  done
fi
if [ -z "${JAVA_HOME:-}" ] || [ ! -x "$JAVA_HOME/bin/java" ]; then
  echo "JDK 17 not found. Install with: brew install openjdk@17" >&2
  return 1 2>/dev/null || exit 1
fi

if [ -z "${ANDROID_HOME:-}" ]; then
  for candidate in \
    "/opt/homebrew/share/android-commandlinetools" \
    "$HOME/Library/Android/sdk"; do
    if [ -d "$candidate/platforms" ]; then
      export ANDROID_HOME="$candidate"
      break
    fi
  done
fi
export ANDROID_SDK_ROOT="${ANDROID_HOME:-}"
export PATH="$JAVA_HOME/bin:${ANDROID_HOME:-/nonexistent}/platform-tools:/opt/homebrew/bin:$PATH"

# ---- Fire TV used for on-device testing -------------------------------------------------------
# Machine-specific settings live in scripts/local.env, which is not committed (copy scripts/local.env.example):
#   FIRETV_IP=192.168.1.50     the Fire TV's address (Settings > My Fire TV > About > Network)
#   FIRETV_PORT=5555           optional; 5555 is the Fire TV's ADB port
# The same variables from the environment win over the file, and FIRETV=host:port wins over both.
_immichtv_keep_firetv="${FIRETV:-}"
_immichtv_keep_ip="${FIRETV_IP:-}"
_immichtv_keep_port="${FIRETV_PORT:-}"
_immichtv_scripts_dir="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")" && pwd)"
if [ -f "$_immichtv_scripts_dir/local.env" ]; then
  # shellcheck source=/dev/null
  . "$_immichtv_scripts_dir/local.env"
fi
[ -z "$_immichtv_keep_firetv" ] || FIRETV="$_immichtv_keep_firetv"
[ -z "$_immichtv_keep_ip" ] || FIRETV_IP="$_immichtv_keep_ip"
[ -z "$_immichtv_keep_port" ] || FIRETV_PORT="$_immichtv_keep_port"
export FIRETV_PORT="${FIRETV_PORT:-5555}"
export FIRETV="${FIRETV:-${FIRETV_IP:+$FIRETV_IP:$FIRETV_PORT}}"
unset _immichtv_keep_firetv _immichtv_keep_ip _immichtv_keep_port _immichtv_scripts_dir

# The scripts that talk to the device call this first; building and running the tests need no device.
require_firetv() {
  if [ -z "${FIRETV:-}" ]; then
    echo "No Fire TV address: set FIRETV_IP in scripts/local.env (see scripts/local.env.example) or run with FIRETV=host:port." >&2
    exit 1
  fi
}
