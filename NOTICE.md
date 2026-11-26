# Third-party notices

Immich TV (unofficial) is a community project and is **not affiliated with or endorsed by the Immich
project or Amazon**. "Immich" is a trademark of its owners; "Fire TV" and "Amazon Photos" are
trademarks of Amazon.com, Inc. No Amazon fonts, logos or assets are used.

The combined work is distributed under the **GNU Affero General Public License v3.0** (AGPL-3.0, see `LICENSE`; the
Immich translations are published under AGPL-3.0 without an "or later" grant, so no later version is offered).
It incorporates, or is derived from, the following works:

| Component | Source | License | How it is used |
|---|---|---|---|
| Immich Android TV | https://github.com/giejay/Immich-Android-TV | GPL-3.0 | Selected logic is ported (API quirks and models, timeline logic, screensaver) with attribution headers in the affected files. |
| MediaSliderView | https://github.com/giejay/MediaSliderView | Apache-2.0 (`TouchImageView.kt` inside is MIT) | Vendored as the `:mediaslider` module (slideshow and viewer engine), snapshot of the copy in giejay/Immich-Android-TV. Provenance, the list of changes and the module's runtime dependencies (including NextLib, GPL-3.0) are in `mediaslider/NOTICE`; the vendored files carry no per-file headers. |
| Immich (server, web, mobile) | https://github.com/immich-app/immich | AGPL-3.0 | Translations (`i18n/*.json`) are converted into Android string resources (see "Immich translations" below); brand colors and the API definition (OpenAPI spec) are reused. No application code is copied. |
| AndroidX / Jetpack Compose / Media3 | https://developer.android.com | Apache-2.0 | Libraries. |
| Coil, OkHttp, Retrofit, kotlinx.serialization, kotlinx.coroutines | various | Apache-2.0 | Libraries. |
| ZXing (`com.google.zxing:core`) | https://github.com/zxing/zxing | Apache-2.0 | Library: the QR code encoder behind the shared link screen. |
| MapLibre Native for Android (`org.maplibre.gl:android-sdk-opengl`, with its GeoJSON and Turf modules under Apache-2.0 and its gestures module under BSD-2-Clause) | https://github.com/maplibre/maplibre-native | BSD-2-Clause | Library behind the map screen. Left out of the build with `-Pimmichtv.map=false`. |
| Map data and base map style | https://www.openstreetmap.org/copyright, served by Immich's tile server (or the one the Immich server is configured with) | ODbL (data) | Downloaded at runtime, not shipped; the map screen shows the "© OpenStreetMap" credit. |
| ThumbHash (algorithm) | https://github.com/evanw/thumbhash | MIT / public domain | Re-implemented in Kotlin. |

Files derived from the GPL-3.0 and Apache-2.0 works above carry a header naming the original project.

## Immich translations

`app/src/main/res/values*/immich_strings.xml` are generated from the official Immich translations
(<https://github.com/immich-app/immich/tree/v3.4.2/i18n>, written and maintained by the Immich contributors and translators),
which are licensed under the **GNU Affero General Public License v3.0**.

* These files are modified copies of that work: a subset of the keys listed in `tools/i18n-convert/keys.txt` is converted from
  JSON / ICU MessageFormat to Android XML (placeholders renumbered, plurals mapped, text escaped). The wording is not changed.
  Messages that cannot be represented on Android are left out.
* They stay under the AGPL-3.0. Each file carries a "GENERATED" header naming the Immich file, the release it was taken from
  (currently `v3.4.2`) and the license.
* The converter (`tools/i18n-convert/convert.py`), the key list and instructions to regenerate or update the files are part of
  this repository. Do not edit the generated files by hand; change the key list, or fix the translation upstream.
