#!/usr/bin/env python3
"""Shows what older Immich servers lack compared with the pinned spec (compatibility report).

The generated DTOs follow the pinned spec strictly: a required, non-null property has no default. A server
older than the pinned spec that does not send such a property would make the whole response fail to decode.
Give this script the OpenAPI specs of the oldest server versions the app should support (for example the
`open-api/immich-openapi-specs.json` of the Immich tags v3.0.0, v3.1.0, ...) and it prints

- the generated operations an older server does not have, and
- the required response properties older servers do not send, as ready-to-paste `propertyOverrides`
  entries for config.json (an override makes the property optional: `T? = null`).

    python3 tools/api-gen/compat.py path/to/immich-openapi-v3.0.0.json path/to/immich-openapi-v3.2.0.json ...

It never writes anything. Stdlib only.
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import generate  # noqa: E402


def version_of(spec: dict) -> tuple:
    return tuple(int(x) for x in re.findall(r"\d+", spec.get("info", {}).get("version", "0")))


def label(version: tuple) -> str:
    return "v" + ".".join(str(x) for x in version)


def operation_ids(spec: dict) -> set:
    return {op["operationId"] for item in spec["paths"].values() for m, op in item.items()
            if m in generate.METHOD_ORDER}


def type_name(prop: dict) -> str:
    if "$ref" in prop:
        return prop["$ref"].rsplit("/", 1)[-1]
    if "allOf" in prop and len(prop["allOf"]) == 1:
        return type_name(prop["allOf"][0])
    if prop.get("type") == "array":
        return "array<%s>" % type_name(prop.get("items") or {})
    return str(prop.get("type"))


def first_stable_index(flags: list):
    """Index of the first entry from which every later entry is True, or None."""
    start = None
    for i, ok in enumerate(flags):
        if ok:
            start = i if start is None else start
        else:
            start = None
    return start


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="Compare the pinned spec with older Immich specs.")
    parser.add_argument("older_specs", nargs="+", help="OpenAPI JSON files of older server versions")
    parser.add_argument("--config", default=str(generate.DEFAULT_CONFIG))
    args = parser.parse_args(argv)

    with open(args.config, "r", encoding="utf-8") as fh:
        cfg = json.load(fh)
    spec_path = generate.resolve_spec(cfg)
    with open(spec_path, "r", encoding="utf-8") as fh:
        spec = json.load(fh)
    olds = []
    for path in args.older_specs:
        with open(path, "r", encoding="utf-8") as fh:
            old = json.load(fh)
        olds.append((version_of(old), old))
    olds.sort(key=lambda x: x[0])

    gen = generate.Generator(spec, cfg, str(spec_path))
    included, _ = gen.select_operations(gen.collect_operations())
    response_seeds = set()
    for op in included:
        gen.collect_refs(gen.success_response(op)[1], response_seeds)
    response_schemas = gen.reachable_schemas(response_seeds)

    print("Pinned spec: %s; compared with: %s" % (
        label(version_of(spec)), ", ".join(label(v) for v, _ in olds)))

    # Operations
    old_ids = [operation_ids(o) for _, o in olds]
    rows = []
    for op in included:
        flags = [op.id in ids for ids in old_ids]
        if all(flags):
            continue
        i = first_stable_index(flags)
        rows.append((op.id, "since %s" % label(olds[i][0]) if i is not None
                     else "newer than %s" % label(olds[-1][0])))
    print("\nGenerated operations that older servers lack (%d):" % len(rows))
    for op_id, since in sorted(rows):
        print("  %-28s %s" % (op_id, since))

    # Properties
    existing = set(cfg.get("propertyOverrides", {}))
    suggestions, type_changes = {}, {}
    for name in response_schemas:
        new_schema = spec["components"]["schemas"][name]
        required = set(new_schema.get("required", []))
        for prop, pschema in new_schema.get("properties", {}).items():
            key = "%s.%s" % (name, prop)
            non_null_required = prop in required and not pschema.get("nullable")
            flags, changed = [], None
            for version, old in olds:
                old_schema = old["components"]["schemas"].get(name)
                if old_schema is None:
                    flags.append(True)  # a type that is new as a whole is only reached through new properties
                    continue
                old_prop = old_schema.get("properties", {}).get(prop)
                if old_prop is None:
                    flags.append(not non_null_required)
                    continue
                optional_before = prop not in old_schema.get("required", []) or old_prop.get("nullable")
                flags.append(not (non_null_required and optional_before))
                if type_name(old_prop) != type_name(pschema):
                    changed = (version, type_name(old_prop), type_name(pschema))
            if changed:
                type_changes[key] = changed
            if not all(flags) and key not in existing:
                i = first_stable_index(flags)
                reason = ("added in %s; older servers do not send it" % label(olds[i][0]) if i is not None
                          else "newer than %s; older servers do not send it" % label(olds[-1][0]))
                suggestions[key] = {"required": False, "reason": reason}

    print("\nRequired response properties that older servers do not send (%d), suggested propertyOverrides "
          "not yet in config.json:" % len(suggestions))
    print(json.dumps(suggestions, indent=2, sort_keys=True) if suggestions else "  none")
    if type_changes:
        print("\nProperties whose type differs in an older spec (review by hand):")
        for key, (version, before, after) in sorted(type_changes.items()):
            print("  %s: %s in %s, %s now" % (key, before, label(version), after))
    return 0


if __name__ == "__main__":
    sys.exit(main())
