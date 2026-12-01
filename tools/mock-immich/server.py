#!/usr/bin/env python3
"""A small fake Immich server, so the Fire TV app's write actions can be exercised without touching a real
library (the public demo server is a shared sandbox: read-only).

    /usr/bin/python3 tools/mock-immich/server.py [--port 2283]

Use Apple's /usr/bin/python3 (standard library only): the macOS application firewall lets it accept
connections from the TV, while a Homebrew Python is silently blocked. Then sign in on the TV with the
server address http://<this-mac-ip>:2283 and any email/password (demo@immich.app / demo also works).
State lives in memory; POST /__reset restores the initial data.

Test hooks (not part of Immich):
    GET  /__log             every API request so far: method, path, query, body
    POST /__reset           back to the initial data and an empty log
    POST /__expire          make the current token invalid (every API call answers 401)
    POST /__fail?prefix=/api/albums&status=500&count=2   fail the next N matching requests
    POST /__delay?ms=800    add latency to every API response
    POST /__clip?name=hevc-rot90.mp4   play this test clip (a file in testdata/) for every video, until /__reset;
                                       without a name: back to one clip per video (see routes_video.py)
"""
import argparse
import colorsys
import datetime as dt
import json
import random
import re
import struct
import sys
import threading
import time
import uuid
import zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

ROOT = Path(__file__).resolve().parents[2]
FIXTURES = ROOT / "core" / "src" / "test" / "resources" / "fixtures"

ME_ID = "6bbe2767-7851-461a-aa2d-afbd3460aa85"
PARTNER_ID = "0f1d6a52-3b8e-4f0a-9c11-7a6e5b4c3d21"
TOKEN = "mock-access-token"
PIN = "1234"
THUMBHASH = "iSgCBIBT1VSPlVqIp5lSnyj1eQ=="

USERS = {
    ME_ID: {
        "id": ME_ID, "email": "demo@immich.app", "name": "Jane Doe", "profileImagePath": "",
        "avatarColor": "yellow", "profileChangedAt": "2026-01-20T15:13:30.207Z",
    },
    PARTNER_ID: {
        "id": PARTNER_ID, "email": "alex@example.com", "name": "Alex Partner", "profileImagePath": "",
        "avatarColor": "blue", "profileChangedAt": "2026-01-20T15:13:30.207Z",
    },
}

CITIES = [
    ("Berlin", "Berlin", "Germany", 52.52, 13.405),
    ("Paris", "Île-de-France", "France", 48.8566, 2.3522),
    ("Rome", "Lazio", "Italy", 41.9028, 12.4964),
    ("Oslo", "Oslo", "Norway", 59.9139, 10.7522),
    ("Lisbon", "Lisbon", "Portugal", 38.7223, -9.1393),
    ("Tokyo", "Tokyo", "Japan", 35.6762, 139.6503),
]
PEOPLE_NAMES = ["Mia", "Noah", "Ava", "", ""]  # the last two are unnamed


def iso(d: dt.datetime, ms: bool = True) -> str:
    return d.strftime("%Y-%m-%dT%H:%M:%S") + (".000Z" if ms else "")


def fixture(name):
    return json.loads((FIXTURES / name).read_text())


