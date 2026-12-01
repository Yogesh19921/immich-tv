"""Mock server plugin: people management (edit, merge, create, statistics) and the faces found in photos.

Replaces the built-in `GET /api/people` and the person thumbnail, and adds:

    PUT  /api/people/{id}             name, isHidden, isFavorite, birthDate (null clears it), featureFaceAssetId
    POST /api/people                  create a person
    POST /api/people/merge            {"ids": [target, source, ...]}
    POST /api/people/{id}/merge       {"ids": [source, ...]} (older servers)
    GET  /api/people/{id}/statistics  {"assets": N}
    GET  /api/faces?id={assetId}      the faces of a photo, with believable boxes
    PUT  /api/faces/{personId}        {"id": faceId}: give the face to that person

The library has the 5 people of the main mock (Mia, Noah and Ava are named, two are not) plus "Old Friend": hidden and
without photos, only listed with `withHidden=true`.

The faces are made up lazily from the people the mock library already has: every photo with people has one face per
person (laid out left to right in the 1440 px preview, which is the size the real server detects faces in), and every
third photo has an extra unassigned face. Photos without people have no faces, so "No faces found" can be tried too.
Writes change state: merging moves faces and photos to the target, giving a face to another person changes which
photos the person's page and the photo's info show, "use as person photo" changes the person's picture.

State lives on `server.DATA` (`people_faces`), so `POST /__reset` clears it.
"""
import datetime as dt
import random
import uuid

PREVIEW_LONG_SIDE = 1440
HIDDEN_PERSON = {"id": "00000000-9e00-0000-0000-0000000000ff", "name": "Old Friend", "hidden": True, "favorite": False, "birth": None}


