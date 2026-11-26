import contextlib
import io
import json
import os
import re
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ElementTree
from pathlib import Path

TOOL_DIR = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(TOOL_DIR))

import convert as c  # noqa: E402

# Fixtures go under the git-ignored cache directory, never the system temp directory.
TEST_TMP = TOOL_DIR / ".cache" / "tests"


def entries_for(*keys):
    return [c.KeyEntry(key, c.default_resource_name(key), "", number) for number, key in enumerate(keys, 1)]


def build(english, translations=None):
    sources = {"en": english}
    sources.update(translations or {})
    return c.build(entries_for(*english), sources)


def text(result, locale, key):
    return result.resources[locale][key].text


def items(result, locale, key):
    return result.resources[locale][key].items


class TempDirCase(unittest.TestCase):
    def setUp(self):
        TEST_TMP.mkdir(parents=True, exist_ok=True)
        holder = tempfile.TemporaryDirectory(dir=TEST_TMP)
        self.addCleanup(holder.cleanup)
        self.tmp = Path(holder.name)


class PlaceholderTests(unittest.TestCase):
    def test_named_argument_becomes_positional_string(self):
        self.assertEqual(text(build({"k": "Added to {album}"}), "en", "k"), "Added to %1$s")

    def test_numbers_follow_first_appearance_and_are_reused(self):
        self.assertEqual(text(build({"k": "{b} then {a} then {b}"}), "en", "k"), "%1$s then %2$s then %1$s")

    def test_translations_reuse_the_english_numbering(self):
        result = build(
            {"k": "{user} added {album}"},
            {"de": {"k": "{album} wurde von {user} angelegt"}},
        )
        self.assertEqual(text(result, "de", "k"), "%2$s wurde von %1$s angelegt")

    def test_translation_may_omit_but_not_invent_placeholders(self):
        result = build(
            {"k": "Hi {name} ({email})"},
            {"de": {"k": "Hallo {name}"}, "fr": {"k": "Salut {nom}"}},
        )
        self.assertEqual(text(result, "de", "k"), "Hallo %1$s")
        self.assertNotIn("fr", result.resources)
        self.assertEqual([(d.locale, d.code) for d in result.dropped], [("fr", "placeholder")])

    def test_number_arguments_are_integers_for_every_locale(self):
        result = build({"k": "Trash {count, number}"}, {"de": {"k": "Papierkorb {count}"}})
        self.assertEqual(text(result, "en", "k"), "Trash %1$d")
        self.assertEqual(text(result, "de", "k"), "Papierkorb %1$d")

    def test_date_and_time_arguments_are_preformatted_strings(self):
        result = build({"k": "On {when, date, long} at {t, time, short}"})
        self.assertEqual(text(result, "en", "k"), "On %1$s at %2$s")

    def test_whitespace_inside_braces_is_ignored(self):
        self.assertEqual(text(build({"k": "Hi { name }"}), "en", "k"), "Hi %1$s")

    def test_number_with_style_is_not_convertible(self):
        result = build({"k": "{n, number, percent} done"})
        self.assertEqual([s.code for s in result.skipped], ["arg-style"])