class Data:
    """All mutable server state."""

    def __init__(self):
        rnd = random.Random(7)
        base = dt.datetime(2025, 4, 28, 12, 0, 0)
        self.assets = {}
        self.order = []
        for i in range(180):
            taken = base - dt.timedelta(days=i * 3 + rnd.randint(0, 2), hours=rnd.randint(0, 9))
            w, h = rnd.choice([(4032, 3024), (3024, 4032), (1920, 1080), (3000, 2000)])
            if i % 13 == 5:
                # Videos are vertical or landscape like the test clip of the same number (see routes_video.py), so the
                # ratio the timeline reports matches what plays.
                w, h = (1080, 1920) if i % 10 in (1, 2, 3, 6, 7, 8, 9) else (1920, 1080)
            city = CITIES[i % len(CITIES)]
            aid = str(uuid.UUID(int=0xA5E700000000000000000000 + i))
            self.assets[aid] = {
                "id": aid, "index": i, "video": i % 13 == 5, "taken": taken, "w": w, "h": h,
                "created": base + dt.timedelta(days=i % 40, minutes=i),
                "favorite": i % 9 == 2,
                "visibility": "archive" if i in (7, 31, 77) else ("locked" if i in (120, 121) else "timeline"),
                "trashed": i in (50, 51), "deleted": False, "city": city, "tags": [],
                "people": [str(uuid.UUID(int=0x9E0000000000000000000000 + (i % 5)))] if i % 4 != 3 else [],
                "description": "", "live": None, "stack": None,
            }
            self.order.append(aid)
        self.people = {}
        for p in range(5):
            pid = str(uuid.UUID(int=0x9E0000000000000000000000 + p))
            self.people[pid] = {"id": pid, "name": PEOPLE_NAMES[p], "hidden": False, "favorite": False, "birth": None}
        ids = self.order
        self.albums = {}
        self._album("Holiday", ME_ID, [a for a in ids if self.assets[a]["index"] < 40], [], "Summer trip")
        self._album("City", ME_ID, [a for a in ids if 40 <= self.assets[a]["index"] < 80], [], "")
        self._album("Family", PARTNER_ID, [a for a in ids if 80 <= self.assets[a]["index"] < 100], [(ME_ID, "viewer")], "Shared with you")
        self._album("Empty album", ME_ID, [], [], "")
        self.tags = {}
        self.shared_links = {}
        self.partners = {PARTNER_ID: {"inTimeline": True}}
        self.activities = []
        self.pin_set = True
        self.elevated = False
        self.token_valid = True
        self.delay_ms = 0
        self.fail_rules = []
        self.log = []

    def _album(self, name, owner, asset_ids, members, description):
        aid = str(uuid.uuid4())
        self.albums[aid] = {
            "id": aid, "name": name, "owner": owner, "assetIds": list(asset_ids), "members": members,
            "description": description, "created": dt.datetime(2026, 1, 22, 11, 37, 44), "activity": True,
        }
        return aid


DATA = Data()

# Plugins append callables taking a fresh Data to seed their own state; they run at startup and after /__reset.
RESET_HOOKS = []


def reset_data():
    global DATA
    DATA = Data()
    for hook in RESET_HOOKS:
        hook(DATA)


LOCK = threading.RLock()


# ---- DTO builders -----------------------------------------------------------------------------

def user_dto(uid):
    return dict(USERS[uid])


def person_dto(p):
    return {
        "id": p["id"], "name": p["name"], "birthDate": p["birth"], "thumbnailPath": "", "isHidden": p["hidden"],
        "isFavorite": p["favorite"], "updatedAt": "2026-11-25T23:01:06.848879+00:00",
    }


def asset_dto(a, with_exif=True):
    city, state, country, lat, lon = a["city"]
    taken = a["taken"]
    dto = {
        "id": a["id"], "createdAt": iso(a["created"]), "ownerId": ME_ID, "owner": user_dto(ME_ID), "libraryId": None,
        "type": "VIDEO" if a["video"] else "IMAGE", "originalPath": f"/data/upload/{a['id']}.jpg",
        "originalFileName": f"IMG_{a['index']:04d}.{'mp4' if a['video'] else 'jpg'}",
        "originalMimeType": "video/mp4" if a["video"] else "image/jpeg", "thumbhash": THUMBHASH,
        "fileCreatedAt": iso(taken), "fileModifiedAt": iso(taken), "localDateTime": iso(taken), "updatedAt": iso(a["created"]),
        "isFavorite": a["favorite"], "isArchived": a["visibility"] == "archive", "isTrashed": a["trashed"],
        "visibility": a["visibility"], "duration": 12000 if a["video"] else None,
        "livePhotoVideoId": a["live"], "tags": [tag_dto(DATA.tags[t]) for t in a["tags"] if t in DATA.tags],
        "people": [person_dto(DATA.people[p]) for p in a["people"] if p in DATA.people],
        "checksum": "0E8xbDaUfp8ztkRksmhC9lB7C5c=", "stack": stack_dto(a), "isOffline": False, "hasMetadata": True,
        "duplicateId": None, "resized": True, "width": a["w"], "height": a["h"], "isEdited": False,
    }
    if with_exif:
        dto["exifInfo"] = {
            "make": "Google", "model": "Pixel 4a", "exifImageWidth": a["w"], "exifImageHeight": a["h"],
            "fileSizeInByte": 2_000_000 + a["index"] * 1234, "orientation": "1", "dateTimeOriginal": iso(taken),
            "modifyDate": iso(taken), "timeZone": "UTC+1", "lensModel": "Pixel 4a back camera 4.38mm f/1.7",
            "fNumber": 1.7, "focalLength": 4.38, "iso": 50 + a["index"], "exposureTime": "1/120", "latitude": lat,
            "longitude": lon, "city": city, "state": state, "country": country, "description": a["description"],
            "projectionType": None, "rating": None,
        }
    return dto


