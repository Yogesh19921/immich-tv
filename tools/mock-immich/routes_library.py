"""Mock server plugin for the library extras: the locked folder (PIN), shared links, partners and the trash.

It refines the built-in mock (plugin API: see load_plugins() in server.py) with:

* PIN code: POST /api/auth/pin-code (set up), PUT (change) and DELETE (reset). The PIN starts as 123456 (6 digits, so the
  pad submits by itself); IMMICH_MOCK_PIN=1234 starts the server with a shorter one instead. To try the "set up a PIN"
  screen, remove the PIN first:
      curl -X DELETE -H "Authorization: Bearer mock-access-token" -H "Content-Type: application/json" \
           -d '{"pinCode":"123456"}' http://localhost:2290/api/auth/pin-code
* Locked folder session: GET /api/auth/status, POST /api/auth/session/unlock and /lock. Unlocking opens the folder for
  IMMICH_MOCK_PIN_TTL seconds (default 900, the 15 minutes of the real server; unlike the real one the window never
  slides). While it is closed, the locked timeline answers 401 and the pictures and details of locked photos 400, as the
  real server does; moving photos out of the locked folder needs it open too. Closing it by hand simulates an expiry:
      curl -X POST -H "Authorization: Bearer mock-access-token" http://localhost:2290/api/auth/session/lock
* Shared links: GET/POST /api/shared-links, GET/PATCH/DELETE /api/shared-links/{id}, with three seeded links (an album
  link that expires in a week, a password-protected link to three photos with a custom address, an expired album link).
  Like the real server, a PATCH without "slug" forgets the link's slug and a new link that hides the metadata cannot
  allow downloads. Links live in server.DATA.shared_links as response DTOs.
* Partners: GET /api/partners?direction=shared-with|shared-by, POST /api/partners, PUT/DELETE /api/partners/{id}.
  Alex and Sam share their library with you (Alex shows in your timeline, Sam does not), you share yours with Alex.
  GET /api/users lists four users, so there are two to add (Sam and Robin). Photos #150-159 belong to Alex: the Photos
  timeline (withPartners=true) only has them while Alex's "show in timeline" is on.
* Trash: GET /api/server/config answers trashDays from IMMICH_MOCK_TRASH_DAYS (default 30). Restore all, restore some
  and empty are the built-in routes.

Everything is kept on server.DATA.library, which POST /__reset clears.
"""
import base64
import datetime as dt
import os
import re
import time
import types
import uuid

DEFAULT_PIN = os.environ.get("IMMICH_MOCK_PIN", "123456")
PIN_TTL_SECONDS = float(os.environ.get("IMMICH_MOCK_PIN_TTL", 15 * 60))
TRASH_DAYS = int(os.environ.get("IMMICH_MOCK_TRASH_DAYS", 30))

SAM_ID = "5a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d"
ROBIN_ID = "7b2c3d4e-5f6a-4b7c-9d8e-0f1a2b3c4d5e"
PARTNER_ASSET_INDEXES = range(150, 160)

UUID = r"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"