def install(server):
    route = server.route

    # ---- State ----------------------------------------------------------------------------------

    def seed():
        """Adds one hidden person without photos, so that "Show hidden people" has something to show from the start."""
        data = server.DATA
        if not getattr(data, "people_seeded", False):
            data.people_seeded = True
            data.people.setdefault(HIDDEN_PERSON["id"], dict(HIDDEN_PERSON))

    def preview_size(a):
        w, h = a["w"], a["h"]
        if w >= h:
            return PREVIEW_LONG_SIDE, round(PREVIEW_LONG_SIDE * h / w)
        return round(PREVIEW_LONG_SIDE * w / h), PREVIEW_LONG_SIDE

    def boxes_for(a, count):
        """Boxes in preview pixels for `count` faces side by side in the upper part of the photo."""
        pw, ph = preview_size(a)
        rnd = random.Random(a["index"] * 7919 + 13)
        width = int(min(pw, ph) * rnd.uniform(0.17, 0.24))
        height = int(width * 1.25)
        boxes = []
        for k in range(count):
            cx = pw * (k + 1) / (count + 1) + rnd.uniform(-0.03, 0.03) * pw
            cy = ph * rnd.uniform(0.30, 0.48)
            x1 = int(max(0, min(pw - width, cx - width / 2)))
            y1 = int(max(0, min(ph - height, cy - height / 2)))
            boxes.append((x1, y1, x1 + width, y1 + height))
        return boxes

    def faces():
        data = server.DATA
        state = getattr(data, "people_faces", None)
        if state is None:
            state = data.people_faces = {}
            counter = 0
            for a in sorted(data.assets.values(), key=lambda x: x["index"]):
                owners = list(a["people"]) + ([None] if a["index"] % 3 == 1 else [])
                for owner, box in zip(owners, boxes_for(a, len(owners))):
                    counter += 1
                    face_id = str(uuid.UUID(int=0xFACE00000000000000000000 + counter))
                    state[face_id] = {"id": face_id, "asset": a["id"], "person": owner, "box": box}
        return state

    def faces_of_asset(asset_id):
        return [f for f in faces().values() if f["asset"] == asset_id]

    def sync_asset_people(asset_id):
        """Keeps the photo's list of people (what its info and the person timelines use) in step with its faces."""
        people = []
        for f in faces_of_asset(asset_id):
            if f["person"] in server.DATA.people and f["person"] not in people:
                people.append(f["person"])
        server.DATA.assets[asset_id]["people"] = people

    def person_assets(pid):
        out = set()
        for f in faces().values():
            a = server.DATA.assets.get(f["asset"])
            if f["person"] == pid and a and not a["deleted"] and not a["trashed"] and a["visibility"] in ("timeline", "archive"):
                out.add(a["id"])
        return out

    def face_dto(f):
        a = server.DATA.assets[f["asset"]]
        pw, ph = preview_size(a)
        x1, y1, x2, y2 = f["box"]
        person = server.DATA.people.get(f["person"])
        return {
            "id": f["id"], "imageWidth": pw, "imageHeight": ph, "boundingBoxX1": x1, "boundingBoxY1": y1,
            "boundingBoxX2": x2, "boundingBoxY2": y2, "sourceType": "machine-learning",
            "person": server.person_dto(person) if person else None,
        }

    def error(status, message):
        return (status, {"message": message, "error": "Error", "statusCode": status})

    # ---- Reading --------------------------------------------------------------------------------

    @route("GET", r"/api/people")
    def _people(h, m, q, b):
        seed()
        everybody = list(server.DATA.people.values())
        counts = {p["id"]: len(person_assets(p["id"])) for p in everybody}
        # What the real server does: favorites first, then named people, then the most photographed; hidden people last.
        everybody.sort(key=lambda p: (p["hidden"], not p["favorite"], not p["name"], -counts[p["id"]]))
        shown = [p for p in everybody if q.get("withHidden") == "true" or not p["hidden"]]
        page, size = int(q.get("page") or 1), int(q.get("size") or 500)
        chunk = shown[(page - 1) * size: page * size]
        return {
            "people": [server.person_dto(p) for p in chunk], "total": len(shown),
            "hidden": sum(1 for p in everybody if p["hidden"]), "hasNextPage": len(shown) > page * size,
        }

    @route("GET", r"/api/people/([^/]+)/statistics")
    def _statistics(h, m, q, b):
        pid = m.group(1)
        if pid not in server.DATA.people:
            return error(404, "Person not found")
        return {"assets": len(person_assets(pid))}

    @route("GET", r"/api/people/([^/]+)/thumbnail")
    def _thumbnail(h, m, q, b):
        person = server.DATA.people[m.group(1)]
        avatar = server.scenic_person(person)
        if avatar:
            return (200, avatar, "image/jpeg")
        feature = person.get("feature")
        if feature in server.DATA.assets:
            return (200, server.render(server.DATA.assets[feature], 200), "image/png")
        return (200, server.person_image(person), "image/png")

    @route("GET", r"/api/faces")
    def _faces(h, m, q, b):
        asset_id = q.get("id")
        if asset_id not in server.DATA.assets:
            return error(404, "Asset not found")
        return [face_dto(f) for f in faces_of_asset(asset_id)]

    # ---- Writing --------------------------------------------------------------------------------

    def apply_birth_date(person, body):
        if "birthDate" not in body:
            return None
        value = body["birthDate"]
        if value is None:
            person["birth"] = None
            return None
        try:
            date = dt.date.fromisoformat(str(value)[:10])
        except ValueError:
            return error(400, "birthDate must be a valid date")
        if date > dt.date.today():
            return error(400, "Birth date cannot be in the future")
        person["birth"] = date.isoformat()
        return None

    @route("POST", r"/api/people")
    def _create(h, m, q, b):
        b = b or {}
        pid = str(uuid.uuid4())
        person = {"id": pid, "name": b.get("name") or "", "hidden": bool(b.get("isHidden")), "favorite": bool(b.get("isFavorite")), "birth": None}
        failed = apply_birth_date(person, b)
        if failed:
            return failed
        server.DATA.people[pid] = person
        return (201, server.person_dto(person))

    @route("PUT", r"/api/people/([^/]+)")
    def _update(h, m, q, b):
        b = b or {}
        person = server.DATA.people[m.group(1)]
        failed = apply_birth_date(person, b)
        if failed:
            return failed
        feature = b.get("featureFaceAssetId")
        if feature is not None:
            if not any(f["person"] == person["id"] and f["asset"] == feature for f in faces().values()):
                return error(400, "Invalid assetId for feature face")
            person["feature"] = feature
        if "name" in b:
            person["name"] = b["name"] or ""
        if "isHidden" in b:
            person["hidden"] = bool(b["isHidden"])
        if "isFavorite" in b:
            person["favorite"] = bool(b["isFavorite"])
        return server.person_dto(person)

    def merge(target_id, source_ids):
        data = server.DATA
        target = data.people[target_id]
        results = []
        for sid in source_ids:
            source = data.people.get(sid)
            if source is None or sid == target_id:
                results.append({"id": sid, "success": False, "error": "not_found"})
                continue
            # Like the real server: the target keeps its own name and birth date, and takes the first one there is.
            if not target["name"] and source["name"]:
                target["name"] = source["name"]
            if not target["birth"] and source["birth"]:
                target["birth"] = source["birth"]
            touched = set()
            for f in faces().values():
                if f["person"] == sid:
                    f["person"] = target_id
                    touched.add(f["asset"])
            del data.people[sid]
            for asset_id in touched:
                sync_asset_people(asset_id)
            results.append({"id": sid, "success": True})
        return results

    @route("POST", r"/api/people/merge")
    def _merge(h, m, q, b):
        ids = (b or {}).get("ids") or []
        if len(ids) < 2:
            return error(400, "At least two people are required for merging")
        return merge(ids[0], ids[1:])

    @route("POST", r"/api/people/([^/]+)/merge")
    def _merge_legacy(h, m, q, b):
        return merge(m.group(1), (b or {}).get("ids") or [])

    @route("PUT", r"/api/faces/([^/]+)")
    def _reassign(h, m, q, b):
        person = server.DATA.people[m.group(1)]
        face = faces().get((b or {}).get("id"))
        if face is None:
            return error(400, "Face not found")
        face["person"] = person["id"]
        sync_asset_people(face["asset"])
        return server.person_dto(person)