def stack_dto(a):
    if not a["stack"]:
        return None
    members = [x for x in DATA.assets.values() if x["stack"] == a["stack"]]
    primary = min(members, key=lambda x: x["index"])
    return {"id": a["stack"], "primaryAssetId": primary["id"], "assetCount": len(members)}


def tag_dto(t):
    return {"id": t["id"], "name": t["name"], "value": t["name"], "createdAt": "2026-01-20T15:51:49.931Z", "updatedAt": "2026-01-20T15:51:50.075Z"}


def album_dto(al):
    assets = [DATA.assets[i] for i in al["assetIds"] if i in DATA.assets and not DATA.assets[i]["deleted"]]
    dates = sorted(a["taken"] for a in assets)
    users = [{"user": user_dto(al["owner"]), "role": "owner"}]
    for uid, role in al["members"]:
        users.append({"user": user_dto(uid), "role": role})
    users.sort(key=lambda e: 0 if e["role"] == "owner" else (1 if e["user"]["id"] == ME_ID else 2))
    return {
        "albumName": al["name"], "description": al["description"],
        "albumThumbnailAssetId": assets[0]["id"] if assets else None, "createdAt": iso(al["created"]),
        "updatedAt": iso(al["created"]), "id": al["id"], "albumUsers": users, "shared": bool(al["members"]),
        "hasSharedLink": False, "startDate": iso(dates[0]) if dates else None, "endDate": iso(dates[-1]) if dates else None,
        "assetCount": len(assets), "isActivityEnabled": al["activity"], "order": "desc",
        "lastModifiedAssetTimestamp": iso(al["created"]),
    }


# ---- Queries ----------------------------------------------------------------------------------

def visible(a, q):
    if a["deleted"]:
        return False
    if (q.get("isTrashed") == "true") != a["trashed"]:
        return False
    vis = q.get("visibility")
    if vis is None:
        if a["visibility"] not in ("archive", "timeline"):
            return False
    elif a["visibility"] != vis:
        return False
    if q.get("isFavorite") == "true" and not a["favorite"]:
        return False
    if q.get("isFavorite") == "false" and a["favorite"]:
        return False
    if "albumId" in q:
        album = DATA.albums.get(q["albumId"])
        if not album or a["id"] not in album["assetIds"]:
            return False
    if "personId" in q and q["personId"] not in a["people"]:
        return False
    if "tagId" in q and q["tagId"] not in a["tags"]:
        return False
    return True


def timeline_assets(q):
    items = [a for a in DATA.assets.values() if visible(a, q)]
    if q.get("withStacked") == "true":
        # The server shows a stack as its primary photo only (the lowest index here).
        def hidden(a):
            if not a["stack"]:
                return False
            members = [x for x in DATA.assets.values() if x["stack"] == a["stack"] and visible(x, q)]
            return a is not min(members, key=lambda x: x["index"])
        items = [a for a in items if not hidden(a)]
    key = (lambda a: a["created"]) if q.get("orderBy") == "createdAt" else (lambda a: a["taken"])
    items.sort(key=key, reverse=q.get("order", "desc") != "asc")
    return items


def bucket_key(a, q):
    d = a["created"] if q.get("orderBy") == "createdAt" else a["taken"]
    return f"{d.year:04d}-{d.month:02d}-01"


def metadata_search(body):
    vis = body.get("visibility", "timeline")
    items = []
    for a in DATA.assets.values():
        if a["deleted"] or a["trashed"] or a["visibility"] != vis:
            continue
        if body.get("isFavorite") is True and not a["favorite"]:
            continue
        if body.get("type") and (a["video"] != (body["type"] == "VIDEO")):
            continue
        if body.get("city") and a["city"][0] != body["city"]:
            continue
        if body.get("originalFileName") and body["originalFileName"].lower() not in f"img_{a['index']:04d}":
            continue
        items.append(a)
    items.sort(key=lambda a: a["created"] if body.get("orderBy") == "createdAt" else a["taken"], reverse=body.get("order", "desc") != "asc")
    page, size = int(body.get("page") or 1), int(body.get("size") or 100)
    chunk = items[(page - 1) * size: page * size]
    more = len(items) > page * size
    return {
        "albums": {"total": 0, "count": 0, "items": [], "facets": []},
        "assets": {"total": len(chunk), "count": len(chunk), "items": [asset_dto(a) for a in chunk], "facets": [], "nextPage": str(page + 1) if more else None},
    }


# ---- Images -----------------------------------------------------------------------------------
# Pure standard library (no Pillow) so the server can run under Apple's /usr/bin/python3, which the macOS
# application firewall lets accept connections from the TV. Thumbnails are PNGs: a gradient with the asset
# number drawn in a 5x7 block font.