class PluralTests(unittest.TestCase):
    def test_whole_message_plural_becomes_plurals(self):
        result = build({"k": "{count, plural, one {# item} other {# items}}"})
        self.assertEqual(result.resources["en"]["k"].kind, "plurals")
        self.assertEqual(items(result, "en", "k"), {"one": "%1$d item", "other": "%1$d items"})

    def test_nested_number_argument_uses_the_count(self):
        result = build({"k": "{count, plural, one {{count, number} Album} other {{count, number} Albums}}"})
        self.assertEqual(items(result, "en", "k"), {"one": "%1$d Album", "other": "%1$d Albums"})

    def test_other_arguments_follow_the_count(self):
        result = build({"k": "{n, plural, one {# photo in {album}} other {# photos in {album}}}"})
        self.assertEqual(items(result, "en", "k"), {"one": "%1$d photo in %2$s", "other": "%1$d photos in %2$s"})

    def test_all_quantities_are_emitted_in_canonical_order(self):
        message = "{n, plural, other {# o} many {# m} few {# f} two {# t} one {# n} zero {# z}}"
        result = build({"k": message})
        self.assertEqual(list(items(result, "en", "k")), ["zero", "one", "two", "few", "many", "other"])

    def test_exact_zero_without_count_is_ignored_and_reported(self):
        result = build({"k": "{count, plural, =0 {Unrated} one {# star} other {# stars}}"})
        self.assertEqual(items(result, "en", "k"), {"one": "%1$d star", "other": "%1$d stars"})
        self.assertEqual(result.notes, [("en", "k", "exact selector =0 ignored")])

    def test_exact_selector_standing_in_for_a_keyword_is_mapped(self):
        result = build({"k": "{count, plural, =1 {# stavka} few {# stavke} other {# stavki}}"})
        self.assertEqual(items(result, "en", "k"), {"one": "%1$d stavka", "few": "%1$d stavke", "other": "%1$d stavki"})

    def test_explicit_keyword_wins_over_exact_selector(self):
        result = build({"k": "{count, plural, =1 {# solo} one {# single} other {# many}}"})
        self.assertEqual(items(result, "en", "k")["one"], "%1$d single")

    def test_plural_without_other_is_not_convertible(self):
        result = build({"k": "{n, plural, one {# x}}"})
        self.assertEqual([s.code for s in result.skipped], ["plural-other"])

    def test_plural_embedded_in_a_sentence_skips_the_key_everywhere(self):
        result = build(
            {"k": "Add {n, plural, one {# item} other {# items}} to album"},
            {"de": {"k": "{n, plural, one {# Ding} other {# Dinge}} hinzufügen"}},
        )
        self.assertEqual([s.code for s in result.skipped], ["plural-embedded"])
        self.assertEqual(result.resources, {"en": {}})

    def test_select_ordinal_offset_and_multiple_plurals_are_skipped(self):
        result = build(
            {
                "ord": "{n, selectordinal, one {#st} other {#th}}",
                "off": "{n, plural, offset:1 one {# a} other {# b}}",
                "two": "{a, plural, other {# a}} {b, plural, other {# b}}",
            }
        )
        self.assertEqual(
            {s.entry.key: s.code for s in result.skipped},
            {"ord": "selectordinal", "off": "plural-offset", "two": "plural-multiple"},
        )

    def test_translation_wrapping_the_plural_in_text_is_distributed(self):
        result = build(
            {"k": "{count, plural, one {# person} other {# people}}"},
            {
                "ja": {"k": "{count, plural, other {#}} 人"},
                "fr": {"k": "Âge {count, plural, one {# an} other {# ans}} !"},
            },
        )
        self.assertEqual(items(result, "ja", "k"), {"other": "%1$d 人"})
        self.assertEqual(items(result, "fr", "k"), {"one": "Âge %1$d an !", "other": "Âge %1$d ans !"})
        self.assertEqual(result.dropped, [])

    def test_plain_translation_of_a_plural_applies_to_every_quantity(self):
        result = build({"k": "{count, plural, one {# item} other {# items}}"}, {"ja": {"k": "{count}件"}})
        self.assertEqual(items(result, "ja", "k"), {"other": "%1$d件"})

    def test_plural_translation_of_a_plain_message_is_dropped(self):
        result = build({"k": "Added {count}"}, {"ca": {"k": "{count, plural, one {# afegit} other {# afegits}}"}})
        self.assertNotIn("ca", result.resources)
        self.assertEqual([(d.locale, d.code) for d in result.dropped], [("ca", "kind-mismatch")])

    def test_plural_on_another_variable_is_dropped(self):
        result = build(
            {"k": "{count, plural, one {# a} other {# b}}"},
            {"de": {"k": "{anzahl, plural, one {# a} other {# b}}"}},
        )
        self.assertEqual([d.code for d in result.dropped], ["placeholder"])

    def test_pound_is_literal_outside_plurals(self):
        result = build({"k": "Photo # {n}", "p": "{n, plural, other {No. '#' is #}}"})
        self.assertEqual(text(result, "en", "k"), "Photo # %1$s")
        self.assertEqual(items(result, "en", "p"), {"other": "No. # is %1$d"})


