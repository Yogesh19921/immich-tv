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
# SILENT=1 leaves the audio out (for tests at night); the clips are otherwise identical. (The silent case still has an
# audio *input*, which -an drops: an empty array would be an unbound variable for bash 3.2, the one macOS ships.)
if [ "${SILENT:-0}" = 1 ]; then
  AUDIO=(-f lavfi -i "anullsrc=r=44100:cl=mono")
  AENC=(-an)
else
  AUDIO=(-f lavfi -i "sine=frequency=440:duration=6")
  AENC=(-c:a aac -b:a 64k -shortest)
fi
ENC=(-c:v libx264 -preset veryfast -pix_fmt yuv420p -profile:v main "${AENC[@]}" -movflags +faststart)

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

# HEVC, the codec of most phone originals (iPhone, many Android phones).
"$FFMPEG" -y -loglevel error \
  -f lavfi -i "testsrc2=size=1280x720:rate=24:duration=6" "${AUDIO[@]}" \
  -c:v libx265 -preset ultrafast -pix_fmt yuv420p -tag:v hvc1 -x265-params log-level=error \
  "${AENC[@]}" -movflags +faststart "$HERE/testdata/hevc-landscape.mp4"

# sideways <output> <upright size> <seconds> <video encoder options...>: a portrait picture the way phones store it (turned
# in the pixels, plus a "rotate 90" flag in the container), made in two steps like portrait-rot90.mp4 above.
sideways() {
  local out="$1" size="$2" secs="$3"
  shift 3
  "$FFMPEG" -y -loglevel error -f lavfi -i "testsrc2=size=$size:rate=24:duration=$secs" "${AUDIO[@]}" \
    -vf "transpose=2" "$@" "${AENC[@]}" -movflags +faststart "$HERE/testdata/.sideways.mp4"
  "$FFMPEG" -y -loglevel error -display_rotation:v:0 -90 -i "$HERE/testdata/.sideways.mp4" \
    -c copy -movflags +faststart "$out"
  rm -f "$HERE/testdata/.sideways.mp4"
}

# HEVC 8-bit and HEVC Main 10 with HLG colours (what an iPhone records), both flagged as portrait.
sideways "$HERE/testdata/hevc-rot90.mp4" 720x1280 6 \
  -c:v libx265 -preset ultrafast -pix_fmt yuv420p -tag:v hvc1 -x265-params log-level=error
sideways "$HERE/testdata/hevc10-hlg-rot90.mp4" 720x1280 6 \
  -c:v libx265 -preset ultrafast -pix_fmt yuv420p10le -profile:v main10 -tag:v hvc1 \
  -x265-params "log-level=error:colorprim=bt2020:transfer=arib-std-b67:colormatrix=bt2020nc"

# 4K (3840x2160 pixels) portrait clips, what a phone's 4K mode stores, H.264 and HEVC (3 s each, small).
sideways "$HERE/testdata/uhd-rot90.mp4" 2160x3840 3 \
  -c:v libx264 -preset veryfast -crf 28 -pix_fmt yuv420p -profile:v high
sideways "$HERE/testdata/uhd-hevc-rot90.mp4" 2160x3840 3 \
  -c:v libx265 -preset ultrafast -crf 30 -pix_fmt yuv420p -tag:v hvc1 -x265-params log-level=error

ls "$HERE/testdata"/*.mp4
