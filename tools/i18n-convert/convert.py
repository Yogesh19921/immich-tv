#!/usr/bin/env python3
"""Convert Immich i18n JSON files (ICU MessageFormat) into Android string resources.

Reads the keys listed in keys.txt from every locale file of the pinned Immich release and writes
app/src/main/res/values[-<qualifier>]/immich_strings.xml. See tools/i18n-convert/README.md for the
design decisions (escaping, plurals, locale qualifiers, legacy language codes).

Python 3.9+, standard library only.
"""

from __future__ import annotations

import argparse
import concurrent.futures
import hashlib
import json
import os
import re
import subprocess
import sys
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
from collections import Counter
from dataclasses import dataclass, field
from pathlib import Path
from typing import Callable, Dict, Iterator, List, Optional, Tuple

TOOL_DIR = Path(__file__).resolve().parent
REPO_ROOT = TOOL_DIR.parents[1]
DEFAULT_KEYS_FILE = TOOL_DIR / "keys.txt"
DEFAULT_CACHE_DIR = TOOL_DIR / ".cache"
DEFAULT_RES_DIR = REPO_ROOT / "app" / "src" / "main" / "res"

UPSTREAM_REPO = "immich-app/immich"
DEFAULT_REF = "v3.4.2"
SOURCE_LOCALE = "en"
RESOURCE_PREFIX = "immich_"
OUTPUT_FILENAME = "immich_strings.xml"

PLURAL_KEYWORDS = ("zero", "one", "two", "few", "many", "other")
EXACT_TO_KEYWORD = {0: "zero", 1: "one", 2: "two"}

# Android (all versions, see ResourcesImpl.adjustLanguageTag) matches resources against the
# pre-2002 ISO 639 codes, and aapt2 stores a directory's language verbatim, so the old codes must
# be used in directory names or the strings are never selected.
LEGACY_LANGUAGES = {"he": "iw", "id": "in", "yi": "ji"}

REASON_TEXT = {
    "parse-error": "invalid ICU MessageFormat syntax",
    "tag": "contains HTML-like tags or link placeholders",
    "select": "uses ICU select",
    "selectordinal": "uses ICU selectordinal",
    "plural-embedded": "plural embedded in surrounding text",
    "plural-multiple": "more than one plural in a message",
    "plural-offset": "plural uses offset:",
    "plural-selector": "unsupported plural selector",
    "plural-other": "plural without an 'other' form",
    "arg-style": "number argument with a style or skeleton",
    "kind-mismatch": "structure differs from the English message",
    "placeholder": "placeholder missing from the English message",
    "empty": "empty message",
    "invalid-char": "invalid Unicode in message",
}


class ConfigError(Exception):
    pass


class FetchError(Exception):
    pass


class IcuError(ValueError):
    pass


class Unsupported(Exception):
    def __init__(self, code: str, detail: str = "") -> None:
        super().__init__(detail or REASON_TEXT.get(code, code))
        self.code = code
        self.detail = detail or REASON_TEXT.get(code, code)


# --------------------------------------------------------------------------------------------
# ICU MessageFormat parsing (follows @formatjs/icu-messageformat-parser, which svelte-i18n uses)
# --------------------------------------------------------------------------------------------


@dataclass
class Text:
    text: str


@dataclass
class Arg:
    name: str
    kind: str = "simple"  # simple | number | date | time
    style: Optional[str] = None


@dataclass
class Pound:
    pass


@dataclass
class Tag:
    raw: str


@dataclass
class Plural:
    name: str
    ordinal: bool
    offset: int
    options: List[Tuple[str, list]]


@dataclass
class Select:
    name: str
    options: List[Tuple[str, list]]