class EscapingTests(unittest.TestCase):
    def render(self, message):
        return text(build({"k": message}), "en", "k")

    def test_apostrophes(self):
        self.assertEqual(self.render("Don't stop"), "Don\\'t stop")
        self.assertEqual(self.render("{name}'s birthday"), "%1$s\\'s birthday")

    def test_icu_quoting_rules(self):
        self.assertEqual(self.render("It''s"), "It\\'s")
        self.assertEqual(self.render("'{'x'}' and ''y''"), "{x} and \\'y\\'")
        self.assertEqual(self.render("rock 'n' roll"), "rock \\'n\\' roll")

    def test_double_quotes_and_backslashes(self):
        self.assertEqual(self.render('Say "hi"'), 'Say \\"hi\\"')
        self.assertEqual(self.render("a\\b \\u00e9"), "a\\\\b \\\\u00e9")

    def test_leading_at_and_question_mark_only(self):
        self.assertEqual(self.render("@home"), "\\@home")
        self.assertEqual(self.render("?why"), "\\?why")
        self.assertEqual(self.render("mail@home? yes"), "mail@home? yes")

    def test_leading_at_after_a_preserved_space_is_not_special(self):
        self.assertEqual(self.render(" @x"), "\\u0020@x")

    def test_leading_trailing_and_repeated_spaces_survive_aapt2_trimming(self):
        self.assertEqual(self.render("  indented"), "\\u0020\\u0020indented")
        self.assertEqual(self.render("Selected: "), "Selected:\\u0020")
        self.assertEqual(self.render("a   b"), "a \\u0020\\u0020b")
        self.assertEqual(self.render("{n} x "), "%1$s x\\u0020")
        self.assertEqual(self.render("a {n} b"), "a %1$s b")

    def test_newlines_and_tabs(self):
        self.assertEqual(self.render("a\nb\r\nc\td"), "a\\nb\\nc\\td")

    def test_xml_entities(self):
        self.assertEqual(self.render("Tom & Jerry 1 < 2 > 0 ]]>"), "Tom &amp; Jerry 1 &lt; 2 &gt; 0 ]]&gt;")

    def test_invisible_and_non_ascii_spaces_are_written_as_unicode_escapes(self):
        self.assertEqual(self.render("a\u00a0b\u202f\u200f\ufeff"), "a\\u00a0b\\u202f\\u200f\\ufeff")

    def test_other_unicode_is_written_as_is(self):
        self.assertEqual(self.render("Fête \U0001F389 日本語"), "Fête \U0001F389 日本語")

    def test_lone_surrogate_drops_the_translation(self):
        result = build({"k": "ok"}, {"de": {"k": "bad \ud800"}})
        self.assertEqual([d.code for d in result.dropped], ["invalid-char"])

    def test_percent_in_a_format_string_is_doubled(self):
        self.assertEqual(self.render("{n}% of 100%"), "%1$s%% of 100%%")
        self.assertFalse(build({"k": "{n}%"}).resources["en"]["k"].percent_literal)

    def test_percent_in_a_plain_string_is_left_alone_and_marked_unformatted(self):
        result = build({"k": "100% sure, 50% off"})
        self.assertEqual(text(result, "en", "k"), "100% sure, 50% off")
        self.assertIn(
            '<string name="immich_k" formatted="false">100% sure, 50% off</string>',
            c.render_file("en", result, "v1"),
        )

    def test_translation_percent_follows_the_english_signature(self):
        result = build({"k": "{n} done", "p": "Plain"}, {"de": {"k": "100 %", "p": "100 %"}})
        self.assertEqual(text(result, "de", "k"), "100 %%")
        self.assertEqual(text(result, "de", "p"), "100 %")
        self.assertTrue(result.resources["de"]["p"].percent_literal)

    def test_percent_in_plural_items_is_doubled(self):
        result = build({"k": "{n, plural, one {# of 100%} other {# of 100%}}"})
        self.assertEqual(items(result, "en", "k")["one"], "%1$d of 100%%")


