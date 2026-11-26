"""Mock server plugin: album management, sharing and activity (comments and likes).

Makes the album writes of the app behave like a real Immich server:

  GET/POST /api/albums, GET/PATCH/DELETE /api/albums/{id}   name, description, photo order, cover, activity on/off
  PUT /api/albums/{id}/users, PUT/DELETE /api/albums/{id}/user/{userId}   members, their role, leaving ("me")
  GET/POST /api/activities, GET /api/activities/statistics, DELETE /api/activities/{id}   comments and likes
  GET/POST /api/shared-links, GET/DELETE /api/shared-links/{id}   links to an album (listed by the built-in route too)
  GET /api/users   everybody on the server (the share picker)

Only the owner of an album may change it, share it or delete it (the server answers HTTP 400 "no access", like the real
one); members may read it, comment on it when its activity is on, and leave it.

Seed data: a third user (Sam Rivera), comments and likes on "Family" (owned by Alex, shared with the signed-in user as
a viewer) and a new album "Weekend in Lisbon" owned by the signed-in user and shared with Alex (editor) and Sam (viewer),
with comments and likes on the album and on photos. Everything lives on `server.DATA`, so POST /__reset restores it.
"""
import base64
import datetime as dt
import os
import uuid

SAM_ID = "3c9e8b1a-5d2f-4a6b-8e17-9f0a1b2c3d4e"
ROLES = ("editor", "viewer")