class _Parser:
    def __init__(self, text: str) -> None:
        self.s = text
        self.i = 0
        self.n = len(text)

    def fail(self, message: str) -> None:
        raise IcuError(f"{message} (offset {self.i})")

    def peek(self, offset: int = 0) -> str:
        j = self.i + offset
        return self.s[j] if j < self.n else ""

    def skip_space(self) -> None:
        while self.i < self.n and self.s[self.i].isspace():
            self.i += 1

    def expect(self, char: str) -> None:
        if self.peek() != char:
            self.fail(f"expected '{char}'")
        self.i += 1

    def word(self) -> str:
        start = self.i
        while self.i < self.n and not self.s[self.i].isspace() and self.s[self.i] not in ",{}":
            self.i += 1
        return self.s[start:self.i]

    def message(self, depth: int, parent: Optional[str]) -> list:
        nodes: list = []
        literal: List[str] = []

        def flush() -> None:
            if literal:
                nodes.append(Text("".join(literal)))
                literal.clear()

        while self.i < self.n:
            char = self.s[self.i]
            following = self.peek(1)
            if char == "{":
                flush()
                nodes.append(self.argument(depth + 1))
            elif char == "}" and depth > 0:
                break
            elif char == "#" and parent in ("plural", "selectordinal"):
                flush()
                nodes.append(Pound())
                self.i += 1
            elif char == "<" and (following == "/" or (following.isascii() and following.isalpha())):
                flush()
                nodes.append(self.tag())
            elif char == "'":
                quoted = self.quote(parent)
                if quoted is None:
                    literal.append(char)
                    self.i += 1
                else:
                    literal.append(quoted)
            else:
                literal.append(char)
                self.i += 1
        flush()
        return nodes

    def tag(self) -> Tag:
        start = self.i
        end = self.s.find(">", self.i)
        self.i = self.n if end < 0 else end + 1
        return Tag(self.s[start:self.i])

    def quote(self, parent: Optional[str]) -> Optional[str]:
        # ICU apostrophe rules as implemented by formatjs: '' is a literal apostrophe, and an
        # apostrophe only starts quoted text when directly followed by { } < > (or # in a plural).
        following = self.peek(1)
        if following == "'":
            self.i += 2
            return "'"
        if following in ("{", "}", "<", ">") or (following == "#" and parent in ("plural", "selectordinal")):
            self.i += 1
            chars = [self.s[self.i]]
            self.i += 1
            while self.i < self.n:
                char = self.s[self.i]
                if char == "'":
                    if self.peek(1) == "'":
                        chars.append("'")
                        self.i += 1
                    else:
                        self.i += 1
                        break
                else:
                    chars.append(char)
                self.i += 1
            return "".join(chars)
        return None

    def argument(self, depth: int) -> object:
        self.expect("{")
        self.skip_space()
        name = self.word()
        if not name:
            self.fail("missing argument name")
        self.skip_space()
        if self.peek() == "}":
            self.i += 1
            return Arg(name)
        self.expect(",")
        self.skip_space()
        kind = self.word()
        self.skip_space()
        if kind in ("number", "date", "time"):
            style = None
            if self.peek() == ",":
                self.i += 1
                style = self.style()
            self.expect("}")
            return Arg(name, kind, style or None)
        if kind in ("plural", "selectordinal"):
            self.expect(",")
            self.skip_space()
            offset = self.offset()
            options = self.options(kind, depth)
            self.expect("}")
            return Plural(name, kind == "selectordinal", offset, options)
        if kind == "select":
            self.expect(",")
            options = self.options(kind, depth)
            self.expect("}")
            return Select(name, options)
        self.fail(f"unsupported argument type '{kind}'")
        raise AssertionError("unreachable")

    def style(self) -> str:
        start = self.i
        depth = 0
        while self.i < self.n:
            char = self.s[self.i]
            if char == "{":
                depth += 1
            elif char == "}":
                if depth == 0:
                    return self.s[start:self.i].strip()
                depth -= 1
            self.i += 1
        self.fail("unterminated argument")
        raise AssertionError("unreachable")

    def offset(self) -> int:
        if not self.s.startswith("offset:", self.i):
            return 0
        self.i += len("offset:")
        self.skip_space()
        start = self.i
        while self.i < self.n and self.s[self.i] in "0123456789":
            self.i += 1
        if start == self.i:
            self.fail("invalid plural offset")
        value = int(self.s[start:self.i])
        self.skip_space()
        return value

    def selector(self) -> str:
        if self.peek() == "=":
            start = self.i
            self.i += 1
            while self.i < self.n and self.s[self.i] in "0123456789":
                self.i += 1
            return self.s[start:self.i]
        return self.word()

    def options(self, kind: str, depth: int) -> List[Tuple[str, list]]:
        options: List[Tuple[str, list]] = []
        while True:
            self.skip_space()
            selector = self.selector()
            if not selector:
                break
            self.skip_space()
            self.expect("{")
            body = self.message(depth, kind)
            self.expect("}")
            options.append((selector, body))
        if not options:
            self.fail("expected at least one option")
        return options


def parse_icu(text: str) -> list:
    return _Parser(text).message(0, None)


def _walk(nodes: list) -> Iterator[object]:
    for node in nodes:
        yield node
        if isinstance(node, (Plural, Select)):
            for _, body in node.options:
                yield from _walk(body)


# --------------------------------------------------------------------------------------------
# Message structure: what Android can represent, and the argument signature taken from English
# --------------------------------------------------------------------------------------------


@dataclass
class Shape:
    plural: Optional[Plural]
    body: list
    before: list = field(default_factory=list)
    after: list = field(default_factory=list)


def classify(nodes: list, allow_wrapped: bool = False) -> Shape:
    """Check that a parsed message is something Android can represent.

    A message is either plain (text and simple arguments) or one plural. A plural that is wrapped in
    literal text is only accepted with allow_wrapped (used for translations): the text is then
    distributed over the plural's quantities, which is exactly equivalent.
    """
    everything = list(_walk(nodes))
    if any(isinstance(n, Tag) for n in everything):
        raise Unsupported("tag")
    if any(isinstance(n, Plural) and n.ordinal for n in everything):
        raise Unsupported("selectordinal")
    if any(isinstance(n, Select) for n in everything):
        raise Unsupported("select")
    for node in everything:
        if isinstance(node, Arg) and node.kind == "number" and node.style:
            raise Unsupported("arg-style", f"{{{node.name}, number, {node.style}}}")
    plurals = [n for n in everything if isinstance(n, Plural)]
    if not plurals:
        return Shape(None, nodes)
    if len(plurals) > 1:
        raise Unsupported("plural-multiple")
    plural = plurals[0]
    if plural.offset:
        raise Unsupported("plural-offset")
    if len(nodes) == 1:
        return Shape(plural, [])
    if not allow_wrapped:
        raise Unsupported("plural-embedded")
    position = nodes.index(plural)
    return Shape(plural, [], nodes[:position], nodes[position + 1:])