class QualifierTests(unittest.TestCase):
    def test_mapping(self):
        expected = {
            "en": "values",
            "de": "values-de",
            "fil": "values-fil",
            "gsw": "values-gsw",
            "pt_BR": "values-pt-rBR",
            "nb_NO": "values-nb-rNO",
            "en_GB": "values-en-rGB",
            "de_CH": "values-de-rCH",
            "zh_Hans": "values-b+zh+Hans",
            "zh_Hant": "values-b+zh+Hant",
            "sr_Latn": "values-b+sr+Latn",
            "sr_Cyrl": "values-b+sr+Cyrl",
            "yue_Hant": "values-b+yue+Hant",
            "es_419": "values-b+es+419",
            "ca_valencia": "values-b+ca+valencia",
            "zh-Hans": "values-b+zh+Hans",
        }
        for locale, directory in expected.items():
            with self.subTest(locale=locale):
                self.assertEqual(c.values_dir_name(locale), directory)

    def test_legacy_language_codes_use_the_codes_android_reports(self):
        expected = {
            "he": "values-iw",
            "id": "values-in",
            "yi": "values-ji",
            "he_IL": "values-iw-rIL",
            "id_ID": "values-in-rID",
            "he_Latn": "values-b+iw+Latn",
            "iw": "values-iw",
            "in": "values-in",
        }
        for locale, directory in expected.items():
            with self.subTest(locale=locale):
                self.assertEqual(c.values_dir_name(locale), directory)

    def test_invalid_locale_names_are_rejected(self):
        for locale in ("x", "toolong", "de_C", "de_XX_YY", "12"):
            with self.subTest(locale=locale):
                with self.assertRaises(c.ConfigError):
                    c.android_qualifier(locale)

    def test_locales_that_map_to_one_directory_are_an_error(self):
        result = build({"k": "x"}, {"he": {"k": "a"}, "iw": {"k": "b"}})
        with self.assertRaises(c.ConfigError):
            c.plan_outputs(result, "v1")

    def test_locale_without_translated_keys_gets_no_file(self):
        result = build({"k": "x"}, {"de": {"k": "y"}, "sw": {"other_key": "z"}})
        self.assertEqual(
            sorted(c.plan_outputs(result, "v1")),
            ["values-de/immich_strings.xml", "values/immich_strings.xml"],
        )


class SkipReportingTests(unittest.TestCase):
    ENGLISH = {
        "tag": "See the <link>docs</link>",
        "bold": "<b>{user}</b> joined",
        "select": "{x, select, a {A} other {B}}",
        "embedded": "Age {n, plural, one {# year} other {# years}}",
        "broken": "Unclosed {name",
        "fine": "Photos",
    }

    def setUp(self):
        translations = {"de": {key: "übersetzt" for key in self.ENGLISH}}
        self.result = build(self.ENGLISH, translations)

    def test_unconvertible_keys_are_skipped_in_every_locale(self):
        self.assertEqual(
            {s.entry.key: s.code for s in self.result.skipped},
            {"tag": "tag", "bold": "tag", "select": "select", "embedded": "plural-embedded", "broken": "parse-error"},
        )
        self.assertEqual(list(self.result.resources["en"]), ["fine"])
        self.assertEqual(list(self.result.resources["de"]), ["fine"])

    def test_report_names_each_skipped_key_with_its_reason(self):
        sources = c.Sources({"en": self.ENGLISH}, Path("cache"), 0)
        outputs = c.plan_outputs(self.result, "v1")
        report = "\n".join(c.format_report(self.result, outputs, sources, "v1", False))
        self.assertIn("5 skipped", report)
        self.assertIn("tag: contains HTML-like tags or link placeholders", report)
        self.assertIn("embedded: plural embedded in surrounding text", report)
        self.assertIn("select: uses ICU select", report)

    def test_keys_missing_from_english_are_reported_not_emitted(self):
        result = c.build(entries_for("fine", "typo"), {"en": {"fine": "x"}})
        self.assertEqual([e.key for e in result.missing], ["typo"])
        self.assertEqual(list(result.resources["en"]), ["fine"])

    def test_bad_translation_only_drops_that_locale(self):
        result = build(
            {"k": "Hello {name}"},
            {"de": {"k": "Hallo <b>{name}</b>"}, "fr": {"k": "Salut {name}"}, "es": {"k": "  "}},
        )
        self.assertEqual([(d.locale, d.code) for d in result.dropped], [("de", "tag")])
        self.assertEqual(sorted(result.resources), ["en", "fr"])
        self.assertEqual(result.untranslated, ["es:k"])

    def test_audit_counts_reasons(self):
        lines = c.audit_lines(self.ENGLISH, False)
        self.assertIn("6 English messages: 1 convertible (1 strings, 0 plurals), 5 not:", lines[0])


