#!/usr/bin/env python3
"""Unit tests for generate.py on a synthetic spec that covers shapes the Immich spec does not contain (yet).

    python3 -m unittest discover -s tools/api-gen -p 'test_*.py'
"""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import generate  # noqa: E402


def ref(name):
    return {"$ref": "#/components/schemas/" + name}


def json_content(schema):
    return {"application/json": {"schema": schema}}


def op(operation_id, tags=("Things",), **extra):
    body = {"operationId": operation_id, "tags": list(tags), "responses": {"204": {"description": ""}}}
    body.update(extra)
    return body


SPEC = {
    "openapi": "3.0.0",
    "info": {"title": "t", "version": "9.9.9"},
    "paths": {
        "/things/{id}": {
            "get": op(
                "getThing",
                summary="Get a thing",
                description="Ends a comment */ and starts one /* here.",
                parameters=[
                    {"name": "id", "in": "path", "required": True, "schema": {"type": "string"}},
                    {"name": "kinds", "in": "query", "schema": {"type": "array", "items": ref("Kind")}},
                    {"name": "x-trace-id", "in": "header", "schema": {"type": "string"}},
                    {"name": "for", "in": "query", "schema": {"type": "string"}},
                    {"name": "limit", "in": "query", "required": True, "schema": {"type": "integer"}},
                ],
                responses={"200": {"description": "", "content": json_content(ref("Thing"))}},
            ),
            "delete": op(
                "deleteThing",
                parameters=[{"name": "id", "in": "path", "required": True, "schema": {"type": "string"}}],
                requestBody={"required": True, "content": json_content(ref("Names"))},
            ),
        },
        "/things": {
            "post": op(
                "createThing",
                requestBody={"required": True, "content": json_content(ref("Thing"))},
                responses={"201": {"description": "", "content": json_content({"type": "array", "items": ref("Thing")})}},
            ),
        },
        "/old": {"get": op("getOld", deprecated=True, responses={"200": {"description": ""}},
                           **{"x-immich-history": [{"version": "v1", "state": "Deprecated", "replacementId": "getNew"}]})},
        "/new": {"get": op("getNew", responses={"200": {"description": ""}})},
        "/upload": {"post": op("upload", requestBody={"content": {"multipart/form-data": {"schema": ref("Names")}}})},
        "/file": {"get": op("download", responses={"200": {"description": "",
                                                           "content": {"application/octet-stream": {"schema": {"type": "string"}}}}})},
        "/admin/x": {"get": op("adminThing", tags=("Things", "Things (admin)"))},
        "/other": {"get": op("otherThing", tags=("Other",))},
    },
    "components": {"schemas": {
        "Kind": {"type": "string", "enum": ["a-b", "unknown", "1x"]},
        "Level": {"type": "integer", "enum": [1, 2], "x-enum-varnames": ["Low", "High"]},
        "Names": {"type": "array", "items": {"type": "string"}},
        "Alias": ref("Kind"),
        "Unused": {"type": "object", "properties": {"a": {"type": "string"}}},
        "Thing": {
            "type": "object",
            "required": ["id", "kind", "tags", "big", "state"],
            "properties": {
                "id": {"type": "string"},
                "kind": ref("Kind"),
                "level": ref("Level"),
                "tags": {"type": "array", "items": {"type": "string", "nullable": True}},
                "big": {"type": "integer", "maximum": 9007199254740991},
                "in": {"type": "boolean"},
                "x-weird key": {"type": "string"},
                "copy": {"type": "string"},
                "parent": {"allOf": [ref("Thing")], "nullable": True},
                "free": {"type": "object"},
                "choice": {"oneOf": [{"type": "string"}, {"type": "integer"}]},
                "state": {"type": "string", "enum": ["on", "off"]},
                "colors": {"type": "array", "items": {"type": "string", "enum": ["red", "green"]}},
                "kinds": {"type": "array", "items": ref("Kind")},
                "alias": ref("Alias"),
                "rows": {"type": "array", "items": {"type": "object", "properties": {"a": {"type": "string"}}}},
                "maybe": {"type": ["string", "null"]},
                "text": {"type": "string", "description": "Has */ and $dollar and \"quote\""},
            },
        },
    }},
}

CONFIG = {
    "includeTags": ["Things"],
    "excludeTagSuffixes": ["(admin)"],
    "int64Properties": ["Thing.big"],
    "parameterRenames": {"getThing.for": "forDate"},
}


def generate_files(config=None):
    gen = generate.Generator(SPEC, dict(CONFIG, **(config or {})), "test-spec.json")
    rendered, included, skipped = gen.generate()
    return rendered, included, skipped, gen


class GeneratorTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.files, cls.included, cls.skipped, cls.gen = generate_files()
        cls.thing = cls.files["Thing.kt"]
        cls.api = cls.files["ImmichApi.kt"]

    def test_every_file_starts_with_the_generated_header(self):
        for name, text in self.files.items():
            self.assertTrue(text.startswith("// GENERATED by tools/api-gen - do not edit\n"), name)

    def test_operation_selection(self):
        self.assertEqual(["createThing", "deleteThing", "getNew", "getThing"], sorted(o.id for o in self.included))
        reasons = {o.id: category for o, category, _ in self.skipped}
        self.assertEqual("deprecated", reasons["getOld"])
        self.assertEqual("non-JSON request", reasons["upload"])
        self.assertEqual("non-JSON response", reasons["download"])
        self.assertEqual("tag excluded", reasons["adminThing"])
        self.assertEqual("tag not included", reasons["otherThing"])

    def test_deprecated_operation_can_be_kept(self):
        _, included, _, _ = generate_files({"keepDeprecatedOperations": ["getOld"]})
        self.assertIn("getOld", [o.id for o in included])

    def test_property_overrides_relax_or_retype_a_property(self):
        files, _, _, gen = generate_files({"propertyOverrides": {
            "Thing.id": {"required": False, "reason": "older servers omit it"},
            "Thing.text": {"type": "JsonElement", "reason": "send JsonNull to clear it"},
            "Thing.nothing": {"required": False},
        }})
        thing = files["Thing.kt"]
        self.assertIn("    val id: String? = null,\n", thing)
        self.assertIn("Optional although the spec requires it: older servers omit it.", thing)
        self.assertIn("    val text: JsonElement? = null,\n", thing)  # explicit nulls need a JsonElement
        self.assertIn("Typed as `JsonElement` on purpose: send JsonNull to clear it.", thing)
        self.assertIn("import kotlinx.serialization.json.JsonElement\n", thing)
        self.assertTrue(any("Thing.nothing" in w for w in gen.warnings))  # stale override is reported

    def test_unreferenced_schemas_are_pruned_unless_all_models_are_requested(self):
        self.assertNotIn("Unused.kt", self.files)
        files, _, _, _ = generate_files({"models": "all"})
        self.assertIn("Unused.kt", files)

    def test_nullability_and_defaults(self):
        self.assertIn("    val id: String,\n", self.thing)
        self.assertIn("    val tags: List<String?>,\n", self.thing)
        self.assertIn("    val kind: Kind = Kind.UNKNOWN,\n", self.thing)  # required enum
        self.assertIn("    val state: ThingState = ThingState.UNKNOWN,\n", self.thing)  # inline enum
        self.assertIn("    val level: Int? = null,\n", self.thing)  # integer enum is a plain Int
        self.assertIn("    val parent: Thing? = null,\n", self.thing)
        self.assertIn("    val maybe: String? = null,\n", self.thing)
        self.assertIn("    val choice: JsonElement? = null,\n", self.thing)
        self.assertIn("    val free: Map<String, JsonElement>? = null,\n", self.thing)
        self.assertIn("    val rows: List<ThingRows>? = null,\n", self.thing)

    def test_members_without_a_default_come_first(self):
        self.assertLess(self.thing.index("val id: String,"), self.thing.index("val kind: Kind"))

    def test_integers(self):
        self.assertIn("    val big: Long,\n", self.thing)  # int64Properties pattern

    def test_names_that_are_not_kotlin_identifiers(self):
        self.assertIn("    val `in`: Boolean? = null,\n", self.thing)
        self.assertIn('    @SerialName("x-weird key")\n    val xWeirdKey: String? = null,\n', self.thing)
        self.assertIn('    @SerialName("copy")\n    val copy_: String? = null,\n', self.thing)

    def test_enums(self):
        kind = self.files["Kind.kt"]
        self.assertIn('@SerialName("a-b") A_B("a-b"),', kind)
        self.assertIn('@SerialName("1x") VALUE_1X("1x"),', kind)
        self.assertIn('@SerialName("unknown") UNKNOWN("unknown");', kind)  # the spec's own value is the fallback
        self.assertEqual(1, kind.count("UNKNOWN("))
        self.assertIn("override fun toString(): String = value", kind)
        self.assertIn("const val LOW: Int = 1", self.files["Level.kt"])

    def test_enums_in_collections_get_lenient_serializers(self):
        self.assertIn("object KindLenientSerializer", self.files["Kind.kt"])
        self.assertIn("List<@Serializable(with = KindLenientSerializer::class) Kind>?", self.thing)
        self.assertIn("object ThingColorsLenientSerializer", self.thing)  # inline enum: serializer in the owner's file

    def test_alias_and_array_schemas_become_typealiases(self):
        self.assertIn("typealias Alias = Kind\n", self.files["Alias.kt"])
        self.assertIn("typealias Names = List<String>\n", self.files["Names.kt"])

    def test_api_signatures(self):
        self.assertIn('@HTTP(method = "DELETE", path = "things/{id}", hasBody = true)', self.api)
        self.assertIn("suspend fun deleteThing(\n        @Path(\"id\") id: String,\n        @Body names: Names,\n    )\n", self.api)
        self.assertIn('@POST("things")', self.api)
        self.assertIn("): List<Thing>\n", self.api)
        self.assertIn('@Query("for") forDate: String? = null,', self.api)  # parameterRenames
        self.assertIn('@Header("x-trace-id") xTraceId: String? = null,', self.api)
        self.assertIn('@Query("kinds") kinds: List<Kind>? = null,', self.api)
        # path first, then required query, optional ones last
        self.assertLess(self.api.index('@Path("id")'), self.api.index('@Query("limit")'))
        self.assertLess(self.api.index('@Query("limit")'), self.api.index('@Query("kinds")'))

    def test_comment_delimiters_in_descriptions_are_neutralized(self):
        self.assertNotIn("*/ and starts", self.api)
        self.assertIn("*&#47;", self.api)
        self.assertIn("/&#42;", self.api)
        self.assertIn("Has *&#47; and $dollar", self.thing)

    def test_output_is_deterministic(self):
        again, _, _, _ = generate_files()
        self.assertEqual(self.files, again)


if __name__ == "__main__":
    unittest.main()