def _mentions_count(body: list, name: str) -> bool:
    return any(isinstance(n, Pound) or (isinstance(n, Arg) and n.name == name) for n in body)


def plural_bodies(plural: Plural) -> Tuple[Dict[str, list], List[str]]:
    """Map the plural's options to Android quantities.

    Android plurals select by CLDR category only, never by exact number. An exact selector
    (=0, =1, =2) survives only when it is just "the number plus a noun" (it mentions the count)
    and its keyword is not given explicitly; any other exact selector is ignored, because the
    keyword forms already cover those numbers and a special phrase would be wrong for the rest of
    the category.
    """
    keywords: Dict[str, list] = {}
    exact: Dict[int, list] = {}
    for selector, body in plural.options:
        if selector.startswith("="):
            if len(selector) == 1:
                raise Unsupported("plural-selector", "'=' without a number")
            exact.setdefault(int(selector[1:]), body)
        elif selector in PLURAL_KEYWORDS:
            keywords.setdefault(selector, body)
        else:
            raise Unsupported("plural-selector", f"unknown plural selector '{selector}'")
    ignored: List[str] = []
    for number, body in exact.items():
        keyword = EXACT_TO_KEYWORD.get(number)
        if keyword and keyword not in keywords and _mentions_count(body, plural.name):
            keywords[keyword] = body
        else:
            ignored.append(f"={number}")
    if "other" not in keywords:
        raise Unsupported("plural-other")
    return keywords, ignored


@dataclass
class Spec:
    """Argument signature of a key, derived from its English message and shared by all locales."""

    plural_arg: Optional[str]
    args: List[str]
    types: Dict[str, str]  # name -> "d" (number) | "s" (anything)

    @property
    def formatted(self) -> bool:
        return bool(self.args)

    def index(self, name: str) -> int:
        return self.args.index(name) + 1


def build_spec(shape: Shape) -> Spec:
    args: List[str] = []
    types: Dict[str, str] = {}

    def note(name: str, kind: str) -> None:
        if name not in types:
            args.append(name)
            types[name] = kind
        elif kind == "d":
            types[name] = "d"

    def scan(body: list, plural_name: Optional[str]) -> None:
        for node in body:
            if isinstance(node, Arg):
                numeric = node.kind == "number" or node.name == plural_name
                note(node.name, "d" if numeric else "s")

    if shape.plural is None:
        scan(shape.body, None)
        return Spec(None, args, types)
    name = shape.plural.name
    note(name, "d")
    for body in plural_bodies(shape.plural)[0].values():
        scan(body, name)
    return Spec(name, args, types)


# --------------------------------------------------------------------------------------------
# Rendering to Android resource text
# --------------------------------------------------------------------------------------------


@dataclass
class Rendered:
    kind: str  # "string" | "plurals"
    text: str = ""
    items: Dict[str, str] = field(default_factory=dict)
    percent_literal: bool = False
    notes: List[str] = field(default_factory=list)


def encode_text(text: str, first: bool, last: bool, formatted: bool) -> str:
    """Escape literal text for an Android <string>/<item> element (backslash escapes + XML)."""
    out: List[str] = []
    size = len(text)
    for i, char in enumerate(text):
        if char == "\\":
            out.append("\\\\")
        elif char == "'":
            out.append("\\'")
        elif char == '"':
            out.append('\\"')
        elif char == "\n":
            out.append("\\n")
        elif char == "\t":
            out.append("\\t")
        elif char == "%":
            out.append("%%" if formatted else "%")
        elif char == "&":
            out.append("&amp;")
        elif char == "<":
            out.append("&lt;")
        elif char == ">":
            out.append("&gt;")
        elif char == " ":
            # aapt2 trims the ends and collapses runs of whitespace; \u0020 survives both.
            keep = (first and i == 0) or (last and i == size - 1) or (i > 0 and text[i - 1] == " ")
            out.append("\\u0020" if keep else " ")
        elif char in "@?" and first and i == 0:
            out.append("\\" + char)
        else:
            category = unicodedata.category(char)
            if category == "Cs":
                raise Unsupported("invalid-char", f"unpaired surrogate U+{ord(char):04X}")
            if char == "\x00":
                continue
            if category in ("Cc", "Cf", "Zs", "Zl", "Zp") and ord(char) <= 0xFFFF:
                out.append(f"\\u{ord(char):04x}")
            elif ord(char) in (0xFFFE, 0xFFFF):
                out.append(f"\\u{ord(char):04x}")
            else:
                out.append(char)
    return "".join(out)


def _segments(body: list, spec: Spec) -> List[Tuple[str, str]]:
    segments: List[Tuple[str, str]] = []
    for node in body:
        if isinstance(node, Text):
            kind, value = "t", node.text.replace("\r\n", "\n").replace("\r", "\n")
        elif isinstance(node, Arg):
            if node.name not in spec.types:
                raise Unsupported("placeholder", f"unknown placeholder {{{node.name}}}")
            kind, value = "p", f"%{spec.index(node.name)}${spec.types[node.name]}"
        elif isinstance(node, Pound) and spec.plural_arg is not None:
            kind, value = "p", f"%{spec.index(spec.plural_arg)}$d"
        else:
            continue
        if kind == "t" and segments and segments[-1][0] == "t":
            segments[-1] = ("t", segments[-1][1] + value)
        elif kind == "p" or value:
            segments.append((kind, value))
    return segments


