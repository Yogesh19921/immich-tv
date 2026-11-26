# :mediaslider

The slideshow / photo and video viewer engine of Immich TV: a vendored copy of
[MediaSliderView](https://github.com/giejay/MediaSliderView) (Apache-2.0), a View based pager that shows images
with **Glide** and videos with **Media3 ExoPlayer**, with an on-screen controller, remote-control handling, Ken Burns
effects, metadata overlays and a plugin system. Provenance, license and the list of our changes are in
[`NOTICE`](NOTICE); the plugin system has its own write-up in [`PLUGIN_SYSTEM.md`](PLUGIN_SYSTEM.md).

Verified: the module builds, passes its tests and lints (`./gradlew :mediaslider:assembleDebug
:mediaslider:testDebugUnitTest :mediaslider:lintDebug`, with and without `-Pimmichtv.mediaslider.ffmpeg=false`), and the
Kotlin snippets below compile in a throwaway Compose app that also builds a release APK with R8 in both modes (all but
the one-line Activity `dispatchKeyEvent` override). **Nothing was run on a device**: focus and key routing in Compose,
DreamService behaviour and all memory numbers still need a check on the Fire TV.

## Contents

1. [Setup](#setup)
2. [Data model](#data-model)
3. [`MediaSliderConfiguration`](#mediasliderconfiguration)
4. [Hosting from Jetpack Compose](#hosting-from-jetpack-compose)
5. [Hosting from a DreamService (screensaver)](#hosting-from-a-dreamservice-screensaver)
6. [Plugins (`SliderPlugins`)](#plugins-sliderplugins)
7. [Remote keys](#remote-keys)
8. [Authenticated networking (`Authorization: Bearer`)](#authenticated-networking-authorization-bearer)
9. [Footprint on a 1st-gen Fire TV Stick 4K](#footprint-on-a-1st-gen-fire-tv-stick-4k)
10. [Gotchas](#gotchas)

## Setup

```kotlin
// app/build.gradle.kts
dependencies {
    implementation(project(":mediaslider"))
}
```

* Namespace `nl.giejay.mediaslider` (so the generated class is `nl.giejay.mediaslider.R`; upstream used
  `com.zeuskartik.mediaslider.R`), minSdk 25, Java 17, no core library desugaring needed.
* The module exposes (`api`) ConstraintLayout, fragment-ktx, Media3 ExoPlayer + UI, Glide, Gson, coroutines and Timber.
  Timber is exposed on purpose: the library logs through `Timber`, nothing is printed until the host plants a tree
  (`Timber.plant(Timber.DebugTree())`).
* The host needs `android.permission.INTERNET`. ExoPlayer and Glide pick up the app's `networkSecurityConfig`.
* **Optional FFmpeg decoders.** `-Pimmichtv.mediaslider.ffmpeg=false` (or `immichtv.mediaslider.ffmpeg=false` in
  `gradle.properties`) leaves `nextlib-media3ext` out of the app, 12 MB less on armeabi-v7a, see
  [FFmpeg / NextLib](#ffmpeg--nextlib). The default (`true`) is upstream's behaviour.
* Resource names are not prefixed (`R.string.date`, `R.color.transparent`, ...). A resource of the same name in the app
  wins over the library's, so avoid reusing those names in the app.
* Upstream's `FavoriteButtonControllerPlugin` is **not** part of the library (it lives in the Immich-Android-TV app);
  see [Controller plugins](#plugins-sliderplugins) for how to write one.

## Data model

```kotlin
val base = "https://immich.example.org/api" // the server's API root
SliderItemViewHolder(
    mainItem = SliderItem(
        id = asset.id,
        url = "$base/assets/${asset.id}/thumbnail?size=fullsize",   // video: ".../video/playback"
        type = SliderItemType.IMAGE,                                // or VIDEO
        orientation = 1,                                            // videos: 1 = SurfaceView, else TextureView
        metaData = mapOf(MetaDataType.DATE to StaticMetaDataProvider("Friday, 7th April 2006")),
        thumbnailUrl = "$base/assets/${asset.id}/thumbnail?size=preview",
        isPanorama = false,
        isFavorite = false
    ),
    secondaryItem = null // a second portrait photo is shown next to the first (two-up layout)
)
```

* `isOnlyUseThumbnails = true` requests only `thumbnailUrl` for images: the cheapest setup, and what Immich-Android-TV
  does by default (it passes the `preview` rendition there). `url` is then only used to play videos. With `false`, `url`
  is loaded and `thumbnailUrl` is shown while it loads. For videos `thumbnailUrl` is the poster shown until the first
  frame. Items are equal when their `url` is equal, and load-more drops items that are already in the list on that basis.
* `metaData` maps a `MetaDataType` to a `MetaDataProvider` whose `suspend fun getValue(): String?` runs on
  `Dispatchers.IO` the first time the item is shown, so providers may do network calls. `StaticMetaDataProvider` wraps a
  string you already have. Types: `ALBUM_NAME, CAMERA, CITY, CLOCK, COUNTRY, DATE, DESCRIPTION, FILENAME, FILEPATH,
  MEDIA_COUNT, PEOPLE, TIME, CURRENT_DATE`; `CLOCK` and `MEDIA_COUNT` are drawn by the library and need no provider.
* `orientation`: only used for videos. `1` plays on a `SurfaceView` (cheapest, can use a hardware overlay); any other
  value uses a `TextureView`. If a `SurfaceView` page fails, the slider retries that URL once on a `TextureView`.
* Immich v3 media endpoints (`/api` prefix): `GET /assets/{id}/thumbnail?size=thumbnail|preview|fullsize`,
  `GET /assets/{id}/original`, `GET /assets/{id}/video/playback`. All accept `Authorization: Bearer <jwt>`, `x-api-key`
  or the `immich_access_token` cookie.

## `MediaSliderConfiguration`

The constructor takes the following parameters, in this order. Rows without a default are required.

| Parameter | Type | Default | Meaning |
|---|---|---|---|
| `startPosition` | `Int` | | Index shown first. Larger than the list: last item; negative: first. |
| `interval` | `Int` | | **Seconds** an image stays while the slideshow runs. |
| `isOnlyUseThumbnails` | `Boolean` | | Load `thumbnailUrl` instead of `url` for images (nothing else is requested). Otherwise `url` is loaded with `thumbnailUrl` as Glide thumbnail. |
| `isVideoSoundEnable` | `Boolean` (var) | | `false`: videos start muted. The mute button and the volume-change broadcast flip it. |
| `items` | `List<SliderItemViewHolder>` (var) | | The slides. Replaced by `MediaSliderView.setItems` and by load-more. |
| `loadMore` | `LoadMore?` (var) | | `suspend () -> LoadMoreResult(items, canLoadMore)`. Called on `Dispatchers.IO` whenever the visible page is within 40 items of the end; `canLoadMore = false` ends it. New items are appended, de-duplicated by `url`. |
| `onAssetSelected` | `(SliderItemViewHolder) -> Unit` | `{}` | Called when a page has settled. |
| `animationSpeedMillis` | `Int` | | Duration of the page transition (needs `enableSlideAnimation`; set through reflection on `ViewPager.mScroller`). A value `<= 100` is one of the conditions for the zoom-out Ken Burns variants. |
| `maxCutOffHeight`, `maxCutOffWidth` | `Int` | | Percent. `SAFE_CENTER_CROP` only crops when less than this much would be cut off. |
| `glideTransformation` | `GlideTransformations` | | `CENTER_CROP`, `CENTER_INSIDE` or `SAFE_CENTER_CROP`, applied through `Glide.transform(...)`. |
| `gradiantOverlay` | `Boolean` | | Scrim under the metadata (drawn only when `metaDataConfig` is not empty). |
| `enableSlideAnimation` | `Boolean` | | Animate paging; `false` jumps. |
| `metaDataConfig` | `List<MetaDataItem>` | | What the metadata overlay shows: `MetaDataSliderItem(type, align, fontSize, padding)`, `MetaDataClock(align)`, `MetaDataMediaCount(align)`; `AlignOption.LEFT/RIGHT`. Drawn by `MetadataViewPlugin`. `MetaDataConverter` turns a list into JSON and back for persistence. |
| `zoomAndScrollPanorama` | `Boolean` | | Master switch for the automatic Ken Burns zoom/pan and the panorama scroll (panoramas only when `interval >= 10`) while the slideshow runs. |
| `zoomEffectPercent`, `panEffectPercent` | `Int` | | Strength of the random zoom and pan, in percent. |
| `useLargeVideoBuffer` | `Boolean` | `false` | 10 s to 300 s buffer with a size limit of 40 % of RAM (384 to 768 MiB). **Do not enable on the Fire TV Stick**, see [ExoPlayer buffer](#exoplayer-buffer). |
| `dpadSeeksInVideo` | `Boolean` | `false` | With `MediaRemoteControlsKeyEventPlugin`: D-pad left/right seek inside a video instead of changing item. |
| `showDateTopLeft` | `Boolean` | `false` | With `DateOverlayViewPlugin`: date at the top of the screen. |
| `controllerPlugins` | `List<SliderControllerPlugin>` (var) | empty | See [Plugins](#plugins-sliderplugins). |
| `viewPlugins` | `List<SliderViewPlugin<*>>` (var) | empty | |
| `keyEventPlugins` | `List<SliderKeyEventPlugin>` (var) | empty | |
| `renderersFactory` | `(Context) -> RenderersFactory` | `defaultRenderersFactory` | **Immich TV addition.** The ExoPlayer renderers of every video page. |
| `loadControl` | `(() -> LoadControl)?` | `null` | **Immich TV addition.** The `LoadControl` of every video player, wins over `useLargeVideoBuffer`. |

`renderersFactory` and `loadControl` use Media3's `@UnstableApi` types: opt in (`@OptIn(UnstableApi::class)`) where you
pass them.

## Hosting from Jetpack Compose

`MediaSliderView(context)` is a plain `ConstraintLayout` (it has no XML constructor), so wrap it in `AndroidView`.
This exact code compiles against the module (`SliderScreen.kt` of the throwaway app); `Net` is the shared authenticated
`OkHttpClient` from [below](#authenticated-networking-authorization-bearer).

```kotlin
@OptIn(UnstableApi::class)
@Composable
fun SliderScreen(items: List<SliderItemViewHolder>, startIndex: Int) {
    val context = LocalContext.current // the Activity: keep-screen-on and MediaSliderListener need it
    val slider = remember {
        MediaSliderView(context).apply {
            setDefaultExoFactory(OkHttpDataSource.Factory(Net.client)) // before the first video is shown
            loadMediaSliderView(sliderConfiguration(items, startIndex)) // once per view instance
            // toggleSlideshow(false)  // start the automatic slideshow (it is off by default; the call toggles)
        }
    }
    DisposableEffect(slider) {
        onDispose { slider.onDestroy() } // releases players, cancels the metadata scope, drops plugin views
    }
    AndroidView(factory = { slider }, modifier = Modifier.fillMaxSize())
}

@OptIn(UnstableApi::class)
fun sliderConfiguration(items: List<SliderItemViewHolder>, startIndex: Int): MediaSliderConfiguration {
    val metadata = MetadataViewPlugin() // one instance is both a view plugin and a controller plugin
    return MediaSliderConfiguration(
        startPosition = startIndex,
        interval = 8,
        isOnlyUseThumbnails = true,
        isVideoSoundEnable = true,
        items = items,
        loadMore = null,
        animationSpeedMillis = 400,
        maxCutOffHeight = 10,
        maxCutOffWidth = 10,
        glideTransformation = GlideTransformations.CENTER_INSIDE,
        gradiantOverlay = true,
        enableSlideAnimation = true,
        metaDataConfig = listOf(
            MetaDataSliderItem(MetaDataType.DATE, AlignOption.LEFT),
            MetaDataMediaCount(AlignOption.RIGHT)
        ),
        zoomAndScrollPanorama = false,
        zoomEffectPercent = 0,
        panEffectPercent = 0,
        controllerPlugins = listOf(metadata),
        viewPlugins = listOf(metadata),
        keyEventPlugins = listOf(MediaRemoteControlsKeyEventPlugin()),
        // optional, see the footprint section
        renderersFactory = { AmlogicSafeMediaCodecRenderersFactory(it) },
        loadControl = {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(10_000, 30_000, 1_500, 3_000)
                .setTargetBufferBytes(24 * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build()
        }
    )
}
```

Things to know when hosting in Compose:

* **Key events.** `MediaSliderView.dispatchKeyEvent` does all the remote handling, so the view (its pager) must hold
  Android focus. After `loadMediaSliderView` the view requests that focus itself (`restorePagerFocus`); if another
  composable takes focus later call `slider.requestFocus()`. If keys never arrive, forward them from the Activity,
  which is deterministic:
  `override fun dispatchKeyEvent(e: KeyEvent) = (sliderVisible && slider.dispatchKeyEvent(e)) || super.dispatchKeyEvent(e)`.
  Back is not consumed by the view unless its controller overlay is open (with `MediaRemoteControlsKeyEventPlugin`
  registered, which also covers a playing image slideshow), so the NavHost / `BackHandler` still sees it.
  Keep nothing else focusable under the slider (make it its own destination): the view answers `false` for D-pad
  left/right after it changed the item, which lets Compose move focus.
* **Lifecycle.** `onDestroy()` is final: it cancels the view's `Dispatchers.IO` scope and releases the players. Create a
  new `MediaSliderView` for the next showing. `MediaSliderFragment.onPause()` calls it as well, so a paused fragment
  does not come back to life.
* **Call `loadMediaSliderView` once per view.** Calling it again registers the view plugins a second time. To change the
  content use `setItems(list)` or `suspend addItemsMain(list)`.
* Pass the Activity, not the application context: the screen-on flag is only set for an `Activity`, and
  `MediaSliderListener` is looked up on that context. Note that Glide 5 only ties `Glide.with(context)` to the lifecycle
  of a `FragmentActivity` (`AppCompatActivity`); with a plain `ComponentActivity` (or a Service) requests run in
  application scope. The adapter clears each page's request when the page is destroyed, but `onDestroy()` does not
  cancel requests that are still loading.

### Other entry points on the view

`MediaSliderView` is `open` (subclass it to change `dispatchKeyEvent`, as the reference app's screensaver preview does).
Public API: `loadMediaSliderView(config)`, `setItems`, `addItemsMain`, `onDestroy`, `setDefaultExoFactory`,
`toggleSlideshow(showPlayIndicator)`, `isControllerVisible()`; the companion's `prepareMedia(url, player, factory)`.
`MediaSliderController` (reachable from plugins) adds `goToNextAsset/PreviousAsset`, `slideShowPlaying`, `currentPlayer`,
`hideOverlayControls`, `skipToNextAndRestartTimer`, `cancelNextAssetTimer`, ... `MediaSliderFragment` is the Fragment flavour
(config via `MediaSliderViewModel.configuration`, `loadMediaSliderView(config)`, `setDefaultExoFactory`).

## Hosting from a DreamService (screensaver)

```kotlin
@OptIn(UnstableApi::class)
class SliderDream : DreamService(), MediaSliderListener {
    private var slider: MediaSliderView? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = true // keys reach the view; Back still ends the dream (DreamService does that itself)
        isFullscreen = true
        slider = MediaSliderView(this).also {
            it.setDefaultExoFactory(OkHttpDataSource.Factory(Net.client))
            setContentView(it)
        }
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        val view = slider ?: return
        // load the assets off the main thread in real code, then on the main thread:
        view.loadMediaSliderView(sliderConfiguration(items, startIndex = 0))
        view.toggleSlideshow(false) // auto advance without the play/pause glyph
    }

    override fun onDreamingStopped() {
        slider?.onDestroy()
        slider = null
        super.onDreamingStopped()
    }

    // Asked by the slider for every key press before it acts on it; true = ignore the key.
    override fun onButtonPressed(keyEvent: KeyEvent): Boolean {
        val select = keyEvent.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyEvent.keyCode == KeyEvent.KEYCODE_ENTER
        if (select && slider?.isControllerVisible() == false) {
            finish()
            return true
        }
        return false
    }
}
```

```xml
<service
    android:name=".SliderDream"
    android:exported="true"
    android:label="Immich TV"
    android:permission="android.permission.BIND_DREAM_SERVICE">
    <intent-filter>
        <action android:name="android.service.dreams.DreamService" />
        <category android:name="android.intent.category.DEFAULT" />
    </intent-filter>
</service>
```

* `MediaSliderListener` is looked up on the **Context given to `MediaSliderView`** (`context is MediaSliderListener`),
  so it works for a DreamService or an Activity, not for a wrapped context.
* Fire OS has no UI to pick a third-party dream. Immich-Android-TV's README sets it with
  `adb shell settings put secure amazon_ambient_enabled 0` (then reboot) followed by
  `adb shell settings put secure screensaver_components <package>/<service class>`; we have not tried it.
* A dream is not an Activity: `FLAG_KEEP_SCREEN_ON` is not set by the library (the dream window keeps the screen on),
  and `ExternalPlayerButtonControllerPlugin` starts its chooser with `FLAG_ACTIVITY_NEW_TASK`.
* Without a `MediaSliderListener`, the built-in behaviour of a *playing image slideshow* is that every key except
  D-pad right pauses it, so a screensaver should finish on the keys it cares about, as above.
* The dream runs in the app process. Keep the slideshow within the memory budget below: it can run for hours, and
  `loadMore` grows the item list without ever trimming it.

## Plugins (`SliderPlugins`)

Plugins are passed in `MediaSliderConfiguration` and are the only extension mechanism (see
[`PLUGIN_SYSTEM.md`](PLUGIN_SYSTEM.md) for the full contract).

| Interface | Registered in | Purpose / callbacks |
|---|---|---|
| `SliderViewPlugin<T>` | `viewPlugins` | Own an overlay on `plugin_layer`: `createState`, `attachView(rootView: ConstraintLayout, state)`, `onLoadConfig`, `onPageSelected` (page chosen, maybe still scrolling), `onPageSettled`, `onDestroy`. `SliderViewPluginContext` gives `context`, `rootView`, `controller`, an IO `CoroutineScope` and `currentItemProvider`. |
| `SliderControllerPlugin` | `controllerPlugins` | Add buttons to the controller overlay (`provideControllerButton(ControllerPluginContext): ControllerButtonSpec?` with `START/END/LEFT_OF/RIGHT_OF` + `anchorViewId`), plus `onConfigureController`, `onControllerVisibilityChanged`, `onAssetTimerStarted`, `onSlideshowStarted`, `onSlideShowStopped`, `onDestroy`. `createDefaultControllerButton(...)` inflates a correctly styled TV button. |
| `SliderKeyEventPlugin` | `keyEventPlugins` | `onKeyDown` / `onKeyUp` returning `SliderKeyEventResult`, see [Remote keys](#remote-keys). |

Built in: `MetadataViewPlugin` (metadata overlay; register the **same instance** in `viewPlugins` and `controllerPlugins`,
it also removes the scrim while the controller is open), `DateOverlayViewPlugin` (`showDateTopLeft`),
`MediaRemoteControlsKeyEventPlugin`, `TimelineStoryProgressPlugin` (segmented "stories" progress bar and slideshow timing;
register the same instance in all three lists, as Immich-Android-TV does for Memories), `TopRightSlotViewPlugin`
(abstract; supply your own view for the top-right corner) and `ExternalPlayerButtonControllerPlugin`.

> Do **not** register `ExternalPlayerButtonControllerPlugin` against a server that needs a token: it hands the plain
> `url` to another app (`ACTION_VIEW`), which has no `Authorization` header and gets a 401.

A controller plugin with a button (what Immich-Android-TV's favorite button does; `R` is `nl.giejay.mediaslider.R`):

```kotlin
class FavoriteButtonPlugin(private val setFavorite: suspend (id: String, favorite: Boolean) -> Unit,
                           private val scope: CoroutineScope) : SliderControllerPlugin {
    override fun provideControllerButton(context: ControllerPluginContext): ControllerButtonSpec? {
        if (context.hasSecondaryItem) return null // two-up page: ambiguous
        val item = context.sliderItem.mainItem
        val button = createDefaultControllerButton(context, contentDescriptionRes = R.string.favorite,
            iconRes = if (item.isFavorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border)
        button.setOnClickListener {
            item.isFavorite = !item.isFavorite
            button.setImageResource(if (item.isFavorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border)
            scope.launch { setFavorite(item.id, item.isFavorite) }
        }
        return ControllerButtonSpec(button, ControllerButtonPlacement.RIGHT_OF, anchorViewId = R.id.media_play_pause)
    }
}
```

Stable view ids for anchors: `media_mute`, `image_previous`, `media_play_pause`, `image_slideshow_reverse`,
`image_slideshow`, `image_next` (button row `media_controller_button_row`), `media_seek_bar`, `image_controller`,
`plugin_layer`. Plugin buttons are removed and re-created on every page change.

## Remote keys

`MediaSliderView.dispatchKeyEvent` → `MediaSliderController.dispatchKeyEvent`:

1. `ACTION_UP`: each `SliderKeyEventPlugin.onKeyUp`. `ACTION_DOWN`: each `onKeyDown`, in list order.
   `UNHANDLED` continues; `HANDLED_CONTINUE` marks the key handled but lets later plugins run (the key is consumed in the
   end); `HANDLED_CONSUME` stops and consumes; `DISPATCH_TO_SUPER` stops and hands the key to the normal View dispatch.
2. `ACTION_DOWN` only, if no plugin handled it: `MediaSliderListener.onButtonPressed` on the view's Context
   (`true` = ignore the key and return `false`).
3. Built-in behaviour: OK / Enter / Play / Play-Pause toggle the controller overlay (when it is open they click the
   focused button); D-pad down opens it; Back closes it (consumed) and is otherwise left to the host; with the overlay
   closed D-pad left/right go to the previous / next item; during a *playing image slideshow* D-pad right skips to the next
   item and restarts the timer and any other key pauses the slideshow; with the overlay open keys move Android focus
   between its buttons.

`MediaRemoteControlsKeyEventPlugin` (register it; Immich-Android-TV always does) adds, for remotes with media keys:

| Key | Image | Video |
|---|---|---|
| Play / Play-Pause | toggle the slideshow | Play-Pause: play / pause |
| Fast-forward, `MEDIA_SKIP_FORWARD`, `FORWARD` | next item | tap: +10 s; hold (after 0.4 s): scrub 2 s every 0.2 s while paused; at the end: next item |
| Rewind, `MEDIA_SKIP_BACKWARD` | previous item | tap: -10 s; hold: scrub backwards; at the start: previous item |
| D-pad left/right | (built-in) | seek like rewind / fast-forward when `dpadSeeksInVideo` is true and the overlay is closed |
| Back | while the slideshow plays and the overlay is closed: leave without pausing | (built-in) |

`TimelineStoryProgressPlugin` additionally maps D-pad left/right to previous / next while an image slideshow plays.
To change behaviour for a screen (for example a screensaver that must swallow everything) subclass `MediaSliderView` and
override `dispatchKeyEvent`, or add a `SliderKeyEventPlugin` first in the list.

## Authenticated networking (`Authorization: Bearer`)

Three kinds of requests leave the library, and none of them can carry headers by themselves:

| What | Done by | Hook |
|---|---|---|
| Image `url`, `thumbnailUrl`, video poster | Glide (`Glide.with(context).load(String)`) | Replace Glide's `GlideUrl → InputStream` loader with an OkHttp based one |
| Video `url` | ExoPlayer `ProgressiveMediaSource` | `MediaSliderView.setDefaultExoFactory(DataSource.Factory)` |
| `ExternalPlayerButtonControllerPlugin` | another app | none, do not use it |

Share one authenticated `OkHttpClient` (this is the `Net` object the snippets above use; add the token for the Immich
host only, so a redirect to another host never receives it, and read it per request so refreshes take effect):

```kotlin
object Net {
    @Volatile var accessToken: String = ""
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val request = chain.request()
            if (request.url.host == SERVER_HOST) {
                chain.proceed(request.newBuilder().header("Authorization", "Bearer $accessToken").build())
            } else chain.proceed(request)
        }).build()
    }
}
```

**ExoPlayer.** The slider keeps one `DataSource.Factory` and uses it in `prepareMedia` for every video, so set it once
before the first video appears:

```kotlin
slider.setDefaultExoFactory(OkHttpDataSource.Factory(Net.client))   // media3-datasource-okhttp
// or, as upstream does it, static headers on the platform stack:
slider.setDefaultExoFactory(
    DefaultHttpDataSource.Factory().setDefaultRequestProperties(mapOf("Authorization" to "Bearer $token"))
)
```

Prefer the OkHttp factory: the header is computed per request (token refresh), it shares the connection pool and TLS
trust with the API client, and OkHttp drops `Authorization` when a redirect leaves the host, whereas
`DefaultHttpDataSource` re-sends its default headers to every redirect target when it follows redirects itself
(cross-protocol redirects enabled). Upstream's `setDefaultExoFactory` only accepted `DefaultHttpDataSource.Factory`; we
widened it.

**Glide.** Add `com.github.bumptech.glide:okhttp3-integration:<glide version>` to the app (not the module), then either

```kotlin
// A) no annotation processing: swap the loader once, before the first image is requested (Application.onCreate)
Glide.get(this).registry.replace(GlideUrl::class.java, InputStream::class.java, OkHttpUrlLoader.Factory(Net.client))

// B) an AppGlideModule (needs ksp("com.github.bumptech.glide:ksp:<glide version>") in the app); also the place to cap caches
@GlideModule
class ImmichGlideModule : AppGlideModule() {
    override fun registerComponents(context: Context, glide: Glide, registry: Registry) {
        registry.replace(GlideUrl::class.java, InputStream::class.java, OkHttpUrlLoader.Factory(Net.client))
    }
    override fun isManifestParsingEnabled() = false
}
```

The library declares no Glide module, so nothing conflicts. Glide's cache key is the URL string (headers are not part of
it): keep the token out of the URL, otherwise every refresh invalidates the disk cache and the token ends up in logs.
Both variants compile in the throwaway app (`ImmichGlideModule.kt`, `ScratchApp.kt`).

## Footprint on a 1st-gen Fire TV Stick 4K

1.5 GB RAM, 192 MB Java heap (384 MB with `largeHeap`, which `:app` sets), 32-bit `armeabi-v7a`, hardware H.264 / HEVC /
VP9 and no AV1. Numbers below come from the sources (Glide 5.0.10, Media3 1.11.1, NextLib 1.11.1-0.19.0) and from release
builds of a throwaway app; **none were measured on a device**. Android 8 (API 26) moved Bitmap pixels out of the Java
heap: on Fire OS 7 (Android 9) the bitmap figures are native memory, on Fire OS 6 (Android 7.1, still allowed by minSdk 25)
they count against the heap.

### FFmpeg / NextLib

* Only `player/AmlogicSafeRenderersFactory` needs `nextlib-media3ext` (it extends `NextRenderersFactory`); upstream's
  `ExoPlayerView.setupPlayer` and `ScreenSlidePagerAdapter` mentioned it too, which we cut.
* **The FFmpeg audio/video decoders are never used by the slider.** `NextRenderersFactory` adds them only when the
  extension renderer mode is not `OFF`; that is `DefaultRenderersFactory`'s default and nothing in the library changes
  it (checked in the bytecode of NextLib 0.13.0 and 0.19.0 and in Media3's source). What NextLib does add are two
  subtitle renderers (libass); their `supportsFormat` only touches the native libraries for SSA/ASS, PGS, VobSub and DVB
  subtitle tracks, so for ordinary photo-library videos the `.so` files are never `dlopen`ed.
* Size, from the AAR: native libraries per ABI, and the measured growth of a release APK (R8, shrunk resources) with
  NextLib versus `-Pimmichtv.mediaslider.ffmpeg=false`:

| ABI | `.so` unpacked | deflated | APK growth (one ABI, `.so` stored uncompressed) |
|---|---|---|---|
| armeabi-v7a | 11.34 MiB (libavcodec 5.22, libass 2.37, libavformat 2.10, libswscale 0.76, libavutil 0.63, libmedia3ext 0.19, libswresample 0.08) | 5.43 MiB | +12.0 MB |
| arm64-v8a | 12.54 MiB | 5.65 MiB | +13.3 MB |
| x86 / x86_64 | 13.99 / 16.53 MiB | 5.91 / 6.57 MiB | |

  All four ABIs together: +57 MB (59.7 MB against 2.4 MB). Without `abiFilters`, an app that keeps NextLib ships all of
  them. On top of that: about 26 KB of dex after R8 (134 KiB of classes in the AAR) and 46 KB of license text. NextLib is
  GPL-3.0 (see `NOTICE`).
* **Optional:** `-Pimmichtv.mediaslider.ffmpeg=false` makes the dependency `compileOnly`, sets
  `BuildConfig.FFMPEG_DECODERS = false` and makes `defaultRenderersFactory()` return
  `AmlogicSafeMediaCodecRenderersFactory` (stock hardware MediaCodec renderers with the same frame-rate clamp). Default
  behaviour is unchanged when the property is absent. Verified: `:mediaslider` builds, tests and lints in both modes, a
  Compose consumer builds with R8 in both modes, and with `false` the APK has no `lib/**/libav*.so`, no NextLib classes
  and R8 drops `AmlogicSafeRenderersFactory` (checked in `mapping.txt`). A host can also inject `renderersFactory` itself;
  to turn the FFmpeg *fallback*
  decoders on (software AC-3/E-AC-3/DTS audio and the like), pass
  `{ AmlogicSafeRenderersFactory(it).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON) }`
  (needs the default `ffmpeg=true`, and `implementation(libs.nextlib.media3ext)` in the host as well: the module keeps the
  dependency to itself, so the host cannot otherwise compile against `AmlogicSafeRenderersFactory`'s supertype).

### Glide: what the library sets, and where to cap it

The library **sets nothing**: no `AppGlideModule`, no `RequestOptions` default, no `override()`, `format()`,
`downsample()`, `diskCacheStrategy()` or `skipMemoryCache()` anywhere. Every request is
`Glide.with(context).load(url).transform(<chosen BitmapTransformation>).listener(...)` into the `TouchImageView`
(with `.thumbnail(Glide.with(context).load(thumbnailUrl))` unless `isOnlyUseThumbnails`), plus
`Glide.with(posterView).load(thumbnailUrl).centerInside()` for the video poster. So the Glide 5.0.10 defaults apply:

| Setting | Default | At 1920×1080 |
|---|---|---|
| Memory cache | 2 screens × width × height × 4 B | 15.8 MiB |
| Bitmap pool | 1 screen (API ≥ 26, 0 on `isLowRamDevice`), 4 screens below API 26 | 7.9 MiB (31.6 MiB on Android 7) |
| Array pool | 4 MiB (2 MiB on low-RAM devices) | 4 MiB |
| Cap on pool + cache + arrays | 40 % of `getMemoryClass()` (33 % on low-RAM) | 76.8 MiB of 192 MiB |
| Disk cache | `InternalCacheDiskCacheFactory`, `cacheDir/image_manager_disk_cache`, 250 MiB LRU | 250 MiB |
| Disk strategy | `AUTOMATIC`: the **downloaded source file** is cached, decoded and resized bitmaps are not | |
| Decode format | `PREFER_ARGB_8888` (4 B per pixel) | |
| Downsample strategy | `CENTER_OUTSIDE` (decode at least as large as the view, **upscaling** small images) | |
| Executors | source: `min(4, cores)` threads, disk: 1, animation: 1-2 | |

`Glide.with(context)` follows the lifecycle only for a `FragmentActivity`; for a plain `ComponentActivity` or a Service
(DreamService) it uses the application scope.

Where the host caps it (the library gives no hook for per-request options):

* In `AppGlideModule.applyOptions(context, builder)` (variant B above, needs KSP), the only supported place:
  `builder.setMemorySizeCalculator(MemorySizeCalculator.Builder(context).setMemoryCacheScreens(1f).setBitmapPoolScreens(0.5f).setArrayPoolSize(2 * 1024 * 1024).build())`,
  `builder.setDiskCache(InternalCacheDiskCacheFactory(context, "slider", 128L * 1024 * 1024))`,
  `builder.setDefaultRequestOptions(RequestOptions().downsample(DownsampleStrategy.CENTER_INSIDE))` (see below) and
  `builder.setSourceExecutor(...)`. All of it compiles in the throwaway app. `Glide.init(context, GlideBuilder)` does the
  same without KSP but is `@VisibleForTesting`.
* At run time: `Glide.get(context).setMemoryCategory(MemoryCategory.LOW)` halves the memory cache,
  `Glide.get(context).clearMemory()` (main thread) after the slideshow, `clearDiskCache()` (background thread). Glide
  registers for `onTrimMemory` itself.
* What the host controls through the data: `isOnlyUseThumbnails`, and *which* URLs it passes (Immich `preview` is about
  1440 px, `fullsize` / `original` can be 12 MP or more; the disk cache stores whatever is downloaded).

### Heavy-memory behaviour

* **`TouchImageView` (1.5k lines) allocates no bitmaps.** It is an `AppCompatImageView` with `ScaleType.MATRIX`: it only
  keeps the drawable Glide hands it and a few `Matrix` / `PointF` objects (one `PointF` per touch event, one
  `OverScroller` per fling). The Ken Burns / panorama effects are `ViewPropertyAnimator` scale and translation on the
  view, i.e. GPU work on the existing texture, no extra bitmap. The cost is in what Glide decodes:
* **Decode inflation.** The main request has an explicit `.transform(...)`, which keeps Glide's default
  `DownsampleStrategy.CENTER_OUTSIDE` and, because the transformation is not a known scale-only one, disables hardware
  bitmaps (`isScaleOnlyOrNoTransform = false`, API 26+). The bitmap is therefore decoded so that it *covers* the 1920×1080
  view and then `CenterInside` shrinks it. Computed for ARGB_8888 on a 1920×1080 view:

  | Source | Decoded | After `CenterInside` |
  |---|---|---|
  | 1440×1080 (4:3 Immich preview) or 4000×3000 | 1920×1440 = 10.5 MiB | 1440×1080 = 5.9 MiB |
  | 1080×1440 or 3000×4000 portrait | 1920×2560 = **18.8 MiB** | 810×1080 = 3.3 MiB |
  | 8000×2000 panorama | 4320×1080 = 17.8 MiB | 1920×480 = 3.5 MiB |

  `SAFE_CENTER_CROP` returns the decoded bitmap unchanged when it decides not to crop, so a portrait photo then stays
  resident at 18.8 MiB. With `isOnlyUseThumbnails = false` the same strategy also upscales the *thumbnail* placeholder
  (about 250 px) to a full 10.5-18.8 MiB bitmap until the full image replaces it. For `CENTER_INSIDE` (the transformation
  Immich-Android-TV defaults to) the host can remove most of this with
  `RequestOptions().downsample(DownsampleStrategy.CENTER_INSIDE)` as Glide default (decode at most the view size, never
  upscale). Do not combine that with `CENTER_CROP` / `SAFE_CENTER_CROP`: they need the larger "cover" decode, and
  `SAFE_CENTER_CROP` decides from the decoded size, so it would stop cropping.
* **Pages.** `offscreenPageLimit = 1`: up to three pages exist, each with its own full and thumbnail request, and Glide
  decodes on up to four threads: a transient peak of several tens of MiB. `ScreenSlidePagerAdapter.getItemPosition`
  returns `POSITION_NONE`, so **every `notifyDataSetChanged()` (each load-more, each `setItems`) destroys and re-creates
  all pages**, including the ExoPlayer of a video page.
* **Two-up pages** (`secondaryItem`) load two half-width images (960×1080 each) and `destroyItem` only clears the single
  `mBigImage`, so the two bitmaps live until the views are garbage collected.
* **Oversized icon bitmaps.** `drawable/mute_icon.png` (400×400) is decoded when the controller layout is inflated, and
  `unmute_icon.png` (800×800) on the first mute toggle: about 1.1 and 4.5 MiB at 213 dpi for 60 dp buttons.
* **Unbounded lists.** `config.items` only grows with load-more (nothing trims it; the Immich `SliderItem` plus its
  metadata providers are a few KB each) and `MetaDataAdapter.stateForItem` caches every metadata string it has shown. Both
  matter for a screensaver that runs for hours; restart the dream periodically or trim in `loadMore`.

#### ExoPlayer buffer

Media3 stores its media buffer as 64 KiB `byte[]` in the **Java heap**, one `DefaultLoadControl` per video player
(only the page on screen is prepared; the neighbouring players are created but idle).

* Library default (`useLargeVideoBuffer = false`): a progressive video + audio file gets a **137.5 MiB** target
  (`2000 + 200` segments) and 50 s of buffer, so above ~23 Mbit/s the size limit stops loading at 137.5 MiB. That is
  72 % of a 192 MB heap for one 4K phone clip.
* `useLargeVideoBuffer = true`: 10 s to 300 s of buffer, `prioritizeTimeOverSizeThresholds`, and a target of
  `0.4 × total RAM` clamped to 384-768 MiB. Media3 1.11 stops loading when the heap is full with under 4 % free, which
  avoids some `OutOfMemoryError`s but keeps the heap at its limit. Never enable it on the Stick.
* Cap it with `MediaSliderConfiguration.loadControl` (snippet above: 24 MiB, ~8 s at 25 Mbit/s, plenty at 5 Mbit/s).
  Immich's `/video/playback` serves the transcoded version when the server has one, which usually has a lower bitrate
  than `/original`.

## Gotchas

* The library does reflection that R8 breaks, so `consumer-rules.pro` keeps `ViewPager.mScroller` (page transition speed)
  and `MetaDataItem` + subclasses (Gson JSON field names). They reach the host app automatically; if you copy the module
  elsewhere, copy the rules too.
* Toasts raised by the library ("Cannot play video: ...", "No items received ...", "Volume changed detected ...") are
  hard-coded English.
* `VOLUME_CHANGED_ACTION` is registered while the view is attached; a muted playing video is unmuted when the user
  changes the volume.
* Call `loadMediaSliderView` once per view instance and create a new view for each showing: the view plugins of an
  earlier call stay registered, and `onDestroy()` cannot be undone.
* `setDefaultExoFactory` is read when a video page settles, not when the view is created.
* Deleted from upstream: `layout/exo_player_control_view.xml`, which silently replaced Media3's own controller layout in
  the app (see `NOTICE`).
