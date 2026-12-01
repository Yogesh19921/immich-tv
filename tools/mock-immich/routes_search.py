"""Mock server plugin: search the way the Immich mobile app does.

Routes
    POST /api/search/metadata   file name / description / OCR text plus every filter of MetadataSearchDto
    POST /api/search/smart      "CLIP" search: ranks the library by how many words of the query describe an asset
    GET  /api/search/suggestions   countries, states, cities, camera makes, camera models and lens models

Filters honoured (as the real server does): personIds and tagIds (an asset must have all of them), country / state / city,
make / model, takenAfter / takenBefore (instants with an offset, compared with the asset's UTC capture time), type,
isFavorite, isNotInAlbum, rating, visibility (absent: everything but the locked folder, so also the archive and the hidden
assets, which the app has to drop again).
Smart search matches the words of the query against places, people, tags, descriptions, cameras, years and months, plus
"video(s)" and "favorite(s)": try "Paris", "video", "favorite", "Mia", "holiday", "iphone", "2024", "april", "sunset".
Paging behaves like the real server: `total` and `count` are the size of the returned page (not of all matches) and
`nextPage` is the next page number as a string, or null on the last page.

Demo data this plugin adds to every fresh server.Data (also after POST /__reset), so the filters have something to pick:
  - 8 more named people (the People tab and the picker get a list long enough to scroll and to filter),
  - 7 more cities, a Reykjavik without a state, so country -> state -> city has several levels and a gap,
  - tags Holiday, Family, Food, Nature and Receipts on some assets,
  - descriptions on some assets and OCR text on a few,
  - five cameras (also in the viewer's info panel) and star ratings,
  - two hidden assets (the motion parts of live photos), which only a search without a visibility returns.
"""
import datetime as dt
import re
import uuid

CAMERAS = [
    ("Google", "Pixel 4a"),
    ("Apple", "iPhone 13 Pro"),
    ("Apple", "iPhone 15"),
    ("Canon", "EOS R5"),
    ("SONY", "ILCE-7M3"),
]
LENS = "Pixel 4a back camera 4.38mm f/1.7"
LENSES = {  # the lens shown with each camera (the info panel must not pair a Pixel lens with an iPhone)
    "Pixel 4a": LENS,
    "iPhone 13 Pro": "iPhone 13 Pro back triple camera 5.7mm f/1.5",
    "iPhone 15": "iPhone 15 back dual wide camera 6.86mm f/1.6",
    "EOS R5": "RF24-70mm F2.8 L IS USM",
    "ILCE-7M3": "FE 24-70mm F2.8 GM",
}
RATINGS = [None, 3, 4, 5, None, 2, 5, 1]
HIDDEN_ASSETS = (150, 151)

EXTRA_PEOPLE = ["Liam", "Emma", "Oliver", "Sophia", "Lucas", "Mila", "Henry", "Zoe"]
EXTRA_CITIES = [  # (city, state, country, latitude, longitude)
    ("Munich", "Bavaria", "Germany", 48.1351, 11.5820),
    ("Hamburg", "Hamburg", "Germany", 53.5511, 9.9937),
    ("Lyon", "Auvergne-Rh\u00f4ne-Alpes", "France", 45.7640, 4.8357),
    ("Milan", "Lombardy", "Italy", 45.4642, 9.1900),
    ("Bergen", "Vestland", "Norway", 60.3913, 5.3221),
    ("Kyoto", "Kyoto", "Japan", 35.0116, 135.7681),
    ("Reykjav\u00edk", None, "Iceland", 64.1466, -21.9426),
]
TAGS = [  # (name, every n-th asset, offset)
    ("Holiday", 5, 0),
    ("Family", 7, 1),
    ("Food", 11, 3),
    ("Nature", 8, 4),
    ("Receipts", 17, 6),
]
DESCRIPTIONS = [
    "Sunset at the harbour",
    "Birthday dinner with the family",
    "Morning hike above the valley",
    "Coffee break on the terrace",
    "Street art in the old town",
    "Holiday market in the evening",
    "Rainy day walk by the river",
]
OCR_TEXTS = ["Caf\u00e9 Central", "Welcome", "Exit", "Museum of Art", "Platform 7", "Opening hours 9-18", "Station"]

STOPWORDS = {
    "a", "an", "the", "of", "in", "at", "on", "with", "and", "or", "to", "from", "for", "my", "me",
    "photo", "photos", "picture", "pictures", "image", "images", "pic", "pics",
}
VIDEO_WORDS = {"video", "videos", "movie", "movies", "clip", "clips"}
FAVORITE_WORDS = {"favorite", "favorites", "favourite", "favourites", "liked"}
MONTHS = ["january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december"]