def _encode(segments: List[Tuple[str, str]], formatted: bool) -> str:
    last = len(segments) - 1
    return "".join(
        value if kind == "p" else encode_text(value, i == 0, i == last, formatted)
        for i, (kind, value) in enumerate(segments)
    )


def render(shape: Shape, spec: Spec) -> Rendered:
    """Render a parsed message against the English signature; raises Unsupported on mismatch."""
    if spec.plural_arg is None:
        if shape.plural is not None:
            raise Unsupported("kind-mismatch", "plural, but the English message is a plain string")
        segments = _segments(shape.body, spec)
        percent = not spec.formatted and any("%" in value for kind, value in segments if kind == "t")
        return Rendered("string", text=_encode(segments, spec.formatted), percent_literal=percent)

    notes: List[str] = []
    if shape.plural is None:
        # A plain translation of a plural message applies to every quantity.
        bodies = {"other": shape.body}
    else:
        if shape.plural.name != spec.plural_arg:
            raise Unsupported(
                "placeholder", f"plural on {{{shape.plural.name}}}, English plural is on {{{spec.plural_arg}}}"
            )
        bodies, ignored = plural_bodies(shape.plural)
        notes = [f"exact selector {selector} ignored" for selector in ignored]
    items = {
        quantity: _encode(_segments(shape.before + bodies[quantity] + shape.after, spec), True)
        for quantity in PLURAL_KEYWORDS
        if quantity in bodies
    }
    return Rendered("plurals", items=items, notes=notes)


# --------------------------------------------------------------------------------------------
# keys.txt
# --------------------------------------------------------------------------------------------

_SECTION = re.compile(r"^#\s*---\s*(.*?)\s*---\s*$")
_KEY = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_.-]*$")
_NAME = re.compile(r"^[a-z][a-z0-9_]*$")


@dataclass(frozen=True)
class KeyEntry:
    key: str
    name: str
    section: str
    line: int


def default_resource_name(key: str) -> str:
    snake = re.sub(r"(?<=[a-z0-9])(?=[A-Z])", "_", key)
    return RESOURCE_PREFIX + re.sub(r"[.\-]+", "_", snake).lower()


def parse_keys(text: str, origin: str = "keys.txt") -> List[KeyEntry]:
    entries: List[KeyEntry] = []
    key_lines: Dict[str, int] = {}
    name_keys: Dict[str, str] = {}
    section = ""
    for number, raw in enumerate(text.splitlines(), 1):
        line = raw.strip()
        if not line:
            continue
        if line.startswith("#"):
            match = _SECTION.match(line)
            if match:
                section = match.group(1)
            continue
        line = line.split("#", 1)[0].strip()
        key, arrow, override = (part.strip() for part in line.partition("->"))
        where = f"{origin}:{number}"
        if not _KEY.match(key):
            raise ConfigError(f"{where}: invalid key '{key}'")
        if arrow:
            if not _NAME.match(override):
                raise ConfigError(f"{where}: invalid Android resource name '{override}' (use [a-z][a-z0-9_]*)")
            name = override
        else:
            name = default_resource_name(key)
            if not _NAME.match(name):
                raise ConfigError(f"{where}: cannot derive a resource name from '{key}'; add '-> name'")
        if key in key_lines:
            raise ConfigError(f"{where}: duplicate key '{key}' (first on line {key_lines[key]})")
        if name in name_keys:
            raise ConfigError(f"{where}: resource name '{name}' is already used by '{name_keys[name]}'")
        key_lines[key] = number
        name_keys[name] = key
        entries.append(KeyEntry(key, name, section, number))
    return entries


# --------------------------------------------------------------------------------------------
# Locale -> Android resource qualifier
# --------------------------------------------------------------------------------------------


def android_qualifier(locale: str) -> str:
    """'de' -> 'de', 'pt_BR' -> 'pt-rBR', 'zh_Hans' -> 'b+zh+Hans', 'he' -> 'iw'."""
    tokens = re.split(r"[_-]", locale)
    language = tokens[0].lower()
    if not re.fullmatch(r"[a-z]{2,3}", language):
        raise ConfigError(f"unsupported locale name '{locale}'")
    script: Optional[str] = None
    region: Optional[str] = None
    variants: List[str] = []
    for token in tokens[1:]:
        if script is None and region is None and not variants and re.fullmatch(r"[A-Za-z]{4}", token):
            script = token.capitalize()
        elif region is None and not variants and re.fullmatch(r"[A-Za-z]{2}|[0-9]{3}", token):
            region = token.upper()
        elif re.fullmatch(r"[A-Za-z0-9]{5,8}|[0-9][A-Za-z0-9]{3}", token):
            variants.append(token.lower())
        else:
            raise ConfigError(f"unsupported locale name '{locale}'")
    language = LEGACY_LANGUAGES.get(language, language)
    if script or variants or (region is not None and region.isdigit()):
        return "b+" + "+".join(part for part in [language, script, region, *variants] if part)
    return language + (f"-r{region}" if region else "")


def values_dir_name(locale: str) -> str:
    if locale == SOURCE_LOCALE:
        return "values"
    return "values-" + android_qualifier(locale)


# --------------------------------------------------------------------------------------------
# Building
# --------------------------------------------------------------------------------------------


@dataclass
class Skipped:
    entry: KeyEntry
    code: str
    detail: str