GLYPHS = {
    "0": ["01110", "10001", "10011", "10101", "11001", "10001", "01110"],
    "1": ["00100", "01100", "00100", "00100", "00100", "00100", "01110"],
    "2": ["01110", "10001", "00001", "00010", "00100", "01000", "11111"],
    "3": ["11110", "00001", "00001", "01110", "00001", "00001", "11110"],
    "4": ["00010", "00110", "01010", "10010", "11111", "00010", "00010"],
    "5": ["11111", "10000", "11110", "00001", "00001", "10001", "01110"],
    "6": ["00110", "01000", "10000", "11110", "10001", "10001", "01110"],
    "7": ["11111", "00001", "00010", "00100", "01000", "01000", "01000"],
    "8": ["01110", "10001", "10001", "01110", "10001", "10001", "01110"],
    "9": ["01110", "10001", "10001", "01111", "00001", "00010", "01100"],
    "#": ["01010", "01010", "11111", "01010", "11111", "01010", "01010"],
}

_image_cache = {}


def hsv(h, s, v):
    r, g, b = colorsys.hsv_to_rgb((h % 360) / 360, s, v)
    return int(r * 255), int(g * 255), int(b * 255)


def encode_png(width, height, rows):
    raw = b"".join(b"\x00" + bytes(r) for r in rows)

    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 3)) + chunk(b"IEND", b""))


def draw_text(rows, width, height, text, cx, cy, scale, color=(255, 255, 255)):
    glyph_w, gap = 5 * scale, scale
    total = len(text) * glyph_w + (len(text) - 1) * gap
    x0, y0 = cx - total // 2, cy - (7 * scale) // 2
    pixel = bytes(color)
    for i, ch in enumerate(text):
        for gy, line in enumerate(GLYPHS.get(ch, GLYPHS["0"])):
            for gx, bit in enumerate(line):
                if bit != "1":
                    continue
                px = x0 + i * (glyph_w + gap) + gx * scale
                for dy in range(scale):
                    y = y0 + gy * scale + dy
                    if 0 <= y < height and 0 <= px and px + scale <= width:
                        rows[y][px * 3:(px + scale) * 3] = pixel * scale


def gradient_rows(width, height, hue):
    return [bytearray(bytes(hsv(hue, 0.55, 0.85 - 0.45 * y / max(height - 1, 1))) * width) for y in range(height)]


