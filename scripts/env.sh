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

# Fire TV used for on-device testing (override with FIRETV=host:port).
export FIRETV="${FIRETV:-10.10.0.99:5555}"