class KeysFileTests(unittest.TestCase):
    def test_parsing(self):
        entries = c.parse_keys(
            "# comment\n"
            "# --- first section ---\n"
            "photos\n"
            "\n"
            "errors.cant_apply_changes   # trailing comment\n"
            "# --- second ---\n"
            "minFaces\n"
            "some-dashed.key\n"
            "media_chrome.mute -> immich_player_mute\n"
        )
        self.assertEqual(
            [(e.key, e.name, e.section) for e in entries],
            [
                ("photos", "immich_photos", "first section"),
                ("errors.cant_apply_changes", "immich_errors_cant_apply_changes", "first section"),
                ("minFaces", "immich_min_faces", "second"),
                ("some-dashed.key", "immich_some_dashed_key", "second"),
                ("media_chrome.mute", "immich_player_mute", "second"),
            ],
        )

    def test_errors_carry_the_line_number(self):
        cases = {
            "photos\nbad key\n": "keys.txt:2: invalid key",
            "photos\nphotos\n": "keys.txt:2: duplicate key 'photos'",
            "photos -> Bad-Name\n": "keys.txt:1: invalid Android resource name",
            "a -> immich_x\nb -> immich_x\n": "keys.txt:2: resource name 'immich_x' is already used",
            "a.b\na_b\n": "keys.txt:2: resource name 'immich_a_b' is already used",
        }
        for source, message in cases.items():
            with self.subTest(source=source):
                with self.assertRaises(c.ConfigError) as caught:
                    c.parse_keys(source)
                self.assertIn(message, str(caught.exception))

    def test_shipped_key_list_is_valid(self):
        entries = c.parse_keys((TOOL_DIR / "keys.txt").read_text(encoding="utf-8"))
        self.assertGreater(len(entries), 100)


