#!/usr/bin/env python3
"""Downloads short, SILENT samples of real phone videos from the public Immich demo server into
tools/mock-immich/testdata/real-*.mp4, for the mock server's video route (see routes_video.py and `/__clip`).

Why: synthetic clips cannot show how a device copes with what phones really record (HEVC Main 10 HLG from an iPhone,
4K from a Pixel, a "rotate 90" flag in the container). The samples are cut with `-c copy`, so the stream, its codec
and its rotation flag are exactly the ones on the server; only the audio is dropped (tests at night) and the length cut.

Read-only use of the shared demo server (a login and a few GETs). The clips are picked by their metadata, not by id,
because the demo is reset from time to time. Needs ffmpeg (on PATH, or the imageio-ffmpeg package in .venv-tools).

    python3 tools/mock-immich/fetch_demo_clips.py [seconds-per-clip=5]
"""
import json
import shutil
import subprocess
import sys
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
OUT = HERE / "testdata"
BASE = "https://demo.immich.app/api"


def ffmpeg_exe():
    found = shutil.which("ffmpeg")
    if found:
        return found
    venv_python = HERE.parent.parent / ".venv-tools" / "bin" / "python"
    if venv_python.exists():
        out = subprocess.run([str(venv_python), "-c", "import imageio_ffmpeg; print(imageio_ffmpeg.get_ffmpeg_exe())"],
                             capture_output=True, text=True)
        if out.returncode == 0:
            return out.stdout.strip()
    sys.exit("ffmpeg not found (pip install imageio-ffmpeg into .venv-tools)")


def call(path, body=None, token=None):
    request = urllib.request.Request(
        BASE + path,
        data=json.dumps(body).encode() if body is not None else None,
        headers={"Content-Type": "application/json", **({"Authorization": "Bearer " + token} if token else {})},
    )
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.load(response)


# name -> what to look for: (make, mime type contains, orientation values, exif width, exif height)
WANTED = {
    "real-iphone-hevc-portrait": dict(make="Apple", mime="quicktime", orientation={"6", "8"}),
    "real-pixel-4k-portrait": dict(make="Google", orientation={"6", "8"}, width=3840),
    "real-pixel-4k-landscape": dict(make="Google", orientation={"1"}, width=3840),
    "real-portrait-native": dict(orientation={"1"}, tall=True),
    "real-landscape-1080": dict(orientation={"1"}, width=1920, no_make=True),
}


def matches(asset, want):
    exif = asset.get("exifInfo") or {}
    width, height = exif.get("exifImageWidth") or 0, exif.get("exifImageHeight") or 0
    if "make" in want and exif.get("make") != want["make"]:
        return False
    if want.get("no_make") and exif.get("make"):
        return False
    if "mime" in want and want["mime"] not in (asset.get("originalMimeType") or ""):
        return False
    if "orientation" in want and str(exif.get("orientation")) not in want["orientation"]:
        return False
    if "width" in want and width != want["width"]:
        return False
    if want.get("tall") and not height > width:
        return False
    return True


def main():
    seconds = sys.argv[1] if len(sys.argv) > 1 else "5"
    ffmpeg = ffmpeg_exe()
    OUT.mkdir(exist_ok=True)
    token = call("/auth/login", {"email": "demo@immich.app", "password": "demo"})["accessToken"]
    videos = call("/search/metadata", {"type": "VIDEO", "size": 100, "page": 1, "withExif": True,
                                       "visibility": "timeline"}, token)["assets"]["items"]
    for name, want in WANTED.items():
        asset = next((a for a in videos if matches(a, want)), None)
        if asset is None:
            print(f"{name}: no matching video on the demo server right now, skipped")
            continue
        target = OUT / f"{name}.mp4"
        # The original file (not the server's 720p transcode): that is what carries the phone's codec and rotation flag.
        command = [ffmpeg, "-y", "-loglevel", "error", "-headers", f"Authorization: Bearer {token}\r\n",
                   "-i", f"{BASE}/assets/{asset['id']}/original", "-t", seconds, "-map", "0:v:0", "-c", "copy", "-an",
                   "-movflags", "+faststart", str(target)]
        result = subprocess.run(command, capture_output=True, text=True)
        status = "ok" if result.returncode == 0 else f"FAILED: {result.stderr.strip()[-200:]}"
        print(f"{name}: {asset.get('originalFileName')} ({(asset.get('exifInfo') or {}).get('model')}) -> {status}")


if __name__ == "__main__":
    main()