def install(server):
    users = {
        SAM_ID: {"name": "Sam Sibling", "email": "sam@example.com", "avatarColor": "green"},
        ROBIN_ID: {"name": "Robin Roommate", "email": "robin@example.com", "avatarColor": "red"},
    }
    for uid, user in users.items():
        server.USERS.setdefault(uid, {"id": uid, "profileImagePath": "", "profileChangedAt": "2026-01-20T15:13:30.207Z", **user})
    # The real server reads the PIN from the database; the built-in unlock route and the start-up banner use this one.
    server.PIN = DEFAULT_PIN

    def now_iso(offset=dt.timedelta()):
        return (dt.datetime.utcnow() + offset).strftime("%Y-%m-%dT%H:%M:%S.000Z")

    def state():
        """The plugin's state, attached to server.DATA (so /__reset clears it) and created on first use."""
        data = server.DATA
        st = getattr(data, "library", None)
        if st is None:
            st = types.SimpleNamespace(pin=DEFAULT_PIN, elevated_until=0.0, shared_by_me={server.PARTNER_ID: {"inTimeline": False}})
            data.library = st
            data.pin_set = True
            seed(data)
        return st

    def seed(data):
        sam = data.partners.setdefault(SAM_ID, {"inTimeline": False})
        sam.setdefault("inTimeline", False)
        for index in PARTNER_ASSET_INDEXES:
            aid = str(uuid.UUID(int=0xA5E700000000000000000000 + index))
            if aid in data.assets:
                data.assets[aid]["owner"] = server.PARTNER_ID
        if data.shared_links:
            return
        albums = {a["name"]: a for a in data.albums.values()}
        assets = [a["id"] for a in sorted(data.assets.values(), key=lambda a: a["index"]) if a["visibility"] == "timeline" and not a["trashed"]]
        for link in (
            make_link("ALBUM", album_id=albums["Holiday"]["id"], expires=dt.timedelta(days=7), created=dt.timedelta(days=-2)),
            make_link("INDIVIDUAL", asset_ids=assets[3:6], slug="grandma", password="hunter2", allow_download=False,
                      description="For grandma", created=dt.timedelta(days=-9)),
            make_link("ALBUM", album_id=albums["City"]["id"], expires=dt.timedelta(days=-3), show_metadata=False,
                      allow_download=False, created=dt.timedelta(days=-30)),
        ):
            data.shared_links[link["id"]] = link

    def make_link(kind, album_id=None, asset_ids=(), expires=None, created=dt.timedelta(), slug=None, password=None,
                  allow_download=True, allow_upload=False, show_metadata=True, description=None):
        link = {
            "id": str(uuid.uuid4()),
            # The real server's keys are 50 random bytes in base64url: long, which makes for a dense QR code.
            "key": base64.urlsafe_b64encode(os.urandom(50)).decode().rstrip("="),
            "type": kind, "userId": server.ME_ID, "createdAt": now_iso(created),
            "expiresAt": now_iso(expires) if expires is not None else None,
            "description": description, "password": password, "slug": slug,
            "allowDownload": allow_download and show_metadata, "allowUpload": allow_upload, "showMetadata": show_metadata,
            "assets": [], "album": None, "albumId": album_id, "assetIds": list(asset_ids),
        }
        return link

    def render_link(link):
        """The response DTO of a stored link: albums and photos are looked up again, so changes to them show."""
        dto = {k: v for k, v in link.items() if k not in ("albumId", "assetIds")}
        album = server.DATA.albums.get(link.get("albumId"))
        dto["album"] = server.album_dto(album) if album else None
        dto["assets"] = [server.asset_dto(server.DATA.assets[i]) for i in link.get("assetIds", [])
                         if i in server.DATA.assets and not server.DATA.assets[i]["deleted"]]
        return dto

    def error(status, message):
        names = {400: "Bad Request", 401: "Unauthorized", 404: "Not Found"}
        return (status, {"message": message, "error": names.get(status, "Error"), "statusCode": status})

    # ---- PIN code and the locked folder session -------------------------------------------------

    def is_elevated():
        return time.time() < state().elevated_until

    def pin_matches(body):
        st = state()
        body = body or {}
        if body.get("pinCode") is not None:
            return st.pin is not None and body["pinCode"] == st.pin
        # The account password also opens the folder; the mock accepts any password, as its login does.
        return bool(body.get("password"))

    def valid_pin(value):
        return isinstance(value, str) and re.fullmatch(r"\d{4,6}", value) is not None

    @server.route("GET", r"/api/auth/status")
    def _status(h, m, q, b):
        st = state()
        status = {"pinCode": st.pin is not None, "password": True, "isElevated": is_elevated()}
        if is_elevated():
            status["pinExpiresAt"] = dt.datetime.utcfromtimestamp(st.elevated_until).strftime("%Y-%m-%dT%H:%M:%S.000Z")
        return status

    @server.route("POST", r"/api/auth/session/unlock")
    def _unlock(h, m, q, b):
        st = state()
        if st.pin is None and not (b or {}).get("password"):
            return error(400, "No PIN code has been set")
        if not pin_matches(b):
            return error(400, "Wrong PIN code")
        st.elevated_until = time.time() + PIN_TTL_SECONDS
        server.DATA.elevated = True
        return None

    @server.route("POST", r"/api/auth/session/lock")
    def _lock(h, m, q, b):
        state().elevated_until = 0.0
        server.DATA.elevated = False
        return None

    @server.route("POST", r"/api/auth/pin-code")
    def _pin_setup(h, m, q, b):
        st = state()
        pin = (b or {}).get("pinCode")
        if not valid_pin(pin):
            return error(400, "pinCode must be a string of 4 to 6 digits")
        if st.pin is not None:
            return error(400, "User already has a PIN code")
        st.pin = pin
        server.DATA.pin_set = True
        return (201, None)

    @server.route("PUT", r"/api/auth/pin-code")
    def _pin_change(h, m, q, b):
        st = state()
        b = b or {}
        if not valid_pin(b.get("newPinCode")):
            return error(400, "newPinCode must be a string of 4 to 6 digits")
        if not pin_matches(b):
            return error(400, "Wrong PIN code")
        st.pin = b["newPinCode"]
        return None

    @server.route("DELETE", r"/api/auth/pin-code")
    def _pin_reset(h, m, q, b):
        st = state()
        if not pin_matches(b):
            return error(400, "Wrong PIN code")
        st.pin = None
        st.elevated_until = 0.0
        server.DATA.pin_set = False
        server.DATA.elevated = False
        return None

    def locked_asset(asset_id):
        asset = server.DATA.assets.get(asset_id)
        return asset is not None and asset["visibility"] == "locked"

    def no_access():
        return error(400, "Not found or no asset.read access")

    @server.route("GET", r"/api/timeline/buckets")
    def _buckets(h, m, q, b):
        if q.get("visibility") == "locked" and not is_elevated():
            return error(401, "Elevated permission is required")
        return server._buckets(h, m, q, b)

    @server.route("GET", r"/api/timeline/bucket")
    def _bucket(h, m, q, b):
        if q.get("visibility") == "locked" and not is_elevated():
            return error(401, "Elevated permission is required")
        return server._bucket(h, m, q, b)

    @server.route("GET", rf"/api/assets/({UUID})/(thumbnail|original)")
    def _picture(h, m, q, b):
        if locked_asset(m.group(1)) and not is_elevated():
            return no_access()
        return (server._thumb if m.group(2) == "thumbnail" else server._original)(h, m, q, b)

    @server.route("GET", rf"/api/assets/({UUID})")
    def _asset(h, m, q, b):
        if locked_asset(m.group(1)) and not is_elevated():
            return no_access()
        return server._asset(h, m, q, b)

    @server.route("PUT", r"/api/assets")
    def _bulk_update(h, m, q, b):
        if any(locked_asset(i) for i in (b or {}).get("ids", [])) and not is_elevated():
            return error(400, "Not found or no asset.update access")
        return server._bulk_update(h, m, q, b)

    # ---- Shared links ----------------------------------------------------------------------------

    def links():
        state()
        return server.DATA.shared_links

    @server.route("GET", r"/api/shared-links")
    def _links(h, m, q, b):
        found = [render_link(link) for link in links().values() if "albumId" not in q or link.get("albumId") == q["albumId"]]
        return sorted(found, key=lambda link: link["createdAt"], reverse=True)

    @server.route("POST", r"/api/shared-links")
    def _link_create(h, m, q, b):
        b = b or {}
        kind = b.get("type")
        if kind == "ALBUM":
            if b.get("albumId") not in server.DATA.albums:
                return error(400, "Album not found")
        elif kind != "INDIVIDUAL" or not b.get("assetIds"):
            return error(400, "An individual link needs assetIds")
        link = make_link(
            kind, album_id=b.get("albumId"), asset_ids=[i for i in b.get("assetIds") or [] if i in server.DATA.assets],
            slug=b.get("slug") or None, password=b.get("password") or None, description=b.get("description") or None,
            allow_download=b.get("allowDownload", True), allow_upload=b.get("allowUpload", False),
            show_metadata=b.get("showMetadata", True),
        )
        link["expiresAt"] = b.get("expiresAt")
        links()[link["id"]] = link
        return (201, render_link(link))

    @server.route("GET", rf"/api/shared-links/({UUID})")
    def _link(h, m, q, b):
        return render_link(links()[m.group(1)])

    @server.route("PATCH", rf"/api/shared-links/({UUID})")
    def _link_update(h, m, q, b):
        link = links()[m.group(1)]
        b = b or {}
        for field in ("description", "allowDownload", "allowUpload", "showMetadata", "expiresAt", "password"):
            if field in b:
                link[field] = b[field]
        # The real server forgets the custom address unless every update sends it again.
        link["slug"] = b.get("slug") or None
        return render_link(link)

    @server.route("DELETE", rf"/api/shared-links/({UUID})")
    def _link_delete(h, m, q, b):
        del links()[m.group(1)]
        return None

    # ---- Partners --------------------------------------------------------------------------------

    def partner_dto(uid, in_timeline):
        dto = server.user_dto(uid)
        dto["inTimeline"] = in_timeline
        return dto

    @server.route("GET", r"/api/users")
    def _users(h, m, q, b):
        return [server.user_dto(uid) for uid in server.USERS]

    @server.route("GET", r"/api/partners")
    def _partners(h, m, q, b):
        st = state()
        if q.get("direction") == "shared-by":
            return [partner_dto(uid, p["inTimeline"]) for uid, p in st.shared_by_me.items()]
        return [partner_dto(uid, p["inTimeline"]) for uid, p in server.DATA.partners.items()]

    @server.route("POST", r"/api/partners")
    def _partner_create(h, m, q, b):
        st = state()
        uid = (b or {}).get("sharedWithId")
        if uid not in server.USERS or uid == server.ME_ID:
            return error(400, "User not found")
        if uid in st.shared_by_me:
            return error(400, "Partner already exists")
        st.shared_by_me[uid] = {"inTimeline": False}
        return (201, partner_dto(uid, False))

    @server.route("PUT", rf"/api/partners/({UUID})")
    def _partner_update(h, m, q, b):
        state()
        partner = server.DATA.partners.get(m.group(1))
        if partner is None:
            return error(404, "Partner not found")
        partner["inTimeline"] = bool((b or {}).get("inTimeline"))
        return partner_dto(m.group(1), partner["inTimeline"])

    @server.route("DELETE", rf"/api/partners/({UUID})")
    def _partner_delete(h, m, q, b):
        st = state()
        if m.group(1) not in st.shared_by_me:
            return error(400, "Partner not found")
        del st.shared_by_me[m.group(1)]
        return None

    # Partner photos are only in the timeline while the partner's "show in timeline" is on.
    visible_without_partners = server.visible

    def visible(asset, q):
        if not visible_without_partners(asset, q):
            return False
        owner = asset.get("owner")
        if owner is None or owner == server.ME_ID:
            return True
        state()
        return q.get("withPartners") == "true" and server.DATA.partners.get(owner, {}).get("inTimeline", False)

    server.visible = visible

    # ---- Trash -----------------------------------------------------------------------------------

    @server.route("GET", r"/api/server/config")
    def _config(h, m, q, b):
        config = server.fixture("server-config.json")
        config["trashDays"] = TRASH_DAYS
        return config