class OutputFileTests(TempDirCase):
    def result(self):
        return build(
            {"photos": "Photos", "count": "{n, plural, one {# item} other {# items}}"},
            {"de": {"photos": "Fotos", "count": "{n, plural, one {# Element} other {# Elemente}}"}},
        )

    def test_files_are_marked_generated_and_credit_immich(self):
        outputs = c.plan_outputs(self.result(), "v9.9.9")
        for relative, content in outputs.items():
            with self.subTest(file=relative):
                self.assertIn("GENERATED FILE - DO NOT EDIT", content)
                self.assertIn("GNU AGPL-3.0", content)
                self.assertIn("https://github.com/immich-app/immich at v9.9.9", content)
                header = content.split("<!--", 1)[1].split("-->", 1)[0]
                self.assertNotIn("--", header)
        self.assertIn("i18n/de.json", outputs["values-de/immich_strings.xml"])

    def test_every_file_suppresses_lint_and_only_the_default_has_sections(self):
        result = build({"photos": "Photos"}, {"de": {"photos": "Fotos"}})
        result.kept[0] = c.KeyEntry("photos", "immich_photos", "navigation", 1)
        english = c.render_file("en", result, "v1")
        german = c.render_file("de", result, "v1")
        for content in (english, german):
            self.assertIn('xmlns:tools="http://schemas.android.com/tools" tools:ignore="all"', content)
        self.assertIn("<!-- navigation -->", english)
        self.assertNotIn("navigation", german)

    def test_xml_is_well_formed_for_awkward_content(self):
        result = build({"a": "Tom & Jerry <3 \"x\" 'y'", "b": "{n, plural, one {# <3} other {# & more}}"})
        root = ElementTree.fromstring(c.render_file("en", result, "v1"))
        self.assertEqual([child.tag for child in root], ["string", "plurals"])

    def test_apply_is_idempotent_and_removes_stale_generated_files(self):
        outputs = c.plan_outputs(self.result(), "v1")
        res = self.tmp / "res"
        stale = res / "values-xx"
        stale.mkdir(parents=True)
        (stale / c.OUTPUT_FILENAME).write_text("old", encoding="utf-8")
        keep = res / "values-yy"
        keep.mkdir()
        (keep / c.OUTPUT_FILENAME).write_text("old", encoding="utf-8")
        (keep / "strings.xml").write_text("<resources/>", encoding="utf-8")

        first = c.apply_outputs(res, outputs)
        self.assertEqual(sorted(first)[:2], ["create values-de/immich_strings.xml", "create values/immich_strings.xml"])
        self.assertIn("delete values-xx/immich_strings.xml", first)
        self.assertFalse(stale.exists())
        self.assertFalse((keep / c.OUTPUT_FILENAME).exists())
        self.assertTrue((keep / "strings.xml").exists())
        self.assertEqual(c.apply_outputs(res, outputs), [])

    def test_check_mode_writes_nothing(self):
        outputs = c.plan_outputs(self.result(), "v1")
        res = self.tmp / "res"
        res.mkdir()
        self.assertEqual(len(c.apply_outputs(res, outputs, check=True)), 2)
        self.assertEqual(list(res.iterdir()), [])

    def test_hand_written_resources_are_detected(self):
        values = self.tmp / "values"
        values.mkdir()
        (values / "strings.xml").write_text(
            '<resources><string name="app_name">x</string><plurals name="p"/></resources>', encoding="utf-8"
        )
        (values / c.OUTPUT_FILENAME).write_text(
            '<resources><string name="immich_a">x</string></resources>', encoding="utf-8"
        )
        self.assertEqual(sorted(c.hand_written_names(self.tmp)), ["app_name", "p"])


