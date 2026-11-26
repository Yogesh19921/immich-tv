#!/usr/bin/env bash
# Generates the 6 s H.264 + AAC test clips in tools/mock-immich/testdata/ for the mock server's video route: a landscape one,
# portrait ones (upright, and sideways with a rotation flag like phones store them) and one with non-square pixels.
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
ENC=(-c:v libx264 -preset veryfast -pix_fmt yuv420p -profile:v main -c:a aac -b:a 64k -movflags +faststart -shortest)
AUDIO=(-f lavfi -i "sine=frequency=440:duration=6")

# Plain landscape (the default clip for every video).
"$FFMPEG" -y -loglevel error \
  -f lavfi -i "testsrc2=size=640x360:rate=24:duration=6" "${AUDIO[@]}" \
  "${ENC[@]}" "$HERE/testdata/test.mp4"

# Portrait, stored upright (720x1280, no rotation flag).
"$FFMPEG" -y -loglevel error \
  -f lavfi -i "testsrc2=size=720x1280:rate=24:duration=6" "${AUDIO[@]}" \
  "${ENC[@]}" "$HERE/testdata/portrait.mp4"

# How phones store portrait clips: sideways pixels (1280x720) plus a "rotate" flag in the container. The picture shown
# is the same upright 720x1280 portrait as portrait.mp4, but only if the player applies the flag. Made in two steps
# because ffmpeg bakes a rotation into the pixels when it re-encodes: first the sideways pixels, then the flag.
for deg in 90 270; do
  if [ "$deg" = 90 ]; then TRANSPOSE=2; FLAG=-90; else TRANSPOSE=1; FLAG=90; fi
  "$FFMPEG" -y -loglevel error \
    -f lavfi -i "testsrc2=size=720x1280:rate=24:duration=6" "${AUDIO[@]}" \
    -vf "transpose=$TRANSPOSE" "${ENC[@]}" "$HERE/testdata/.sideways$deg.mp4"
  "$FFMPEG" -y -loglevel error -display_rotation:v:0 "$FLAG" -i "$HERE/testdata/.sideways$deg.mp4" \
    -c copy -movflags +faststart "$HERE/testdata/portrait-rot$deg.mp4"
  rm -f "$HERE/testdata/.sideways$deg.mp4"
done

# Non-square pixels (960x720 stretched to 4:3 by a 4:3 sample aspect ratio = 1280x720 on screen).
"$FFMPEG" -y -loglevel error \
  -f lavfi -i "testsrc2=size=960x720:rate=24:duration=6" "${AUDIO[@]}" \
  -vf "setsar=4/3" "${ENC[@]}" "$HERE/testdata/anamorphic.mp4"

ls "$HERE/testdata"/*.mp4