@dataclass
class Dropped:
    locale: str
    key: str
    code: str
    detail: str


@dataclass
class BuildResult:
    entries: List[KeyEntry]
    missing: List[KeyEntry] = field(default_factory=list)
    skipped: List[Skipped] = field(default_factory=list)
    kept: List[KeyEntry] = field(default_factory=list)
    specs: Dict[str, Spec] = field(default_factory=dict)
    resources: Dict[str, Dict[str, Rendered]] = field(default_factory=dict)
    dropped: List[Dropped] = field(default_factory=list)
    untranslated: List[str] = field(default_factory=list)
    notes: List[Tuple[str, str, str]] = field(default_factory=list)


def flatten(data: dict, prefix: str = "") -> Dict[str, str]:
    out: Dict[str, str] = {}
    for key, value in data.items():
        if isinstance(value, dict):
            out.update(flatten(value, f"{prefix}{key}."))
        elif isinstance(value, str):
            out[f"{prefix}{key}"] = value
    return out


def _convert(message: str, spec: Optional[Spec]) -> Tuple[Spec, Rendered]:
    # The English message (spec is None) defines the key's shape; translations are adapted to it.
    shape = classify(parse_icu(message), allow_wrapped=spec is not None)
    spec = spec or build_spec(shape)
    return spec, render(shape, spec)


def build(entries: List[KeyEntry], sources: Dict[str, Dict[str, str]]) -> BuildResult:
    english = sources.get(SOURCE_LOCALE)
    if english is None:
        raise ConfigError(f"no {SOURCE_LOCALE} source messages")
    result = BuildResult(entries=list(entries))
    english_resources: Dict[str, Rendered] = {}
    for entry in entries:
        message = english.get(entry.key)
        if message is None:
            result.missing.append(entry)
            continue
        if not message.strip():
            result.skipped.append(Skipped(entry, "empty", REASON_TEXT["empty"]))
            continue
        try:
            spec, rendered = _convert(message, None)
        except IcuError as exc:
            result.skipped.append(Skipped(entry, "parse-error", str(exc)))
            continue
        except Unsupported as exc:
            result.skipped.append(Skipped(entry, exc.code, exc.detail))
            continue
        result.kept.append(entry)
        result.specs[entry.key] = spec
        english_resources[entry.key] = rendered
        result.notes.extend((SOURCE_LOCALE, entry.key, note) for note in rendered.notes)
    result.resources[SOURCE_LOCALE] = english_resources

    for locale in sorted(sources):
        if locale == SOURCE_LOCALE:
            continue
        translated: Dict[str, Rendered] = {}
        for entry in result.kept:
            message = sources[locale].get(entry.key)
            if message is None:
                continue
            if not message.strip():
                result.untranslated.append(f"{locale}:{entry.key}")
                continue
            try:
                _, rendered = _convert(message, result.specs[entry.key])
            except IcuError as exc:
                result.dropped.append(Dropped(locale, entry.key, "parse-error", str(exc)))
                continue
            except Unsupported as exc:
                result.dropped.append(Dropped(locale, entry.key, exc.code, exc.detail))
                continue
            translated[entry.key] = rendered
            result.notes.extend((locale, entry.key, note) for note in rendered.notes)
        if translated:
            result.resources[locale] = translated
    return result


# --------------------------------------------------------------------------------------------
# Output files
# --------------------------------------------------------------------------------------------


def _comment_safe(text: str) -> str:
    return re.sub(r"-{2,}", "-", text)


def render_file(locale: str, result: BuildResult, ref: str) -> str:
    default = locale == SOURCE_LOCALE
    resources = result.resources[locale]
    # Lint cannot be satisfied by editing generated text: quantity sets and typography come from
    # upstream translators, translations are partial by design and unused keys are shrunk away.
    lines = [
        '<?xml version="1.0" encoding="utf-8"?>',
        "<!--",
        "  GENERATED FILE - DO NOT EDIT. Regenerate: python3 tools/i18n-convert/convert.py",
        f"  Source: i18n/{_comment_safe(locale)}.json of https://github.com/{UPSTREAM_REPO} at "
        f"{_comment_safe(ref)} (GNU AGPL-3.0, see NOTICE.md).",
        "  Subset of tools/i18n-convert/keys.txt; keys a locale does not translate fall back to values/.",
        "-->",
        '<resources xmlns:tools="http://schemas.android.com/tools" tools:ignore="all">',
    ]
    section: Optional[str] = None
    wrote_entry = False
    for entry in result.kept:
        rendered = resources.get(entry.key)
        if rendered is None:
            continue
        if default and entry.section != section:
            section = entry.section
            if section:
                if wrote_entry:
                    lines.append("")
                lines.append(f"    <!-- {_comment_safe(section)} -->")
        wrote_entry = True
        if rendered.kind == "string":
            attribute = ' formatted="false"' if rendered.percent_literal else ""
            lines.append(f'    <string name="{entry.name}"{attribute}>{rendered.text}</string>')
        else:
            lines.append(f'    <plurals name="{entry.name}">')
            for quantity in PLURAL_KEYWORDS:
                if quantity in rendered.items:
                    lines.append(f'        <item quantity="{quantity}">{rendered.items[quantity]}</item>')
            lines.append("    </plurals>")
    lines.append("</resources>")
    return "\n".join(lines) + "\n"