class CacheAndCommandLineTests(TempDirCase):
    def write_cache(self, ref="vTEST", sha_ok=True):
        cache = self.tmp / "cache" / ref
        cache.mkdir(parents=True)
        files = {
            "en": {"photos": "Photos", "errors": {"oops": "Oops {code}"}, "a_tag": "<b>x</b>"},
            "de": {"photos": "Fotos", "errors": {"oops": "Hoppla {code}"}},
            "pt_BR": {"photos": "Fotos"},
            "he": {"photos": "תמונות"},
            "sw": {"unrelated": "x"},
        }
        index = []
        for locale, data in files.items():
            raw = json.dumps(data, ensure_ascii=False).encode("utf-8")
            (cache / f"{locale}.json").write_bytes(raw)
            index.append({"name": f"{locale}.json", "sha": c.git_blob_sha(raw) if sha_ok else "0" * 40})
        (cache / "_index.json").write_text(json.dumps(index), encoding="utf-8")
        return self.tmp / "cache"

    def run_main(self, *args):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = c.main(list(args))
        return code, out.getvalue(), err.getvalue()

    def setup_project(self, keys="photos\nerrors.oops\nmissing_key\n"):
        cache = self.write_cache()
        keys_file = self.tmp / "keys.txt"
        keys_file.write_text(keys, encoding="utf-8")
        res = self.tmp / "res"
        res.mkdir()
        args = [
            "--offline", "--ref", "vTEST", "--cache-dir", str(cache), "--keys", str(keys_file), "--res-dir", str(res),
        ]
        return args, res

    def test_offline_cache_is_flattened(self):
        sources = c.fetch_sources("vTEST", self.write_cache(), offline=True)
        self.assertEqual(sources.messages["en"]["errors.oops"], "Oops {code}")
        self.assertEqual(sorted(sources.messages), ["de", "en", "he", "pt_BR", "sw"])

    def test_corrupt_cache_file_is_detected(self):
        cache = self.write_cache(sha_ok=False)
        with self.assertRaises(c.FetchError):
            c.fetch_sources("vTEST", cache, offline=True)

    def test_empty_offline_cache_is_an_error(self):
        with self.assertRaises(c.FetchError):
            c.fetch_sources("vNONE", self.tmp / "nothing", offline=True)

    def test_end_to_end(self):
        args, res = self.setup_project("photos\nerrors.oops\n")
        code, out, _ = self.run_main(*args)
        self.assertEqual(code, 0, out)
        written = sorted(p.parent.name for p in res.glob("*/immich_strings.xml"))
        self.assertEqual(written, ["values", "values-de", "values-iw", "values-pt-rBR"])
        german = (res / "values-de" / "immich_strings.xml").read_text(encoding="utf-8")
        self.assertIn('<string name="immich_errors_oops">Hoppla %1$s</string>', german)
        self.assertIn("legacy language codes: he -> values-iw", out)
        self.assertIn("1 without translated keys (sw)", out)
        self.assertEqual(self.run_main(*args, "--check")[0], 0)

    def test_check_fails_when_output_is_stale(self):
        args, res = self.setup_project("photos\n")
        self.assertEqual(self.run_main(*args)[0], 0)
        (res / "values-de" / "immich_strings.xml").write_text("tampered", encoding="utf-8")
        code, _, err = self.run_main(*args, "--check")
        self.assertEqual(code, 1)
        self.assertIn("update values-de/immich_strings.xml", err)

    def test_missing_key_fails_the_run(self):
        args, _ = self.setup_project()
        code, out, _ = self.run_main(*args)
        self.assertEqual(code, 1)
        self.assertIn("missing_key (keys.txt:3)", out)

    def test_clash_with_hand_written_resource_fails(self):
        args, res = self.setup_project("photos\n")
        (res / "values").mkdir()
        (res / "values" / "strings.xml").write_text(
            '<resources><string name="immich_photos">x</string></resources>', encoding="utf-8"
        )
        code, _, err = self.run_main(*args)
        self.assertEqual(code, 1)
        self.assertIn("already defined", err)

    def test_find_lists_matches_with_status(self):
        args, _ = self.setup_project("photos\n")
        code, out, _ = self.run_main(*args, "--find", "photos|tag")
        self.assertEqual(code, 0)
        self.assertIn("* photos  [ok string]", out)
        self.assertIn("a_tag  [skip: tag]", out)


def find_aapt2():
    explicit = os.environ.get("AAPT2")
    if explicit and Path(explicit).exists():
        return explicit
    for variable in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        root = os.environ.get(variable)
        if root:
            found = sorted(Path(root).glob("build-tools/*/aapt2"))
            if found:
                return str(found[-1])
    return None


AAPT2 = find_aapt2()


def parse_aapt2_dump(dump):
    """'string/name' or 'plurals/name' -> {config: text, or {quantity: text} for plurals}."""
    resources, current = {}, None
    lines = dump.splitlines()
    index = 0
    while index < len(lines):
        line = lines[index]
        index += 1
        resource = re.match(r"^    resource 0x[0-9a-f]+ (\w+/\w+)$", line)
        entry = re.match(r"^      \(([^)]*)\) (.*)$", line)
        if resource:
            current = resources.setdefault(resource.group(1), {})
        elif entry and current is not None:
            config, rest = entry.groups()
            if rest.startswith("(plurals)"):
                quantities = {}
                while index < len(lines) and re.match(r"^        \w+=\".*\"$", lines[index]):
                    quantity, value = lines[index].strip().split("=", 1)
                    quantities[quantity] = value[1:-1]
                    index += 1
                current[config] = quantities
                continue
            parts = [rest]
            while index < len(lines) and not re.match(r"^(    resource|      \(|  type)", lines[index]):
                parts.append(lines[index][6:] if lines[index].startswith("      ") else lines[index])
                index += 1
            current[config] = "\n".join(parts)[1:-1]
    return resources


