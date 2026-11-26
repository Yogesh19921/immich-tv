"""Mock server plugin: serves short test videos, so video playback paths can be exercised without a real library.

`GET /api/assets/{id}/video/playback` answers with one of the clips in tools/mock-immich/testdata/ (generate them once
with `tools/mock-immich/make_test_video.sh`, which needs ffmpeg). The clip depends on the number n shown on the video's
thumbnail (#n: the last group of the asset id, read as hex), so a grid of videos shows every kind of video the player has
to cope with:

    n % 5 == 0  test.mp4             landscape 640x360
    n % 5 == 1  portrait.mp4         portrait 720x1280, stored upright
    n % 5 == 2  portrait-rot90.mp4   portrait as phones store it: 1280x720 pixels + "rotate 90" flag
    n % 5 == 3  portrait-rot270.mp4  the same with a "rotate 270" flag
    n % 5 == 4  anamorphic.mp4       960x720 pixels with a 4:3 pixel aspect ratio (16:9 on screen)

A missing clip falls back to test.mp4; without that the route answers 404. Supports HTTP Range requests like the real
server.
"""
from pathlib import Path

TESTDATA = Path(__file__).resolve().parent / "testdata"
CLIPS = ["test.mp4", "portrait.mp4", "portrait-rot90.mp4", "portrait-rot270.mp4", "anamorphic.mp4"]


def clip_for(asset_id):
    """The clip for an asset id: by the number n of the asset (see the module docstring)."""
    try:
        n = int(asset_id.rsplit("-", 1)[-1], 16)
    except ValueError:
        n = 0
    chosen = TESTDATA / CLIPS[n % len(CLIPS)]
    return chosen if chosen.exists() else TESTDATA / CLIPS[0]


def install(server):
    @server.route("GET", r"/api/assets/([^/]+)/video/playback")
    def _video(h, m, q, b):
        video = clip_for(m.group(1))
        if not video.exists() or m.group(1) not in server.DATA.assets:
            return (404, {"message": "no test video (run tools/mock-immich/make_test_video.sh)", "statusCode": 404})
        data = video.read_bytes()
        rng = h.headers.get("Range")
        if rng and rng.startswith("bytes="):
            start_s, _, end_s = rng[6:].partition("-")
            start = int(start_s or 0)
            end = min(int(end_s), len(data) - 1) if end_s else len(data) - 1
            chunk = data[start:end + 1]
            return (206, chunk, "video/mp4", {
                "Content-Range": f"bytes {start}-{start + len(chunk) - 1}/{len(data)}",
                "Accept-Ranges": "bytes",
            })
        return (200, data, "video/mp4", {"Accept-Ranges": "bytes"})
