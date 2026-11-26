"""Mock server plugin: tags and stacks (the viewer's Tags panel, View stack / Unstack).

Seeds three tags (some photos carry "Family") and one stack (photos #60, #61, #62; #60 is the primary) at startup and
after every /__reset. Writes change the state, so tagging a photo shows up in its details.
"""
import uuid

SEED_TAGS = ["Family", "Holiday", "Food"]
STACK_ID = "5ac00000-0000-4000-8000-000000000001"
STACK_MEMBERS = (60, 61, 62)


def seed(data):
    for name in SEED_TAGS:
        tag_id = str(uuid.uuid5(uuid.NAMESPACE_DNS, "tag-" + name))
        data.tags[tag_id] = {"id": tag_id, "name": name}
    for asset in data.assets.values():
        if asset["index"] in STACK_MEMBERS:
            asset["stack"] = STACK_ID
    family = next(t for t in data.tags.values() if t["name"] == "Family")
    for asset in data.assets.values():
        if asset["index"] in (1, 2, 3):
            asset["tags"].append(family["id"])


def install(server):
    server.RESET_HOOKS.append(seed)

    @server.route("GET", r"/api/tags")
    def _tags(h, m, q, b):
        return [server.tag_dto(t) for t in server.DATA.tags.values()]

    @server.route("POST", r"/api/tags")
    def _create_tag(h, m, q, b):
        name = (b or {}).get("name", "").strip()
        if any(t["name"].lower() == name.lower() for t in server.DATA.tags.values()):
            return (400, {"message": "Tag already exists", "statusCode": 400})
        tag_id = str(uuid.uuid4())
        server.DATA.tags[tag_id] = {"id": tag_id, "name": name}
        return (201, server.tag_dto(server.DATA.tags[tag_id]))

    @server.route("PUT", r"/api/tags/([^/]+)/assets")
    def _tag_assets(h, m, q, b):
        tag_id = m.group(1)
        result = []
        for asset_id in (b or {}).get("ids", []):
            asset = server.DATA.assets[asset_id]
            if tag_id in asset["tags"]:
                result.append({"id": asset_id, "success": False, "error": "duplicate"})
            else:
                asset["tags"].append(tag_id)
                result.append({"id": asset_id, "success": True})
        return result

    @server.route("DELETE", r"/api/tags/([^/]+)/assets")
    def _untag_assets(h, m, q, b):
        tag_id = m.group(1)
        result = []
        for asset_id in (b or {}).get("ids", []):
            asset = server.DATA.assets[asset_id]
            if tag_id in asset["tags"]:
                asset["tags"].remove(tag_id)
                result.append({"id": asset_id, "success": True})
            else:
                result.append({"id": asset_id, "success": False, "error": "not_found"})
        return result

    @server.route("GET", r"/api/stacks/([^/]+)")
    def _stack(h, m, q, b):
        members = [a for a in server.DATA.assets.values() if a["stack"] == m.group(1)]
        if not members:
            raise KeyError(m.group(1))
        primary = min(members, key=lambda a: a["index"])
        return {"id": m.group(1), "primaryAssetId": primary["id"], "assets": [server.asset_dto(a) for a in members]}

    @server.route("POST", r"/api/stacks")
    def _create_stack(h, m, q, b):
        ids = (b or {}).get("assetIds", [])
        if len(ids) < 2:
            return (400, {"message": "A stack needs at least two assets", "statusCode": 400})
        stack_id = str(uuid.uuid4())
        for asset_id in ids:
            server.DATA.assets[asset_id]["stack"] = stack_id
        primary = min((server.DATA.assets[i] for i in ids), key=lambda a: a["index"])
        return (201, {"id": stack_id, "primaryAssetId": primary["id"], "assets": [server.asset_dto(server.DATA.assets[i]) for i in ids]})

    @server.route("DELETE", r"/api/stacks/([^/]+)")
    def _unstack(h, m, q, b):
        for asset in server.DATA.assets.values():
            if asset["stack"] == m.group(1):
                asset["stack"] = None
        return None
