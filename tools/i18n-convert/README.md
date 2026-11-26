# i18n-convert: Immich translations -> Android string resources

Immich TV is localized "for free" by reusing the official [Immich translations](https://github.com/immich-app/immich/tree/v3.4.2/i18n)
(89 locale files, AGPL-3.0, svelte-i18n / ICU MessageFormat). `convert.py` turns the keys listed in
`keys.txt` into Android resources:

```
app/src/main/res/values/immich_strings.xml              English (default)
app/src/main/res/values-de/immich_strings.xml           one file per translated locale
app/src/main/res/values-b+zh+Hans/immich_strings.xml    ...
```

The XML files are **generated, committed and never edited by hand**. Python 3.9+, standard library only.

## Usage

```bash
python3 tools/i18n-convert/convert.py              # download (cached), convert, write app/src/main/res/values*/
python3 tools/i18n-convert/convert.py --check      # CI: write nothing, exit 1 if the output is stale or a key is missing
python3 tools/i18n-convert/convert.py --offline    # use the cache only (tools/i18n-convert/.cache/, git-ignored)
python3 tools/i18n-convert/convert.py -v           # also print per-locale coverage and every note
python3 tools/i18n-convert/convert.py --find slideshow   # search English keys/messages, shows if a key is convertible
python3 tools/i18n-convert/convert.py --audit      # how many of Immich's messages are convertible, by skip reason
```

| Option | Meaning |
|---|---|
| `--ref REF` | Immich tag or commit (default `v3.4.2`). The cache is kept per ref. |
| `--refresh` | Download again even if cached. Files are verified against GitHub's git blob SHA-1. |
| `--keys FILE` | Key list (default `tools/i18n-convert/keys.txt`). |
| `--res-dir DIR` | Android `res/` directory to write into (default `app/src/main/res`). |
| `--cache-dir DIR` | Download cache (default `tools/i18n-convert/.cache`). |

Set `GITHUB_TOKEN` if the unauthenticated GitHub API rate limit gets in the way (only one API call is made per ref).
Exit code is 1 for unknown keys, a name clash with a hand-written resource, two locales that map to one directory,
or (with `--check`) stale output. Skipped keys and dropped translations are reported but are not errors.

Stale generated files (a locale that no longer has translated keys, a removed key) are deleted; only files named
`immich_strings.xml` are ever touched.

## Adding or changing a key

1. Find the Immich key: `python3 tools/i18n-convert/convert.py --find "some words"` (`*` marks keys already in `keys.txt`).
2. Add it to `tools/i18n-convert/keys.txt` (one key per line, `# --- section ---` headings, `#` comments).
   Nested keys use dots: `media_chrome.mute`. Optional override: `key -> android_resource_name`.
3. Run `python3 tools/i18n-convert/convert.py` and commit `keys.txt` plus the generated XML.
4. If the key shows up under "skipped keys" it cannot be represented on Android (see below); pick another key or compose the
   text in code.

To move to a newer Immich release change `DEFAULT_REF` in `convert.py` (or pass `--ref`), re-run, read the report, run the
tests and `./gradlew :app:processDebugResources`.

## Using the strings in app code

The resource name is `immich_<key>` (dots/dashes -> `_`, camelCase -> snake_case), e.g. `photos` -> `R.string.immich_photos`,
`media_chrome.mute` -> `R.string.immich_media_chrome_mute`.

```kotlin
Text(stringResource(R.string.immich_photos))
Text(stringResource(R.string.immich_add_to_album_bottom_sheet_added, albumName))        // "Added to %1$s"
Text(stringResource(R.string.immich_media_chrome_time_value_of_total_time, pos, total)) // "%1$s of %2$s"
Text(pluralStringResource(R.plurals.immich_assets_count, count, count))                 // count is also %1$d
```

* **Arguments are positional and numbered by their first appearance in the English message**, for every locale (a
  translation may reorder them). Plain `{name}` is `%N$s`; `{n, number}` and the count of a plural are `%N$d` (pass an
  `Int`/`Long`); `{d, date}` / `{t, time}` are `%N$s` (format the value yourself).
* A plural's count is always `%1$d`, and `pluralStringResource(id, count, ...)` needs the count passed again as the first
  format argument, followed by any other arguments.
* Strings **without** arguments are plain text: use `stringResource(id)` without arguments.
* Only keys the locale translates are emitted; everything else falls back to `values/` (English).

## Conversion rules

**Messages** are parsed with the same rules as formatjs (what svelte-i18n uses), including its apostrophe quoting
(`''` is an apostrophe, `'{'` quotes a brace, `'#'` quotes a pound inside plurals).

| ICU | Android |
|---|---|
| plain text | `<string>` |
| `{name}` | `%1$s`, numbered by first appearance in the **English** message; translations map to the same numbers |
| `{n, number}`, count of a plural | `%1$d` |
| `{d, date, ...}`, `{t, time, ...}` | `%1$s` (the caller formats it) |
| `{n, plural, one {...} other {...}}` as the **whole** message | `<plurals>`, `#` -> `%d` |
| `=0`, `=1`, `=2` plural selectors | kept as `zero`/`one`/`two` only if the text just formats the number and the keyword is not given explicitly; otherwise ignored and reported as a note (Android cannot match exact numbers, and a special phrase would be wrong for the rest of the quantity) |
| translation wraps the plural in text (`Âge {n, plural, ...}`, `{n, plural, other {#}} 人`) | the text is distributed over the quantities (exact) |
| plain translation of a plural key | one `other` item |

**Skipped (in every locale, reported):** messages in the English source that contain HTML-like tags or svelte link
placeholders (`<b>`, `<link>`), `select`, `selectordinal`, a plural embedded in a sentence, several plurals, `offset:`,
a plural without `other`, a number style (`{n, number, percent}`), or invalid ICU. The English message defines the key, so
no locale is ever emitted without a default.

**Dropped (that locale only, reported, English fallback):** a translation that cannot be adapted to the English
signature: invalid ICU, tags, a placeholder that is not in the English message, a plural where English has a plain
message, etc. One broken translation does not remove the key for the other languages. Empty values count as untranslated.

**Escaping** (`encode_text`; verified against the real aapt2 by the tests):

| Text | Written as |
|---|---|
| `'` `"` `\` | `\'` `\"` `\\` |
| leading `@` / `?` | `\@` / `\?` (aapt2 would parse a resource reference) |
| leading, trailing and repeated spaces | `\u0020` (aapt2 trims and collapses whitespace) |
| newline, tab (`\r\n` is normalized) | `\n`, `\t` |
| `&` `<` `>` | `&amp;` `&lt;` `&gt;` |
| NBSP, thin spaces, bidi marks, other control/format characters | `\uXXXX` |
| `%` | **one rule:** `%%` if the key takes arguments (the string goes through `String.format`); a plain `%` otherwise, with `formatted="false"` on the element so aapt2 does not mistake `50% off` for format specifiers. `stringResource(id)` without arguments never formats, so `%%` there would show two signs |

Generated files carry `tools:ignore="all"`: the plural quantity sets and typography come from upstream translators
(Android falls back to `other` for a missing quantity) and unused keys are removed by resource shrinking.

## Locale -> resource qualifier

| Immich file | Directory | Note |
|---|---|---|
| `en` | `values/` | default |
| `de` | `values-de` | |
| `pt_BR`, `nb_NO`, `en_GB`, `de_CH` | `values-pt-rBR`, `values-nb-rNO`, `values-en-rGB`, `values-de-rCH` | |
| `zh_Hans`, `zh_Hant`, `sr_Latn`, `sr_Cyrl`, `yue_Hant` | `values-b+zh+Hans`, ... `values-b+yue+Hant` | BCP-47 `b+` form (API 21+) for script variants (also variants and UN M.49 regions such as `b+es+419`) |
| `fil`, `gsw`, `kab`, `kmr`, ... | `values-fil`, `values-gsw`, ... | 3-letter languages work in the plain form |
| **`he`, `id`, `yi`** | **`values-iw`, `values-in`, `values-ji`** | legacy codes, see below |

Locales without any translated key from `keys.txt` get no directory. Two files that map to one directory (for example both
`he.json` and `iw.json`) are an error instead of a duplicate-resource failure in the build.

### Why `values-iw` / `values-in` / `values-ji` (legacy language codes)

* Android hands the locale to the native resource matcher with the **old** ISO 639 codes: `ResourcesImpl.adjustLanguageTag`
  maps `he` -> `iw`, `id` -> `in`, `yi` -> `ji` (present in Android 7.1.2 and still in current AOSP).
* The matcher (`ResTable_config::match`, API 25) compares the stored language bytes verbatim. There is no `he` = `iw`
  equivalence (the only language equivalence, `tl` = `fil`, was added after Android 7.1).
* AGP's aapt2 (9.5.3 here) stores a directory's language **as written**: `values-he` becomes config `he`, never `iw`.
  `values-he` and `values-iw` are therefore two different configs. Both can coexist without a duplicate-resource error, but
  `values-he` would never be selected on Android, including a Fire TV Stick on Android 7.1.
* So the generator writes the old codes, like every library in this app (AndroidX etc. ship `values-iw` and `values-in`),
  and keeps region/script parts: `he_IL` -> `values-iw-rIL`.

`tl` (Tagalog) and `fil` (Filipino) are separate Immich files and stay separate directories: on API 25 a device reports
one or the other, and on Android 8.1+ the matcher treats them as equivalent.

## Licensing

The translations are part of Immich (GNU AGPL-3.0). Every generated file says so in its header and names the Immich
release it came from; see `NOTICE.md`. Do not edit the generated files; change `keys.txt` or fix the translation upstream.

## Tests

```bash
python3 -m unittest discover -s tools/i18n-convert/tests            # all tests
source scripts/env.sh && python3 -m unittest discover -s tools/i18n-convert/tests   # also runs the aapt2 round trip
```

The suite covers placeholders, plurals, escaping, qualifier mapping, skip reporting, `keys.txt` parsing, the cache and the
command line. With `AAPT2` or `ANDROID_HOME` set it additionally compiles generated resources with the real aapt2 and
checks the decoded strings and configurations (otherwise those two tests are skipped). Fixtures live under
`tools/i18n-convert/.cache/tests`, never in the system temp directory.