def install(server):
    me = server.ME_ID

    # ---- Seed ------------------------------------------------------------------------------

    def ago(**delta):
        return dt.datetime.utcnow() - dt.timedelta(**delta)

    def add_activity(data, album_id, user_id, kind, created, comment=None, asset_id=None):
        data.activities.append({
            "id": str(uuid.uuid4()), "album": album_id, "asset": asset_id, "user": user_id, "type": kind,
            "comment": comment, "created": created,
        })

    def seed(data):
        server.USERS.setdefault(SAM_ID, {
            "id": SAM_ID, "email": "sam@example.com", "name": "Sam Rivera", "profileImagePath": "",
            "avatarColor": "green", "profileChangedAt": "2026-01-20T15:13:30.207Z",
        })
        for al in data.albums.values():
            al.setdefault("order", "desc")
            al.setdefault("thumb", None)
            al.setdefault("updated", al["created"])

        by_index = {data.assets[a]["index"]: a for a in data.order}
        family = next(al for al in data.albums.values() if al["name"] == "Family")
        family_photo = by_index[85]
        add_activity(data, family["id"], server.PARTNER_ID, "comment", ago(days=10), "Welcome to the family album!")
        add_activity(data, family["id"], server.PARTNER_ID, "comment", ago(days=3, hours=2), "Added the pictures from the weekend.")
        add_activity(data, family["id"], server.PARTNER_ID, "like", ago(days=1))
        add_activity(data, family["id"], me, "comment", ago(hours=2, minutes=5), "Love this one from the park!", family_photo)
        add_activity(data, family["id"], server.PARTNER_ID, "comment", ago(minutes=47), "That was such a good day.", family_photo)
        add_activity(data, family["id"], me, "like", ago(hours=2), asset_id=family_photo)

        lisbon_id = data._album(
            "Weekend in Lisbon", me, [by_index[i] for i in range(100, 114)],
            [(server.PARTNER_ID, "editor"), (SAM_ID, "viewer")], "Trams, tiles and pastries",
        )
        lisbon = data.albums[lisbon_id]
        lisbon["created"] = ago(days=9)
        lisbon["updated"] = ago(hours=1)
        lisbon.update({"order": "desc", "thumb": None})
        sunset = by_index[102]
        add_activity(data, lisbon_id, SAM_ID, "comment", ago(hours=1, minutes=3), "Cannot wait to see the rest!")
        add_activity(data, lisbon_id, server.PARTNER_ID, "comment", ago(minutes=30), "Added a few from the tram ride.")
        add_activity(data, lisbon_id, me, "comment", ago(minutes=5), "Thanks both!")
        add_activity(data, lisbon_id, SAM_ID, "comment", ago(minutes=55), "Best sunset of the trip.", sunset)
        add_activity(data, lisbon_id, server.PARTNER_ID, "like", ago(minutes=40))
        add_activity(data, lisbon_id, SAM_ID, "like", ago(minutes=39))
        add_activity(data, lisbon_id, server.PARTNER_ID, "like", ago(minutes=20), asset_id=sunset)

    original_init = server.Data.__init__

    def init(self):
        original_init(self)
        seed(self)

    server.Data.__init__ = init
    seed(server.DATA)

    # ---- Helpers ---------------------------------------------------------------------------

    def fail(message, status=400):
        return (status, {"message": message, "statusCode": status, "error": "Bad Request"})

    def find(album_id):
        album = server.DATA.albums.get(album_id)
        if album is None or not (album["owner"] == me or any(uid == me for uid, _ in album["members"])):
            raise KeyError(album_id)  # the server turns a KeyError into 404
        return album

    def is_owner(album):
        return album["owner"] == me

    def no_access(permission):
        return fail(f"Not found or no {permission} access")

    def touch(album):
        album["updated"] = dt.datetime.utcnow()

    def link_count(album_id):
        return sum(1 for link in server.DATA.shared_links.values() if (link.get("album") or {}).get("id") == album_id)

    def album_dto(al):
        data = server.DATA
        assets = [data.assets[i] for i in al["assetIds"] if i in data.assets and not data.assets[i]["deleted"]]
        taken = sorted(a["taken"] for a in assets)
        ids = [a["id"] for a in assets]
        cover = al.get("thumb") if al.get("thumb") in ids else (ids[0] if ids else None)
        # The first entry is the owner, the second the signed-in user if that is somebody else, then alphabetical.
        members = sorted(al["members"], key=lambda entry: (0 if entry[0] == me else 1, server.USERS[entry[0]]["name"].lower()))
        users = [{"user": server.user_dto(al["owner"]), "role": "owner"}]
        users += [{"user": server.user_dto(uid), "role": role} for uid, role in members]
        has_link = link_count(al["id"]) > 0
        updated = al.get("updated", al["created"])
        return {
            "albumName": al["name"], "description": al["description"], "albumThumbnailAssetId": cover,
            "createdAt": server.iso(al["created"]), "updatedAt": server.iso(updated), "id": al["id"], "albumUsers": users,
            "shared": bool(al["members"]) or has_link, "hasSharedLink": has_link,
            "startDate": server.iso(taken[0]) if taken else None, "endDate": server.iso(taken[-1]) if taken else None,
            "assetCount": len(assets), "isActivityEnabled": al["activity"], "order": al.get("order", "desc"),
            "lastModifiedAssetTimestamp": server.iso(updated),
        }

    def activity_dto(a):
        return {
            "id": a["id"], "createdAt": server.iso(a["created"]), "type": a["type"], "comment": a["comment"],
            "assetId": a["asset"], "user": server.user_dto(a["user"]),
        }

    # ---- Users -----------------------------------------------------------------------------

    @server.route("GET", r"/api/users")
    def _users(h, m, q, b):
        return [server.user_dto(uid) for uid in server.USERS]

    # ---- Albums ----------------------------------------------------------------------------

    @server.route("GET", r"/api/albums")
    def _albums(h, m, q, b):
        out = []
        for al in server.DATA.albums.values():
            if not (al["owner"] == me or any(uid == me for uid, _ in al["members"])):
                continue
            if "assetId" in q:
                if q["assetId"] in al["assetIds"]:
                    out.append(album_dto(al))
                continue
            if "id" in q and q["id"] != al["id"]:
                continue
            if "name" in q and q["name"] != al["name"]:
                continue
            if q.get("isOwned") == "true" and not is_owner(al):
                continue
            if q.get("isOwned") == "false" and is_owner(al):
                continue
            dto = album_dto(al)
            if q.get("isShared") == "true" and not dto["shared"]:
                continue
            if q.get("isShared") == "false" and dto["shared"]:
                continue
            out.append(dto)
        return out

    @server.route("POST", r"/api/albums")
    def _create(h, m, q, b):
        b = b or {}
        members = []
        for entry in b.get("albumUsers") or []:
            if entry.get("userId") in server.USERS and entry["userId"] != me and entry.get("role") in ROLES:
                members.append((entry["userId"], entry["role"]))
        asset_ids = [a for a in (b.get("assetIds") or []) if a in server.DATA.assets]
        album_id = server.DATA._album(b.get("albumName") or "", me, asset_ids, members, b.get("description") or "")
        al = server.DATA.albums[album_id]
        al["created"] = dt.datetime.utcnow()
        al.update({"order": "desc", "thumb": None, "updated": al["created"]})
        return (201, album_dto(al))

    @server.route("GET", r"/api/albums/([^/]+)")
    def _get(h, m, q, b):
        return album_dto(find(m.group(1)))

    @server.route("PATCH", r"/api/albums/([^/]+)")
    def _patch(h, m, q, b):
        al = find(m.group(1))
        if not is_owner(al):
            return no_access("album.update")
        b = b or {}
        if "albumName" in b:
            al["name"] = b["albumName"]
        if "description" in b:
            al["description"] = b["description"]
        if "isActivityEnabled" in b:
            al["activity"] = bool(b["isActivityEnabled"])
        if "order" in b:
            if b["order"] not in ("asc", "desc"):
                return fail("order must be one of the following values: asc, desc")
            al["order"] = b["order"]
        if "albumThumbnailAssetId" in b:
            if b["albumThumbnailAssetId"] not in al["assetIds"]:
                return fail("Invalid albumThumbnailAssetId: the asset is not in the album")
            al["thumb"] = b["albumThumbnailAssetId"]
        touch(al)
        return album_dto(al)

    @server.route("DELETE", r"/api/albums/([^/]+)")
    def _delete(h, m, q, b):
        al = find(m.group(1))
        if not is_owner(al):
            return no_access("album.delete")
        del server.DATA.albums[al["id"]]
        server.DATA.activities[:] = [a for a in server.DATA.activities if a["album"] != al["id"]]
        for link_id in [k for k, link in server.DATA.shared_links.items() if (link.get("album") or {}).get("id") == al["id"]]:
            del server.DATA.shared_links[link_id]
        return None

    # ---- Members ---------------------------------------------------------------------------

    @server.route("PUT", r"/api/albums/([^/]+)/users")
    def _add_users(h, m, q, b):
        al = find(m.group(1))
        if not is_owner(al):
            return no_access("albumUser.create")
        entries = (b or {}).get("albumUsers") or []
        for entry in entries:
            uid = entry.get("userId")
            if uid not in server.USERS:
                return fail("User not found")
            if uid == al["owner"] or any(existing == uid for existing, _ in al["members"]):
                return fail("User already added")
            if entry.get("role") not in ROLES:
                return fail("role must be one of the following values: editor, viewer")
        for entry in entries:
            al["members"].append((entry["userId"], entry["role"]))
        touch(al)
        return album_dto(al)

    @server.route("PUT", r"/api/albums/([^/]+)/user/([^/]+)")
    def _set_role(h, m, q, b):
        al = find(m.group(1))
        if not is_owner(al):
            return no_access("albumUser.update")
        uid = me if m.group(2) == "me" else m.group(2)
        role = (b or {}).get("role")
        if role not in ROLES:
            return fail("role must be one of the following values: editor, viewer")
        for i, (existing, _) in enumerate(al["members"]):
            if existing == uid:
                al["members"][i] = (uid, role)
                touch(al)
                return None
        return fail("Album not shared with user")

    @server.route("DELETE", r"/api/albums/([^/]+)/user/([^/]+)")
    def _remove_user(h, m, q, b):
        al = find(m.group(1))
        uid = me if m.group(2) == "me" else m.group(2)
        if uid != me and not is_owner(al):
            return no_access("albumUser.delete")
        if uid == al["owner"]:
            return fail("Cannot remove album owner")
        if not any(existing == uid for existing, _ in al["members"]):
            return fail("Album not shared with user")
        al["members"] = [entry for entry in al["members"] if entry[0] != uid]
        touch(al)
        return None

    # ---- Activity --------------------------------------------------------------------------

    @server.route("GET", r"/api/activities")
    def _activities(h, m, q, b):
        al = find(q["albumId"])
        items = [a for a in server.DATA.activities if a["album"] == al["id"]]
        if "assetId" in q:
            items = [a for a in items if a["asset"] == q["assetId"]]
        if q.get("level") == "album":
            items = [a for a in items if a["asset"] is None]
        elif q.get("level") == "asset":
            items = [a for a in items if a["asset"] is not None]
        if "type" in q:
            items = [a for a in items if a["type"] == q["type"]]
        if "userId" in q:
            items = [a for a in items if a["user"] == q["userId"]]
        return [activity_dto(a) for a in sorted(items, key=lambda a: a["created"])]

    @server.route("GET", r"/api/activities/statistics")
    def _activity_statistics(h, m, q, b):
        al = find(q["albumId"])
        items = [a for a in server.DATA.activities if a["album"] == al["id"]]
        if "assetId" in q:
            items = [a for a in items if a["asset"] == q["assetId"]]
        return {"comments": sum(1 for a in items if a["type"] == "comment"), "likes": sum(1 for a in items if a["type"] == "like")}

    @server.route("POST", r"/api/activities")
    def _create_activity(h, m, q, b):
        b = b or {}
        try:
            al = find(b.get("albumId", ""))
        except KeyError:
            return no_access("activity.create")
        if not al["activity"]:
            return no_access("activity.create")
        asset_id = b.get("assetId")
        if asset_id is not None and asset_id not in al["assetIds"]:
            return fail("Asset not found in the album")
        kind = b.get("type")
        if kind == "like":
            existing = next((a for a in server.DATA.activities
                             if a["album"] == al["id"] and a["asset"] == asset_id and a["user"] == me and a["type"] == "like"), None)
            if existing:
                return (200, activity_dto(existing))
            comment = None
        elif kind == "comment":
            comment = (b.get("comment") or "").strip()
            if not comment:
                return fail("comment must not be empty")
        else:
            return fail("type must be one of the following values: comment, like")
        add_activity(server.DATA, al["id"], me, kind, dt.datetime.utcnow(), comment, asset_id)
        return (201, activity_dto(server.DATA.activities[-1]))

    @server.route("DELETE", r"/api/activities/([^/]+)")
    def _delete_activity(h, m, q, b):
        activity = next((a for a in server.DATA.activities if a["id"] == m.group(1)), None)
        if activity is None:
            return no_access("activity.delete")
        al = server.DATA.albums.get(activity["album"])
        if activity["user"] != me and not (al and is_owner(al)):
            return no_access("activity.delete")
        server.DATA.activities.remove(activity)
        return None

    # ---- Shared links ----------------------------------------------------------------------

    @server.route("GET", r"/api/shared-links")
    def _links(h, m, q, b):
        links = list(server.DATA.shared_links.values())
        if "albumId" in q:
            links = [link for link in links if (link.get("album") or {}).get("id") == q["albumId"]]
        return links

    @server.route("POST", r"/api/shared-links")
    def _create_link(h, m, q, b):
        b = b or {}
        kind = b.get("type")
        album_dto_value = None
        assets = []
        if kind == "ALBUM":
            try:
                al = find(b.get("albumId", ""))
            except KeyError:
                return no_access("sharedLink.create")
            if not is_owner(al):
                return no_access("sharedLink.create")
            album_dto_value = album_dto(al)
        elif kind == "INDIVIDUAL":
            assets = [server.asset_dto(server.DATA.assets[i]) for i in dict.fromkeys(b.get("assetIds") or []) if i in server.DATA.assets]
            if not assets:
                return fail("Invalid assetIds list")
        else:
            return fail("type must be one of the following values: ALBUM, INDIVIDUAL")
        show_metadata = b.get("showMetadata", True)
        link = {
            "id": str(uuid.uuid4()),
            "key": base64.urlsafe_b64encode(os.urandom(24)).decode().rstrip("="),
            "type": kind, "createdAt": server.iso(dt.datetime.utcnow()), "expiresAt": b.get("expiresAt"),
            "allowUpload": bool(b.get("allowUpload", False)),
            # Like the real server: a link that hides metadata cannot allow downloads either.
            "allowDownload": bool(b.get("allowDownload", True)) and bool(show_metadata),
            "showMetadata": bool(show_metadata), "userId": me, "assets": assets, "album": album_dto_value,
            "description": b.get("description"), "password": b.get("password"), "slug": b.get("slug"),
        }
        server.DATA.shared_links[link["id"]] = link
        return (201, link)

    @server.route("GET", r"/api/shared-links/([^/]+)")
    def _link(h, m, q, b):
        return server.DATA.shared_links[m.group(1)]

    @server.route("DELETE", r"/api/shared-links/([^/]+)")
    def _delete_link(h, m, q, b):
        del server.DATA.shared_links[m.group(1)]
        return None
