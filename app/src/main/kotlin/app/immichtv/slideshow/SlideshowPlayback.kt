package app.immichtv.slideshow

import android.content.Context
import android.util.Log
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import app.immichtv.core.media.MediaUrls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import nl.giejay.mediaslider.adapter.AlignOption
import nl.giejay.mediaslider.adapter.MetaDataSliderItem
import nl.giejay.mediaslider.config.MediaSliderConfiguration
import nl.giejay.mediaslider.model.MetaDataType
import nl.giejay.mediaslider.model.SliderItemType
import nl.giejay.mediaslider.model.SliderItemViewHolder
import nl.giejay.mediaslider.plugin.MediaRemoteControlsKeyEventPlugin
import nl.giejay.mediaslider.plugin.MetadataViewPlugin
import nl.giejay.mediaslider.plugin.SliderControllerPlugin
import nl.giejay.mediaslider.plugin.SliderKeyEventPlugin
import nl.giejay.mediaslider.plugin.SliderKeyEventResult
import nl.giejay.mediaslider.plugin.SliderKeyEventState
import nl.giejay.mediaslider.transformations.GlideTransformations
import nl.giejay.mediaslider.util.LoadMore
import nl.giejay.mediaslider.util.LoadMoreResult
import nl.giejay.mediaslider.view.MediaSliderView
import okhttp3.OkHttpClient

/** The loader limits for this kind of slideshow: a long playlist in the app, a short one for the screensaver. */
fun SlideshowSettings.loaderOptions(inApp: Boolean): SlideshowLoader.Options = SlideshowLoader.Options(
    includeVideos = includeVideos,
    shuffle = shuffle,
    maxItems = when {
        inApp -> IN_APP_MAX_ITEMS
        lowMemory -> LOW_MEMORY_MAX_ITEMS
        else -> SlideshowLoader.DEFAULT_MAX_ITEMS
    },
)

private const val IN_APP_MAX_ITEMS = 2_000
private const val LOW_MEMORY_MAX_ITEMS = 200
private const val LOG_TAG = "Slideshow"
private const val LOAD_MORE_FIRST_RETRY_MS = 5_000L
private const val LOAD_MORE_MAX_RETRY_MS = 30_000L

/**
 * The slider's "load more" callback over this loader. It never fails: the slider crashes the app on an exception
 * and gets stuck once, so a failed load is retried here with a growing pause until it succeeds or the slider is
 * destroyed (which cancels the call).
 */
internal fun SlideshowLoader.asLoadMore(media: MediaUrls, textureForVideos: Boolean = false): LoadMore =
    { nextForSlider(media, textureForVideos) }

private suspend fun SlideshowLoader.nextForSlider(media: MediaUrls, textureForVideos: Boolean): LoadMoreResult {
    var pauseMs = LOAD_MORE_FIRST_RETRY_MS
    while (true) {
        try {
            val batch = next()
            return LoadMoreResult(batch.items.map { it.toSliderItemViewHolder(media, textureForVideos) }, batch.hasMore)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Loading more assets failed, retrying in $pauseMs ms", e)
            delay(pauseMs)
            pauseMs = minOf(pauseMs * 2, LOAD_MORE_MAX_RETRY_MS)
        }
    }
}

/** Single place that builds the [MediaSliderConfiguration], so the in-app slideshow and the screensaver agree. */
internal object SlideshowConfig {
    private const val OVERLAY_FONT_SP = 22
    private const val MAX_CUT_OFF_PERCENT = 20
    private const val EFFECT_PERCENT = 50
    private const val VIDEO_BUFFER_BYTES = 24 * 1024 * 1024
    private const val LOW_MEMORY_VIDEO_BUFFER_BYTES = 12 * 1024 * 1024