def plan_outputs(result: BuildResult, ref: str) -> Dict[str, str]:
    """Relative path (values*/immich_strings.xml) -> file content, for every locale with strings."""
    outputs: Dict[str, str] = {}
    owners: Dict[str, str] = {}
    for locale in sorted(result.resources):
        if not result.resources[locale]:
            continue
        directory = values_dir_name(locale)
        if directory in owners:
            raise ConfigError(f"locales '{owners[directory]}' and '{locale}' both map to {directory}/")
        owners[directory] = locale
        outputs[f"{directory}/{OUTPUT_FILENAME}"] = render_file(locale, result, ref)
    return outputs


_NAME_ATTRIBUTE = re.compile(r'<(?:string|plurals|string-array|integer-array)\b[^>]*?\bname="([^"]+)"')


def hand_written_names(res_dir: Path) -> Dict[str, Path]:
    names: Dict[str, Path] = {}
    for path in sorted(res_dir.glob("values*/*.xml")):
        if path.name == OUTPUT_FILENAME:
            continue
        for match in _NAME_ATTRIBUTE.finditer(path.read_text(encoding="utf-8")):
            names.setdefault(match.group(1), path)
    return names


def apply_outputs(res_dir: Path, outputs: Dict[str, str], check: bool = False) -> List[str]:
    """Write the outputs and delete stale generated files. Returns a description of every change."""
    changes: List[str] = []
    for relative, content in sorted(outputs.items()):
        path = res_dir / relative
        existing = path.read_text(encoding="utf-8") if path.exists() else None
        if existing == content:
            continue
        changes.append(("create " if existing is None else "update ") + relative)
        if not check:
            path.parent.mkdir(parents=True, exist_ok=True)
            with open(path, "w", encoding="utf-8", newline="\n") as handle:
                handle.write(content)
    for path in sorted(res_dir.glob(f"values*/{OUTPUT_FILENAME}")):
        relative = f"{path.parent.name}/{OUTPUT_FILENAME}"
        if relative in outputs:
            continue
        changes.append("delete " + relative)
        if not check:
            path.unlink()
            if not any(path.parent.iterdir()):
                path.parent.rmdir()
    return changes


# --------------------------------------------------------------------------------------------
# Downloading and caching the Immich locale files
# --------------------------------------------------------------------------------------------


def git_blob_sha(data: bytes) -> str:
    return hashlib.sha1(b"blob %d\x00" % len(data) + data).hexdigest()


def http_get(url: str, accept: Optional[str] = None, token: Optional[str] = None, attempts: int = 3) -> bytes:
    headers = {"User-Agent": "immichtv-i18n-convert"}
    if accept:
        headers["Accept"] = accept
    if token and "api.github.com" in url:
        headers["Authorization"] = f"Bearer {token}"
    last: Optional[Exception] = None
    for attempt in range(attempts):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=60) as response:
                return response.read()
        except urllib.error.HTTPError as exc:
            last = exc
            if exc.code in (401, 403, 404):
                break
        except (urllib.error.URLError, TimeoutError, OSError) as exc:
            last = exc
            if "CERTIFICATE_VERIFY_FAILED" in str(exc):
                return _curl(url, headers)
        if attempt < attempts - 1:
            time.sleep(2 ** attempt)
    hint = ""
    if isinstance(last, urllib.error.HTTPError) and last.code == 403:
        hint = " (GitHub API rate limit? set GITHUB_TOKEN, or use --offline with a populated cache)"
    raise FetchError(f"cannot download {url}: {last}{hint}")


def _curl(url: str, headers: Dict[str, str]) -> bytes:
    # python.org builds of Python on macOS ship without a CA bundle; curl uses the system one.
    command = ["curl", "-fsSL", "--max-time", "60", url]
    for name, value in headers.items():
        command += ["-H", f"{name}: {value}"]
    try:
        return subprocess.run(command, check=True, capture_output=True).stdout
    except (OSError, subprocess.CalledProcessError) as exc:
        raise FetchError(f"cannot download {url}: {exc}") from exc


def list_remote_locales(ref: str, token: Optional[str]) -> List[Dict[str, object]]:
    url = f"https://api.github.com/repos/{UPSTREAM_REPO}/contents/i18n?ref={urllib.parse.quote(ref, safe='')}"
    listing = json.loads(http_get(url, accept="application/vnd.github+json", token=token))
    if not isinstance(listing, list):
        raise FetchError(f"unexpected response listing i18n/ at {ref}")
    return [
        {"name": item["name"], "sha": item.get("sha"), "size": item.get("size")}
        for item in listing
        if item.get("type") == "file" and str(item.get("name", "")).endswith(".json")
    ]


@dataclass
class Sources:
    messages: Dict[str, Dict[str, str]]
    cache_dir: Path
    downloaded: int


