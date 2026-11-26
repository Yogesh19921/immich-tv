#!/usr/bin/env bash
# Generates tools/mock-immich/testdata/test.mp4 (a 6 s H.264 + AAC clip) for the mock server's video route.
# Needs ffmpeg: either one on PATH or the static binary of the imageio-ffmpeg package in the tools venv
#   .venv-tools/bin/pip install imageio-ffmpeg
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"

FFMPEG="$(command -v ffmpeg || true)"
if [ -z "$FFMPEG" ] && [ -x "$ROOT/.venv-tools/bin/python" ]; then
  FFMPEG="$("$ROOT/.venv-tools/bin/python" -c 'import imageio_ffmpeg; print(imageio_ffmpeg.get_ffmpeg_exe())' 2>/dev/null || true)"
fi
[ -n "$FFMPEG" ] || { echo "ffmpeg not found (pip install imageio-ffmpeg into .venv-tools)" >&2; exit 1; }

mkdir -p "$HERE/testdata"
"$FFMPEG" -y -loglevel error \
  -f lavfi -i "testsrc2=size=640x360:rate=24:duration=6" \
  -f lavfi -i "sine=frequency=440:duration=6" \
  -c:v libx264 -preset veryfast -pix_fmt yuv420p -profile:v main \
  -c:a aac -b:a 64k -movflags +faststart -shortest \
  "$HERE/testdata/test.mp4"
echo "$HERE/testdata/test.mp4"