    /**
     * @param selectTogglesPlayback Select pauses/resumes (the in-app slideshow); when false Select is left to the host
     * (the screensaver leaves the dream on it).
     */
    @OptIn(UnstableApi::class)
    fun create(
        settings: SlideshowSettings,
        items: List<SliderItemViewHolder>,
        loadMore: LoadMore?,
        selectTogglesPlayback: Boolean,
        onAssetSelected: (SliderItemViewHolder) -> Unit = {},
    ): MediaSliderConfiguration {
        // One instance is both the view plugin (renders the overlay) and the controller plugin (hides the scrim
        // while the controller is open).
        val overlay = if (settings.showOverlay) MetadataViewPlugin() else null
        val kenBurns = settings.kenBurns && !settings.lowMemory
        val videoBufferBytes = if (settings.lowMemory) LOW_MEMORY_VIDEO_BUFFER_BYTES else VIDEO_BUFFER_BYTES
        return MediaSliderConfiguration(
            startPosition = 0,
            interval = settings.intervalSeconds,
            isOnlyUseThumbnails = true,
            isVideoSoundEnable = settings.playVideoSound,
            items = items,
            loadMore = loadMore,
            onAssetSelected = onAssetSelected,
            animationSpeedMillis = settings.transition.millis,
            maxCutOffHeight = MAX_CUT_OFF_PERCENT,
            maxCutOffWidth = MAX_CUT_OFF_PERCENT,
            glideTransformation = GlideTransformations.CENTER_INSIDE,
            gradiantOverlay = settings.showOverlay,
            enableSlideAnimation = settings.transition != TransitionSpeed.OFF,
            fadeTransition = true,
            metaDataConfig = if (settings.showOverlay) overlayMetaData() else emptyList(),
            zoomAndScrollPanorama = kenBurns,
            zoomEffectPercent = EFFECT_PERCENT,
            panEffectPercent = EFFECT_PERCENT,
            useLargeVideoBuffer = false,
            dpadSeeksInVideo = false,
            showDateTopLeft = false,
            controllerPlugins = listOfNotNull<SliderControllerPlugin>(overlay),
            viewPlugins = listOfNotNull(overlay),
            keyEventPlugins = listOf(SlideshowKeyPlugin(selectTogglesPlayback), MediaRemoteControlsKeyEventPlugin()),
            loadControl = {
                // Media3 buffers video in the Java heap; the default control grows to about 137 MB.
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(10_000, 30_000, 1_500, 3_000)
                    .setTargetBufferBytes(videoBufferBytes)
                    .setPrioritizeTimeOverSizeThresholds(false)
                    .build()
            },
        )
    }

    /** Date, then place, bottom left. */
    fun overlayMetaData() = listOf(
        MetaDataSliderItem(MetaDataType.DATE, AlignOption.LEFT, OVERLAY_FONT_SP),
        MetaDataSliderItem(MetaDataType.CITY, AlignOption.LEFT, OVERLAY_FONT_SP),
    )

    /** A slider that streams its videos through the shared client. Give it a configuration with [SlideshowSliderView.start]. */
    @OptIn(UnstableApi::class)
    fun newSlider(context: Context, okHttp: OkHttpClient): SlideshowSliderView =
        SlideshowSliderView(context).apply { setDefaultExoFactory(OkHttpDataSource.Factory(okHttp)) }
}

/** [MediaSliderView] with the few controls a host needs from outside. Call them only after [start]. */
internal class SlideshowSliderView(context: Context) : MediaSliderView(context) {
    val isSlideshowPlaying: Boolean get() = controller.slideShowPlaying

    /** Shows the first asset and starts advancing; call once. */
    fun start(config: MediaSliderConfiguration) {
        loadMediaSliderView(config)
        setSlideshowPlaying(true)
    }

    /** [toggleSlideshow] only toggles; this sets. */
    fun setSlideshowPlaying(playing: Boolean) {
        if (controller.slideShowPlaying != playing) toggleSlideshow(false)
    }

    fun pauseVideo(): Boolean {
        val player = controller.currentPlayer ?: return false
        val wasPlaying = player.isPlaying
        player.pause()
        return wasPlaying
    }

    fun resumeVideo() {
        controller.currentPlayer?.play()
    }

    fun hideControls() = controller.hideOverlayControls()
}

/**
 * Remote control of the slideshow, tried before the slider's own key handling:
 * Select pauses/resumes (when [selectTogglesPlayback]), Left/Right go to the previous/next asset once per press
 * (the slider would pause the slideshow on Left), Up opens the controller like Down does. While the controller is
 * open every key is left to it.
 */
internal class SlideshowKeyPlugin(private val selectTogglesPlayback: Boolean) : SliderKeyEventPlugin {

    override fun onKeyDown(event: KeyEvent, state: SliderKeyEventState): SliderKeyEventResult {
        if (state.isControllerVisible) return SliderKeyEventResult.UNHANDLED
        val firstPress = event.repeatCount == 0
        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (!selectTogglesPlayback) return SliderKeyEventResult.UNHANDLED
                if (firstPress) togglePlayback(state)
                SliderKeyEventResult.HANDLED_CONSUME
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (firstPress) state.controller.skipToNextAndRestartTimer()
                SliderKeyEventResult.HANDLED_CONSUME
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (firstPress) state.controller.skipToPreviousAndRestartTimer()
                SliderKeyEventResult.HANDLED_CONSUME
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (firstPress) openController(state)
                SliderKeyEventResult.HANDLED_CONSUME
            }
            else -> SliderKeyEventResult.UNHANDLED
        }
    }

    private fun togglePlayback(state: SliderKeyEventState) {
        val player = state.controller.currentPlayer
        if (state.currentItemType == SliderItemType.VIDEO && player != null) {
            if (player.isPlaying) player.pause() else player.play()
        } else {
            state.controller.toggleSlideshow(true)
        }
    }

    // The slider opens the controller on Down; there is no other entry point, so replay that key.
    private fun openController(state: SliderKeyEventState) {
        state.controller.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)) { false }
    }
}
