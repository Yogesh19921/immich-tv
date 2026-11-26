"""Mock server plugin: serves a short test video, so video playback paths can be exercised without a real library.

`GET /api/assets/{id}/video/playback` answers with tools/mock-immich/testdata/test.mp4 (generate it once with
`tools/mock-immich/make_test_video.sh`, which needs ffmpeg). Without the file the route answers 404.
Supports HTTP Range requests like the real server.
"""
from pathlib import Path

VIDEO = Path(__file__).resolve().parent / "testdata" / "test.mp4"


def install(server):
    @server.route("GET", r"/api/assets/([^/]+)/video/playback")
    def _video(h, m, q, b):
        if not VIDEO.exists() or m.group(1) not in server.DATA.assets:
            return (404, {"message": "no test video (run tools/mock-immich/make_test_video.sh)", "statusCode": 404})
        data = VIDEO.read_bytes()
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