def render(a, long_side):
    key = (a["id"], long_side)
    if key in _image_cache:
        return _image_cache[key]
    ratio = a["w"] / a["h"]
    w, h = (long_side, round(long_side / ratio)) if ratio >= 1 else (round(long_side * ratio), long_side)
    rows = gradient_rows(w, h, (a["index"] * 37) % 360)
    draw_text(rows, w, h, f"#{a['index']}", w // 2, h // 2, max(2, h // 28))
    if a["video"]:  # a play triangle under the number
        size = h // 6
        top, left = int(h * 0.72), w // 2 - size // 3
        for dy in range(size):
            span = int((size / 2 - abs(dy - size / 2)) * 1.6)
            for y in (top + dy,):
                if 0 <= y < h:
                    rows[y][left * 3:(left + span) * 3] = b"\xff\xff\xff" * span
    _image_cache[key] = encode_png(w, h, rows)
    return _image_cache[key]


def person_image(p):
    rows = gradient_rows(200, 200, int(p["id"][-2:], 16) * 5)
    draw_text(rows, 200, 200, p["id"][-1], 100, 100, 12)
    return encode_png(200, 200, rows)


# Drawn landscapes and avatars (make_scenic_photos.py) take the place of the numbered tiles when they were generated:
# screenshots of the app then look like a real library without anyone's pictures in them.
SCENIC_DIR = Path(__file__).resolve().parent / "testdata" / "scenic"
SCENIC_SCENES = 24
_scenic_cache = {}


def _scenic_bytes(path):
    if path not in _scenic_cache:
        _scenic_cache[path] = path.read_bytes() if path.is_file() else None
    return _scenic_cache[path]


def render_asset(a, long_side):
    """(bytes, content type) of an asset's picture: a drawn landscape of the asset's shape, else the numbered tile."""
    ratio = a["w"] / a["h"]
    shape = "34" if ratio < 0.9 else "43" if ratio < 1.42 else "32" if ratio < 1.65 else "169"
    size = "thumb" if long_side <= 480 else "preview"
    scenic = _scenic_bytes(SCENIC_DIR / f"s{(a['index'] * 7) % SCENIC_SCENES:02d}-{shape}-{size}.jpg")
    return (scenic, "image/jpeg") if scenic else (render(a, long_side), "image/png")


def scenic_person(p):
    return _scenic_bytes(SCENIC_DIR / f"person-{int(p['id'][-1], 16) % 5}.jpg")


def render_person(p):
    avatar = scenic_person(p)
    return (avatar, "image/jpeg") if avatar else (person_image(p), "image/png")


# ---- HTTP -------------------------------------------------------------------------------------

class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "MockImmich/1"

    def log_message(self, fmt, *args):  # quiet
        pass

    def _body(self):
        n = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(n) if n else b""
        if not raw:
            return None
        try:
            return json.loads(raw)
        except ValueError:
            return None

    def _send(self, code, payload=None, ctype="application/json", headers=None):
        if payload is None:
            self.send_response(code)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        data = payload if isinstance(payload, (bytes, bytearray)) else json.dumps(payload).encode()
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        if ctype.startswith("image/"):
            self.send_header("Cache-Control", "private, max-age=3600")
        for name, value in (headers or {}).items():
            self.send_header(name, value)
        self.end_headers()
        try:
            self.wfile.write(data)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def _dispatch(self, method):
        url = urlparse(self.path)
        path = url.path
        query = {k: v[-1] for k, v in parse_qs(url.query).items()}
        body = self._body()
        with LOCK:
            if path.startswith("/__"):
                return self._hooks(path, query)
            if path.startswith("/api") or path == "/.well-known/immich":
                DATA.log.append({"method": method, "path": path, "query": query, "body": body, "t": time.time()})
            delay = DATA.delay_ms
            fail = None
            for rule in DATA.fail_rules:
                if rule["count"] > 0 and path.startswith(rule["prefix"]):
                    rule["count"] -= 1
                    fail = rule["status"]
                    break
        if delay and path.startswith("/api"):
            time.sleep(delay / 1000)
        if fail:
            return self._send(fail, {"message": "injected failure", "statusCode": fail})
        public = path in ("/.well-known/immich", "/api/server/ping", "/api/server/version", "/api/server/features",
                          "/api/auth/login", "/api/server/config", "/api/server/about")
        if path.startswith("/api") and not public:
            if self.headers.get("Authorization") != f"Bearer {TOKEN}" or not DATA.token_valid:
                return self._send(401, {"message": "Invalid or missing token", "statusCode": 401})
        for m, rx, fn in ROUTES:
            if m == method:
                match = rx.fullmatch(path)
                if match:
                    with LOCK:
                        try:
                            result = fn(self, match, query, body)
                        except KeyError:
                            return self._send(404, {"message": "Not found", "statusCode": 404})
                    if result is None:
                        return self._send(204)
                    if isinstance(result, tuple):
                        return self._send(*result)
                    return self._send(200, result)
        return self._send(404, {"message": f"mock: no route for {method} {path}", "statusCode": 404})

    def _hooks(self, path, query):
        global DATA
        if path == "/__log":
            return self._send(200, DATA.log)
        if path == "/__reset":
            reset_data()
            _image_cache.clear()
            return self._send(200, {"ok": True})
        if path == "/__expire":
            DATA.token_valid = False
            return self._send(200, {"ok": True})
        if path == "/__fail":
            DATA.fail_rules.append({"prefix": query.get("prefix", "/api"), "status": int(query.get("status", 500)), "count": int(query.get("count", 1))})
            return self._send(200, {"ok": True})
        if path == "/__delay":
            DATA.delay_ms = int(query.get("ms", 0))
            return self._send(200, {"ok": True})
        if path == "/__clip":
            DATA.video_clip = query.get("name") or None
            return self._send(200, {"ok": True, "clip": DATA.video_clip})
        return self._send(404, {"message": "unknown hook"})

    def do_GET(self):
        self._dispatch("GET")

    def do_POST(self):
        self._dispatch("POST")

    def do_PUT(self):
        self._dispatch("PUT")

    def do_PATCH(self):
        self._dispatch("PATCH")

    def do_DELETE(self):
        self._dispatch("DELETE")


# ---- Routes -----------------------------------------------------------------------------------

ROUTES = []


def route(method, pattern):
    def deco(fn):
        ROUTES.append((method, re.compile(pattern), fn))
        return fn
    return deco


@route("GET", r"/\.well-known/immich")
def _wellknown(h, m, q, b):
    return {"api": {"endpoint": "/api"}}


@route("GET", r"/api/server/ping")
def _ping(h, m, q, b):
    return {"res": "pong"}


@route("GET", r"/api/server/version")
def _version(h, m, q, b):
    return fixture("server-version.json")


@route("GET", r"/api/server/features")
def _features(h, m, q, b):
    return fixture("server-features.json")


@route("GET", r"/api/server/config")
def _config(h, m, q, b):
    return fixture("server-config.json")


@route("POST", r"/api/auth/login")
def _login(h, m, q, b):
    DATA.token_valid = True
    res = fixture("auth-login.json")
    res["accessToken"] = TOKEN
    res["userId"] = ME_ID
    res["userEmail"] = (b or {}).get("email", "demo@immich.app")
    res["shouldChangePassword"] = False
    return (201, res)


@route("POST", r"/api/auth/logout")
def _logout(h, m, q, b):
    return {"successful": True, "redirectUri": "/auth/login"}


@route("POST", r"/api/auth/validateToken")
def _validate(h, m, q, b):
    return {"authStatus": True}


@route("GET", r"/api/auth/status")
def _auth_status(h, m, q, b):
    return {"pinCode": DATA.pin_set, "password": True, "isElevated": DATA.elevated}


@route("POST", r"/api/auth/session/unlock")
def _unlock(h, m, q, b):
    if (b or {}).get("pinCode") == PIN:
        DATA.elevated = True
        return None
    return (400, {"message": "Wrong PIN code", "statusCode": 400})


@route("POST", r"/api/auth/session/lock")
def _lock(h, m, q, b):
    DATA.elevated = False
    return None


@route("GET", r"/api/users/me")
def _me(h, m, q, b):
    res = fixture("user-me.json")
    res.update({"id": ME_ID, "shouldChangePassword": False})
    return res


@route("GET", r"/api/users")
def _users(h, m, q, b):
    return [user_dto(ME_ID), user_dto(PARTNER_ID)]


@route("GET", r"/api/timeline/buckets")
def _buckets(h, m, q, b):
    counts = {}
    for a in timeline_assets(q):
        k = bucket_key(a, q)
        counts[k] = counts.get(k, 0) + 1
    keys = sorted(counts, reverse=q.get("order", "desc") != "asc")
    return [{"timeBucket": k, "count": counts[k]} for k in keys]


@route("GET", r"/api/timeline/bucket")
def _bucket(h, m, q, b):
    items = [a for a in timeline_assets(q) if bucket_key(a, q) == q["timeBucket"]]
    cols = {k: [] for k in (
        "duration", "id", "visibility", "isFavorite", "isImage", "isTrashed", "livePhotoVideoId", "fileCreatedAt",
        "localOffsetHours", "createdAt", "ownerId", "projectionType", "ratio", "status", "thumbhash", "city", "country",
        "latitude", "longitude", "stack")}
    for a in items:
        cols["duration"].append(12000 if a["video"] else None)
        cols["id"].append(a["id"])
        cols["visibility"].append(a["visibility"])
        cols["isFavorite"].append(a["favorite"])
        cols["isImage"].append(not a["video"])
        cols["isTrashed"].append(a["trashed"])
        cols["livePhotoVideoId"].append(a["live"])
        cols["fileCreatedAt"].append(a["taken"].strftime("%Y-%m-%dT%H:%M:%S"))
        cols["localOffsetHours"].append(0)
        cols["createdAt"].append(a["created"].strftime("%Y-%m-%dT%H:%M:%S.000000"))
        cols["ownerId"].append(ME_ID)
        cols["projectionType"].append(None)
        cols["ratio"].append(round(a["w"] / a["h"], 3))
        cols["status"].append("active")
        cols["thumbhash"].append(THUMBHASH)
        cols["city"].append(a["city"][0])
        cols["country"].append(a["city"][2])
        cols["latitude"].append(a["city"][3])
        cols["longitude"].append(a["city"][4])
        s = stack_dto(a) if q.get("withStacked") == "true" else None
        cols["stack"].append([s["id"], s["assetCount"]] if s else None)
    return cols


@route("GET", r"/api/assets/([^/]+)/thumbnail")
def _thumb(h, m, q, b):
    a = DATA.assets[m.group(1)]
    side = {"thumbnail": 320, "preview": 1440, "fullsize": 2400}.get(q.get("size", "thumbnail"), 320)
    data, ctype = render_asset(a, side)
    return (200, data, ctype)


@route("GET", r"/api/assets/([^/]+)/original")
def _original(h, m, q, b):
    data, ctype = render_asset(DATA.assets[m.group(1)], 2400)
    return (200, data, ctype)


@route("GET", r"/api/assets/([^/]+)")
def _asset(h, m, q, b):
    return asset_dto(DATA.assets[m.group(1)])


@route("PUT", r"/api/assets")
def _bulk_update(h, m, q, b):
    for aid in b.get("ids", []):
        a = DATA.assets[aid]
        if "isFavorite" in b:
            a["favorite"] = bool(b["isFavorite"])
        if "visibility" in b:
            a["visibility"] = b["visibility"]
            if b["visibility"] == "locked":
                for al in DATA.albums.values():
                    al["assetIds"] = [x for x in al["assetIds"] if x != aid]
        if "description" in b:
            a["description"] = b["description"] or ""
    return None


@route("PUT", r"/api/assets/([^/]+)")
def _update_one(h, m, q, b):
    a = DATA.assets[m.group(1)]
    if "isFavorite" in (b or {}):
        a["favorite"] = bool(b["isFavorite"])
    if "visibility" in (b or {}):
        a["visibility"] = b["visibility"]
    if "description" in (b or {}):
        a["description"] = b["description"] or ""
    return asset_dto(a)


@route("DELETE", r"/api/assets")
def _delete_assets(h, m, q, b):
    for aid in b.get("ids", []):
        a = DATA.assets[aid]
        if b.get("force"):
            a["deleted"] = True
        else:
            a["trashed"] = True
    return None


@route("POST", r"/api/trash/restore/assets")
def _restore(h, m, q, b):
    n = 0
    for aid in b.get("ids", []):
        if DATA.assets[aid]["trashed"]:
            DATA.assets[aid]["trashed"] = False
            n += 1
    return (200, {"count": n})


@route("POST", r"/api/trash/restore")
def _restore_all(h, m, q, b):
    n = 0
    for a in DATA.assets.values():
        if a["trashed"] and not a["deleted"]:
            a["trashed"] = False
            n += 1
    return (200, {"count": n})


@route("POST", r"/api/trash/empty")
def _empty(h, m, q, b):
    n = 0
    for a in DATA.assets.values():
        if a["trashed"] and not a["deleted"]:
            a["deleted"] = True
            n += 1
    return (200, {"count": n})


@route("GET", r"/api/albums")
def _albums(h, m, q, b):
    out = []
    for al in DATA.albums.values():
        if "assetId" in q and q["assetId"] not in al["assetIds"]:
            continue
        mine = al["owner"] == ME_ID or any(u == ME_ID for u, _ in al["members"])
        if mine:
            out.append(album_dto(al))
    return out


@route("POST", r"/api/albums")
def _create_album(h, m, q, b):
    aid = DATA._album(b.get("albumName", "Untitled"), ME_ID, b.get("assetIds") or [], [], b.get("description") or "")
    return (201, album_dto(DATA.albums[aid]))


@route("GET", r"/api/albums/([^/]+)")
def _album(h, m, q, b):
    return album_dto(DATA.albums[m.group(1)])


@route("PATCH", r"/api/albums/([^/]+)")
def _patch_album(h, m, q, b):
    al = DATA.albums[m.group(1)]
    if "albumName" in b:
        al["name"] = b["albumName"]
    if "description" in b:
        al["description"] = b["description"]
    if "isActivityEnabled" in b:
        al["activity"] = bool(b["isActivityEnabled"])
    return album_dto(al)


@route("DELETE", r"/api/albums/([^/]+)")
def _delete_album(h, m, q, b):
    del DATA.albums[m.group(1)]
    return None


@route("PUT", r"/api/albums/([^/]+)/assets")
def _album_add(h, m, q, b):
    al = DATA.albums[m.group(1)]
    res = []
    for aid in b.get("ids", []):
        if aid in al["assetIds"]:
            res.append({"id": aid, "success": False, "error": "duplicate"})
        else:
            al["assetIds"].append(aid)
            res.append({"id": aid, "success": True})
    return res


@route("DELETE", r"/api/albums/([^/]+)/assets")
def _album_remove(h, m, q, b):
    al = DATA.albums[m.group(1)]
    res = []
    for aid in b.get("ids", []):
        if aid in al["assetIds"]:
            al["assetIds"].remove(aid)
            res.append({"id": aid, "success": True})
        else:
            res.append({"id": aid, "success": False, "error": "not_found"})
    return res


@route("GET", r"/api/people")
def _people(h, m, q, b):
    people = [p for p in DATA.people.values() if q.get("withHidden") == "true" or not p["hidden"]]
    return {"people": [person_dto(p) for p in people], "total": len(people), "hidden": 0, "hasNextPage": False}


@route("GET", r"/api/people/([^/]+)/thumbnail")
def _person_thumb(h, m, q, b):
    data, ctype = render_person(DATA.people[m.group(1)])
    return (200, data, ctype)


@route("GET", r"/api/people/([^/]+)")
def _person(h, m, q, b):
    return person_dto(DATA.people[m.group(1)])


@route("POST", r"/api/search/metadata")
def _search_metadata(h, m, q, b):
    return metadata_search(b or {})


@route("POST", r"/api/search/smart")
def _search_smart(h, m, q, b):
    return metadata_search({"page": b.get("page"), "size": b.get("size"), "visibility": "timeline"})


@route("POST", r"/api/search/random")
def _search_random(h, m, q, b):
    items = [a for a in DATA.assets.values() if not a["trashed"] and not a["deleted"] and a["visibility"] == "timeline"]
    random.Random(3).shuffle(items)
    return [asset_dto(a) for a in items[: int(b.get("size") or 20)]]


@route("GET", r"/api/search/cities")
def _cities(h, m, q, b):
    seen, out = set(), []
    for a in sorted(DATA.assets.values(), key=lambda a: a["taken"], reverse=True):
        if a["deleted"] or a["trashed"] or a["visibility"] != "timeline" or a["city"][0] in seen:
            continue
        seen.add(a["city"][0])
        out.append(asset_dto(a))
    return out


@route("GET", r"/api/memories")
def _memories(h, m, q, b):
    chosen = [a for a in sorted(DATA.assets.values(), key=lambda a: a["taken"]) if a["visibility"] == "timeline" and not a["trashed"]][:6]
    return [{
        "id": "11111111-2222-4333-8444-555555555555", "createdAt": "2026-11-26T00:00:01.636Z", "updatedAt": "2026-11-26T00:00:01.636Z",
        "memoryAt": "2023-11-29T00:00:00.000Z", "showAt": "2026-11-29T00:00:00.000Z", "hideAt": "2026-11-29T23:59:59.999Z", "ownerId": ME_ID,
        "type": "on_this_day", "data": {"year": 2023}, "isSaved": False, "assets": [asset_dto(a) for a in chosen],
    }]


@route("GET", r"/api/tags")
def _tags(h, m, q, b):
    return [tag_dto(t) for t in DATA.tags.values()]


@route("GET", r"/api/partners")
def _partners(h, m, q, b):
    out = []
    for pid, p in DATA.partners.items():
        u = user_dto(pid)
        u["inTimeline"] = p["inTimeline"]
        out.append(u)
    return out


@route("GET", r"/api/shared-links")
def _shared_links(h, m, q, b):
    return list(DATA.shared_links.values())


@route("GET", r"/api/view/folder/unique-paths")
def _folder_paths(h, m, q, b):
    return ["/data/upload/2025", "/data/upload/2024"]


@route("GET", r"/api/map/markers")
def _markers(h, m, q, b):
    return [{"id": a["id"], "lat": a["city"][3], "lon": a["city"][4], "city": a["city"][0], "state": a["city"][1], "country": a["city"][2]}
            for a in DATA.assets.values() if not a["trashed"] and not a["deleted"] and a["visibility"] == "timeline"]


def load_plugins():
    """Imports every tools/mock-immich/routes_*.py and calls its install(server): the way to add endpoints.

    A plugin registers routes with `server.route(method, regex)` (same signature as the built-in handlers:
    `fn(handler, match, query, body)` returning a dict/list (200), `None` (204) or `(status, payload[, ctype[, headers]])`)
    and reads or changes state through `server.DATA` (replaced by POST /__reset: always go through `server.DATA`,
    never keep a reference to it). State a plugin needs lives on `server.DATA` too (plain attributes), seeded by a
    function it appends to `server.RESET_HOOKS` (called with the fresh Data at startup and after every reset).
    """
    import importlib.util

    here = Path(__file__).resolve().parent
    me = sys.modules[__name__]
    for path in sorted(here.glob("routes_*.py")):
        spec = importlib.util.spec_from_file_location(path.stem, path)
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        before = len(ROUTES)
        module.install(me)
        # Routes of a plugin come before the built-in ones, so a plugin can refine or replace a built-in endpoint.
        added = ROUTES[before:]
        del ROUTES[before:]
        ROUTES[0:0] = added
        print(f"loaded plugin {path.name} ({len(added)} routes)", flush=True)
    for hook in RESET_HOOKS:
        hook(DATA)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=2283)
    parser.add_argument("--host", default="0.0.0.0")
    args = parser.parse_args()
    load_plugins()
    server = ThreadingHTTPServer((args.host, args.port), Handler)
    server.daemon_threads = True
    print(f"Mock Immich on http://{args.host}:{args.port} (PIN {PIN})", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    # Run as a script the module is called __main__; make the same module reachable under the name plugins expect.
    sys.modules.setdefault("mock_immich_server", sys.modules[__name__])
    main()