UTC = dt.timezone.utc


def parse_instant(text):
    """Parses `2024-12-31T23:59:59.999Z` (Z or an offset, any number of fraction digits) into an aware UTC datetime."""
    s = text.strip()
    if s[-1:] in ("Z", "z"):
        s = s[:-1] + "+00:00"
    match = re.match(r"^(.*T\d\d:\d\d:\d\d)(?:\.(\d+))?(.*)$", s)
    if match:
        fraction = (match.group(2) or "")[:6].ljust(6, "0") if match.group(2) else ""
        s = match.group(1) + ("." + fraction if fraction else "") + match.group(3)
    d = dt.datetime.fromisoformat(s)
    if d.tzinfo is None:
        d = d.replace(tzinfo=UTC)
    return d.astimezone(UTC)


def install(server):
    def camera_of(a):
        return CAMERAS[(a["index"] * 7 + 3) % len(CAMERAS)]

    def rating_of(a):
        return RATINGS[a["index"] % len(RATINGS)]

    def file_name(a):
        return f"IMG_{a['index']:04d}.{'mp4' if a['video'] else 'jpg'}"

    def seed(data):
        if getattr(data, "search_seeded", False):
            return
        data.search_seeded = True
        data.search_ocr = {}
        original_people = list(data.people)
        first_new_person = len(data.people)
        for n, name in enumerate(EXTRA_PEOPLE):
            pid = str(uuid.UUID(int=0x9E0000000000000000000000 + first_new_person + n))
            data.people[pid] = {"id": pid, "name": name, "hidden": False, "favorite": False, "birth": None}
        new_people = list(data.people)[first_new_person:]
        tag_ids = []
        for n, (name, _, _) in enumerate(TAGS):
            tid = str(uuid.UUID(int=0x7A6000000000000000000000 + n))
            data.tags[tid] = {"id": tid, "name": name}
            tag_ids.append(tid)
        for a in data.assets.values():
            i = a["index"]
            if i % 4 == 1:
                a["city"] = EXTRA_CITIES[(i // 4) % len(EXTRA_CITIES)]
            if i % 6 == 0:
                a["people"].append(new_people[(i // 6) % len(new_people)])
            if i % 3 == 0 and a["people"] and a["people"][0] in original_people[:3]:  # group photos: the next named person is in them too
                partner = original_people[(original_people.index(a["people"][0]) + 1) % 3]
                if partner not in a["people"]:
                    a["people"].append(partner)
            for tid, (_, every, offset) in zip(tag_ids, TAGS):
                if i % every == offset:
                    a["tags"].append(tid)
            if i % 5 == 2 and not a["description"]:
                a["description"] = DESCRIPTIONS[(i // 5) % len(DESCRIPTIONS)]
            if i % 9 == 4:
                data.search_ocr[a["id"]] = OCR_TEXTS[(i // 9) % len(OCR_TEXTS)]
            if i in HIDDEN_ASSETS:
                a["visibility"] = "hidden"

    # Every fresh Data (the one that exists now and the ones POST /__reset creates) gets the demo data.
    original_init = server.Data.__init__

    def init(self, *args, **kwargs):
        original_init(self, *args, **kwargs)
        seed(self)

    server.Data.__init__ = init
    seed(server.DATA)

    # The viewer's info panel shows the same camera and rating the filters use.
    original_asset_dto = server.asset_dto

    def asset_dto(a, with_exif=True):
        dto = original_asset_dto(a, with_exif)
        exif = dto.get("exifInfo")
        if exif is not None:
            exif["make"], exif["model"] = camera_of(a)
            exif["lensModel"] = LENSES.get(exif["model"], LENS)
            exif["rating"] = rating_of(a)
        return dto

    server.asset_dto = asset_dto

    # ---- Matching ------------------------------------------------------------------------

    def matches(a, f, in_album):
        if a["deleted"] or a["trashed"]:
            return False
        visibility = f.get("visibility")
        if visibility is None:
            if a["visibility"] == "locked":
                return False
        elif a["visibility"] != visibility:
            return False
        if f.get("isFavorite") is not None and a["favorite"] != bool(f["isFavorite"]):
            return False
        if f.get("isNotInAlbum") and a["id"] in in_album:
            return False
        if f.get("type") and f["type"] != ("VIDEO" if a["video"] else "IMAGE"):
            return False
        city, state, country = a["city"][:3]
        if f.get("city") and city != f["city"]:
            return False
        if f.get("state") and state != f["state"]:
            return False
        if f.get("country") and country != f["country"]:
            return False
        make, model = camera_of(a)
        if f.get("make") and make != f["make"]:
            return False
        if f.get("model") and model != f["model"]:
            return False
        if f.get("rating") is not None and rating_of(a) != f["rating"]:
            return False
        taken = a["taken"].replace(tzinfo=UTC)
        if f.get("takenAfter") and taken < parse_instant(f["takenAfter"]):
            return False
        if f.get("takenBefore") and taken > parse_instant(f["takenBefore"]):
            return False
        if any(p not in a["people"] for p in f.get("personIds") or []):
            return False
        if any(t not in a["tags"] for t in f.get("tagIds") or []):
            return False
        if f.get("originalFileName") and f["originalFileName"].lower() not in file_name(a).lower():
            return False
        if f.get("description") and f["description"].lower() not in (a["description"] or "").lower():
            return False
        if f.get("ocr") and f["ocr"].lower() not in server.DATA.search_ocr.get(a["id"], "").lower():
            return False
        return True

    def token_matches(a, token):
        if token in VIDEO_WORDS:
            return a["video"]
        if token in FAVORITE_WORDS:
            return a["favorite"]
        taken = a["taken"]
        if token == str(taken.year) or (len(token) >= 3 and MONTHS[taken.month - 1].startswith(token)):
            return True
        city, state, country = a["city"][:3]
        make, model = camera_of(a)
        words = [city, state, country, make, model, a["description"]]
        words += [server.DATA.tags[t]["name"] for t in a["tags"] if t in server.DATA.tags]
        words += [server.DATA.people[p]["name"] for p in a["people"] if p in server.DATA.people]
        return any(w and token in w.lower() for w in words)

    def smart_rank(assets, query):
        tokens = [t for t in re.findall(r"\w+", query.lower()) if t not in STOPWORDS]
        if not tokens:
            return sorted(assets, key=lambda a: a["taken"], reverse=True)
        scored = [(sum(token_matches(a, t) for t in tokens), a) for a in assets]
        scored = [(score, a) for score, a in scored if score > 0]
        scored.sort(key=lambda pair: (-pair[0], -pair[1]["taken"].timestamp()))
        return [a for _, a in scored]

    def run_search(body, smart):
        in_album = {aid for album in server.DATA.albums.values() for aid in album["assetIds"]}
        assets = [a for a in server.DATA.assets.values() if matches(a, body, in_album)]
        if smart and (body.get("query") or "").strip():
            assets = smart_rank(assets, body["query"])
        else:
            assets.sort(key=lambda a: a["taken"], reverse=body.get("order", "desc") != "asc")
        page = max(int(body.get("page") or 1), 1)
        size = max(int(body.get("size") or 100), 1)
        chunk = assets[(page - 1) * size: page * size]
        more = len(assets) > page * size
        return {
            "albums": {"total": 0, "count": 0, "items": [], "facets": []},
            "assets": {
                "total": len(chunk), "count": len(chunk), "items": [server.asset_dto(a) for a in chunk], "facets": [],
                "nextPage": str(page + 1) if more else None, "nextCursor": None,
            },
        }

    # ---- Routes --------------------------------------------------------------------------

    @server.route("POST", r"/api/search/metadata")
    def _search_metadata(h, m, q, b):
        return run_search(b or {}, smart=False)

    @server.route("POST", r"/api/search/smart")
    def _search_smart(h, m, q, b):
        return run_search(b or {}, smart=True)

    @server.route("GET", r"/api/search/suggestions")
    def _suggestions(h, m, q, b):
        kind = q.get("type")
        if kind not in ("country", "state", "city", "camera-make", "camera-model", "camera-lens-model"):
            return (400, {"message": ["type must be one of the following values: country, state, city, camera-make, camera-model, camera-lens-model"], "error": "Bad Request", "statusCode": 400})
        values = set()
        for a in server.DATA.assets.values():
            if a["deleted"] or a["trashed"] or a["visibility"] not in ("archive", "timeline"):
                continue
            city, state, country = a["city"][:3]
            make, model = camera_of(a)
            if q.get("country") and country != q["country"]:
                continue
            if q.get("state") and state != q["state"]:
                continue
            if q.get("make") and make != q["make"]:
                continue
            if q.get("model") and model != q["model"]:
                continue
            values.add({"country": country, "state": state, "city": city, "camera-make": make, "camera-model": model,
                        "camera-lens-model": LENS}[kind])
        return sorted((v for v in values if v), key=str.lower)