@unittest.skipUnless(AAPT2, "aapt2 not found (set AAPT2 or ANDROID_HOME)")
class Aapt2RoundTripTests(TempDirCase):
    """Compile generated resources with the real aapt2 and compare what it stored."""

    MANIFEST = (
        '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="exp.test">'
        "<application /></manifest>"
    )

    def aapt2(self, *args):
        completed = subprocess.run([AAPT2, *args], capture_output=True, text=True, cwd=self.tmp)
        self.assertEqual(completed.returncode, 0, completed.stderr)
        return completed.stdout

    def compile_and_dump(self, result):
        res = self.tmp / "res"
        c.apply_outputs(res, c.plan_outputs(result, "vTEST"))
        (self.tmp / "AndroidManifest.xml").write_text(self.MANIFEST, encoding="utf-8")
        self.aapt2("compile", "--dir", str(res), "-o", "compiled.zip")
        self.aapt2("link", "--manifest", "AndroidManifest.xml", "-o", "out.apk", "compiled.zip")
        return self.aapt2("dump", "resources", "out.apk"), self.aapt2("dump", "configurations", "out.apk").split()

    def test_escaping_is_decoded_back_to_the_original_text(self):
        cases = [
            ("Don't stop", "Don't stop"),
            ("{name}'s birthday", "%1$s's birthday"),
            ('Say "hi" now', 'Say "hi" now'),
            ("@home", "@home"),
            ("?why", "?why"),
            ("  indented", "  indented"),
            ("Selected: ", "Selected: "),
            ("a   b", "a   b"),
            ("{n} x ", "%1$s x "),
            ("line1\nline2\n\nline4", "line1\nline2\n\nline4"),
            ("a\tb", "a\tb"),
            ("back\\slash \\u00e9 \\n", "back\\slash \\u00e9 \\n"),
            ("Tom & Jerry 1 < 2 > 0 ]]>", "Tom & Jerry 1 < 2 > 0 ]]>"),
            ("Photos\u00a0: 5\u202f", "Photos\u00a0: 5\u202f"),
            ("\u200fRTL\u200e \ufeff", "\u200fRTL\u200e \ufeff"),
            ("Party \U0001F389 time", "Party \U0001F389 time"),
            ("100% sure, 50% off", "100% sure, 50% off"),
            ("{n}% of 100%", "%1$s%% of 100%%"),
            ("'{'x'}' and ''y''", "{x} and 'y'"),
            ("Press '#' now #1", "Press '#' now #1"),
        ]
        english = {f"case_{number}": message for number, (message, _) in enumerate(cases)}
        dump, _ = self.compile_and_dump(build(english))
        stored = parse_aapt2_dump(dump)
        for number, (message, expected) in enumerate(cases):
            with self.subTest(message=message):
                self.assertEqual(stored[f"string/immich_case_{number}"][""], expected)

    def test_plurals_and_every_locale_form_are_accepted(self):
        locales = [
            "de", "de_CH", "pt_BR", "nb_NO", "en_GB", "fil", "gsw", "zh_Hans", "zh_Hant", "sr_Latn", "yue_Hant",
            "he", "id", "yi", "es_419",
        ]
        message = "{n, plural, one {# it's} other {# \"x\" @ 100%}}"
        result = build(
            {"p": message, "s": "Hi {name}"},
            {locale: {"p": message, "s": f"Hi {{name}} {locale}"} for locale in locales},
        )
        dump, configs = self.compile_and_dump(result)
        stored = parse_aapt2_dump(dump)
        self.assertEqual(stored["plurals/immich_p"][""], {"one": "%1$d it's", "other": '%1$d "x" @ 100%%'})
        expected = {
            "de", "de-rCH", "pt-rBR", "nb-rNO", "en-rGB", "fil", "gsw", "b+zh+Hans", "b+zh+Hant", "b+sr+Latn",
            "b+yue+Hant", "iw", "in", "ji", "es-r419",
        }
        self.assertTrue(expected <= set(configs), expected - set(configs))
        self.assertTrue({"he", "id", "yi"}.isdisjoint(configs))
        self.assertEqual(stored["string/immich_s"]["iw"], "Hi %1$s he")


if __name__ == "__main__":
    unittest.main()