def fetch_sources(
    ref: str,
    cache_root: Path,
    offline: bool = False,
    refresh: bool = False,
    token: Optional[str] = None,
    log: Callable[[str], None] = lambda message: None,
) -> Sources:
    cache = cache_root / re.sub(r"[^A-Za-z0-9._-]", "_", ref)
    index_path = cache / "_index.json"
    index: Optional[List[Dict[str, object]]] = None
    if index_path.exists() and (offline or not refresh):
        index = json.loads(index_path.read_text(encoding="utf-8"))
    if index is None and not offline:
        log(f"listing i18n/ at {ref}")
        index = list_remote_locales(ref, token)
        cache.mkdir(parents=True, exist_ok=True)
        index_path.write_text(json.dumps(index, indent=1) + "\n", encoding="utf-8")
    if index is None:
        index = [{"name": p.name} for p in sorted(cache.glob("*.json")) if not p.name.startswith("_")]
    if not index:
        raise FetchError(f"no cached locale files in {cache}; run once without --offline")

    pending: List[Dict[str, object]] = []
    for item in index:
        path = cache / str(item["name"])
        sha = item.get("sha")
        valid = path.exists() and (not sha or git_blob_sha(path.read_bytes()) == sha)
        if valid and not (refresh and not offline):
            continue
        if offline:
            raise FetchError(f"{path} is {'corrupt' if path.exists() else 'missing'} in the offline cache")
        pending.append(item)

    def download(item: Dict[str, object]) -> None:
        name = str(item["name"])
        url = f"https://raw.githubusercontent.com/{UPSTREAM_REPO}/{urllib.parse.quote(ref, safe='')}/i18n/{name}"
        data = http_get(url)
        if item.get("sha") and git_blob_sha(data) != item["sha"]:
            raise FetchError(f"{name}: downloaded content does not match the git blob {item['sha']}")
        (cache / name).write_bytes(data)

    if pending:
        log(f"downloading {len(pending)} locale files")
        cache.mkdir(parents=True, exist_ok=True)
        with concurrent.futures.ThreadPoolExecutor(max_workers=8) as pool:
            for future in [pool.submit(download, item) for item in pending]:
                future.result()

    messages: Dict[str, Dict[str, str]] = {}
    for item in index:
        name = str(item["name"])
        locale = name[: -len(".json")]
        try:
            data = json.loads((cache / name).read_text(encoding="utf-8"))
        except (OSError, ValueError) as exc:
            raise FetchError(f"cannot read {cache / name}: {exc}; try --refresh") from exc
        messages[locale] = flatten(data)
    if SOURCE_LOCALE not in messages:
        raise FetchError(f"{SOURCE_LOCALE}.json is missing from i18n/ at {ref}")
    return Sources(messages, cache, len(pending))


# --------------------------------------------------------------------------------------------
# Command line
# --------------------------------------------------------------------------------------------


def _relative(path: Path) -> str:
    try:
        return str(path.resolve().relative_to(REPO_ROOT))
    except ValueError:
        return str(path)


def analyze_english(english: Dict[str, str]) -> Dict[str, Tuple[str, str]]:
    """key -> ("string" | "plurals", "") when convertible, else (skip code, detail)."""
    status: Dict[str, Tuple[str, str]] = {}
    for key, message in english.items():
        if not message.strip():
            status[key] = ("empty", REASON_TEXT["empty"])
            continue
        try:
            status[key] = (_convert(message, None)[1].kind, "")
        except IcuError as exc:
            status[key] = ("parse-error", str(exc))
        except Unsupported as exc:
            status[key] = (exc.code, exc.detail)
    return status


def find_keys(pattern: str, english: Dict[str, str], entries: List[KeyEntry]) -> List[str]:
    regex = re.compile(pattern, re.IGNORECASE)
    selected = {entry.key for entry in entries}
    status = analyze_english(english)
    lines: List[str] = []
    for key in sorted(english):
        message = english[key]
        if not (regex.search(key) or regex.search(message)):
            continue
        code, _ = status[key]
        label = f"ok {code}" if code in ("string", "plurals") else f"skip: {code}"
        shown = message.replace("\n", "\\n")
        shown = shown if len(shown) <= 90 else shown[:87] + "..."
        lines.append(f"{'*' if key in selected else ' '} {key}  [{label}]  {shown}")
    return lines


def audit_lines(english: Dict[str, str], verbose: bool) -> List[str]:
    status = analyze_english(english)
    counts = Counter(code for code, _ in status.values())
    convertible = counts["string"] + counts["plurals"]
    lines = [
        f"{len(status)} English messages: {convertible} convertible "
        f"({counts['string']} strings, {counts['plurals']} plurals), {len(status) - convertible} not:"
    ]
    for code, count in counts.most_common():
        if code in ("string", "plurals"):
            continue
        lines.append(f"  {count:>5}  {code}: {REASON_TEXT.get(code, code)}")
        if verbose:
            lines += [f"           {key}" for key in sorted(k for k, (c, _) in status.items() if c == code)]
    return lines


