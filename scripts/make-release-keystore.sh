#!/usr/bin/env bash
# Creates a release signing key for Immich TV and the git-ignored keystore.properties that the Gradle build reads.
#   scripts/make-release-keystore.sh
# The key lives outside the repository (~/.android/immichtv-release.jks, override with KEYSTORE=...) with a random
# password that is only stored in keystore.properties (git-ignored). Keep a backup of both files: an app signed with
# a different key cannot update an installed one, you would have to uninstall it first (and lose its settings).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=scripts/env.sh
source "$ROOT/scripts/env.sh"

STORE="${KEYSTORE:-$HOME/.android/immichtv-release.jks}"
PROPS="$ROOT/keystore.properties"
ALIAS="immichtv"

if [ -f "$PROPS" ]; then
  echo "keystore.properties already exists; not overwriting it." >&2
  exit 0
fi
if [ -f "$STORE" ]; then
  echo "$STORE exists but keystore.properties does not: its password is unknown. Move the key away or write keystore.properties by hand." >&2
  exit 1
fi

mkdir -p "$(dirname "$STORE")"
PASS="$(LC_ALL=C tr -dc 'A-Za-z0-9' </dev/urandom | head -c 24)"
keytool -genkeypair -v -keystore "$STORE" -storetype PKCS12 -alias "$ALIAS" -keyalg RSA -keysize 4096 \
  -validity 10000 -storepass "$PASS" -keypass "$PASS" \
  -dname "CN=Immich TV (unofficial), O=Personal use" >/dev/null

umask 077
cat >"$PROPS" <<EOF
storeFile=$STORE
storePassword=$PASS
keyAlias=$ALIAS
keyPassword=$PASS
EOF
echo "Created $STORE and $PROPS"
echo "Back both up. Release builds are signed with this key from now on."