def format_report(result: BuildResult, outputs: Dict[str, str], sources: Sources, ref: str, verbose: bool) -> List[str]:
    english = result.resources[SOURCE_LOCALE]
    strings = sum(1 for r in english.values() if r.kind == "string")
    plurals = len(english) - strings
    locales = sorted(loc for loc, res in result.resources.items() if res and loc != SOURCE_LOCALE)
    empty = sorted(loc for loc in sources.messages if loc != SOURCE_LOCALE and loc not in locales)
    size = sum(len(content.encode("utf-8")) for content in outputs.values())
    lines = [
        f"Immich i18n {ref}: {len(sources.messages)} locale files ({_relative(sources.cache_dir)})",
        f"keys.txt: {len(result.entries)} keys -> {len(result.kept)} emitted "
        f"({strings} strings, {plurals} plurals), {len(result.skipped)} skipped, {len(result.missing)} missing",
        f"locales: English (values/) + {len(locales)} translations; "
        f"{len(empty)} without translated keys{' (' + ', '.join(empty) + ')' if empty else ''}",
        f"output: {len(outputs)} files, {size / 1024:.1f} KB",
    ]
    remapped = [
        f"{loc} -> {values_dir_name(loc)}"
        for loc in locales
        if re.split(r"[_-]", loc)[0].lower() in LEGACY_LANGUAGES
    ]
    if remapped:
        lines.append("legacy language codes: " + ", ".join(remapped))
    if result.missing:
        lines.append(f"ERROR: {len(result.missing)} keys are not in {SOURCE_LOCALE}.json:")
        lines += [f"  {e.key} (keys.txt:{e.line})" for e in result.missing]
    if result.skipped:
        lines.append(f"skipped keys (not emitted in any locale), {len(result.skipped)}:")
        for item in result.skipped:
            lines.append(f"  {item.entry.key}: {item.detail}")
    if result.dropped:
        lines.append(f"dropped translations (English fallback), {len(result.dropped)}:")
        shown = result.dropped if verbose or len(result.dropped) <= 25 else result.dropped[:25]
        lines += [f"  {d.locale} {d.key}: {d.detail}" for d in shown]
        if len(shown) < len(result.dropped):
            lines.append(f"  ... {len(result.dropped) - len(shown)} more (use -v)")
    if result.untranslated:
        lines.append(f"empty translations ignored: {len(result.untranslated)}")
    if result.notes:
        grouped: Dict[Tuple[str, str], List[str]] = {}
        for locale, key, note in result.notes:
            grouped.setdefault((key, note), []).append(locale)
        lines.append("notes:")
        for (key, note), where in sorted(grouped.items()):
            detail = f": {', '.join(where)}" if verbose else ""
            lines.append(f"  {key}: {note} ({len(where)} locales{detail})")
    if verbose:
        lines.append("coverage (translated keys / emitted keys):")
        for locale in [SOURCE_LOCALE] + locales:
            lines.append(
                f"  {locale:<10} {len(result.resources[locale]):>4}/{len(result.kept)}  {values_dir_name(locale)}"
            )
    return lines


def run(args: argparse.Namespace) -> int:
    entries = parse_keys(args.keys.read_text(encoding="utf-8"), _relative(args.keys))
    sources = fetch_sources(
        args.ref,
        args.cache_dir,
        offline=args.offline,
        refresh=args.refresh,
        token=args.token,
        log=lambda message: print(message, file=sys.stderr),
    )
    if args.find:
        print("\n".join(find_keys(args.find, sources.messages[SOURCE_LOCALE], entries)))
        return 0
    if args.audit:
        print("\n".join(audit_lines(sources.messages[SOURCE_LOCALE], args.verbose)))
        return 0

    result = build(entries, sources.messages)
    clashes = hand_written_names(args.res_dir) if args.res_dir.exists() else {}
    for entry in result.kept:
        if entry.name in clashes:
            raise ConfigError(
                f"keys.txt:{entry.line}: resource name '{entry.name}' is already defined in "
                f"{_relative(clashes[entry.name])}"
            )
    outputs = plan_outputs(result, args.ref)
    changes = apply_outputs(args.res_dir, outputs, check=args.check)

    print("\n".join(format_report(result, outputs, sources, args.ref, args.verbose)))
    if args.check:
        if changes:
            print("generated resources are out of date:\n  " + "\n  ".join(changes), file=sys.stderr)
            print("run: python3 tools/i18n-convert/convert.py", file=sys.stderr)
        else:
            print("generated resources are up to date")
        return 1 if changes or result.missing else 0
    print(f"wrote {len(changes)} changes under {_relative(args.res_dir)}" if changes else "no changes")
    return 1 if result.missing else 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Convert Immich i18n JSON files into Android string resources "
        "(app/src/main/res/values*/immich_strings.xml).",
    )
    parser.add_argument("--ref", default=DEFAULT_REF, help=f"Immich git tag/commit to convert (default {DEFAULT_REF})")
    parser.add_argument("--offline", action="store_true", help="use the local cache only, never the network")
    parser.add_argument("--refresh", action="store_true", help="download the locale files again even if cached")
    parser.add_argument(
        "--keys", type=Path, default=DEFAULT_KEYS_FILE, help="key list (default tools/i18n-convert/keys.txt)"
    )
    parser.add_argument("--res-dir", type=Path, default=DEFAULT_RES_DIR, help="Android res directory to write into")
    parser.add_argument("--cache-dir", type=Path, default=DEFAULT_CACHE_DIR, help="download cache (git-ignored)")
    parser.add_argument(
        "--check", action="store_true", help="write nothing; exit 1 if the output is stale or keys are missing"
    )
    parser.add_argument(
        "--find", metavar="REGEX", help="list English keys/messages matching REGEX with their convertibility"
    )
    parser.add_argument(
        "--audit", action="store_true", help="count how many English messages are convertible, by skip reason"
    )
    parser.add_argument("-v", "--verbose", action="store_true", help="print per-locale coverage and every note")
    return parser


def main(argv: Optional[List[str]] = None) -> int:
    args = build_parser().parse_args(argv)
    args.token = os.environ.get("GITHUB_TOKEN")
    try:
        return run(args)
    except (ConfigError, FetchError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
