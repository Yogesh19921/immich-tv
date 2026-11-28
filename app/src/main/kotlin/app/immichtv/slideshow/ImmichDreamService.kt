package app.immichtv.slideshow

import android.service.dreams.DreamService
import android.util.Log
import android.view.KeyEvent
import android.widget.Toast
import androidx.annotation.StringRes
import app.immichtv.ImmichTvApp
import app.immichtv.R
import app.immichtv.core.data.ImmichClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.giejay.mediaslider.util.MediaSliderListener

/** Which keys end the screensaver. Back is also handled by [DreamService] itself on most devices. */
internal object DreamKeys {
    fun exitsDream(keyCode: Int, controllerVisible: Boolean): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_BACK -> true
        // With the controller open, Select belongs to the focused button.
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> !controllerVisible
        else -> false
    }
}

/**
 * The screensaver: a slideshow of the photos chosen in [ScreensaverSettings] (random photos by default) in the media
 * slider. Select, Enter and Back leave it, Left/Right step through the photos and Down opens the controller; nothing
 * else pauses it. It is selected with [ScreensaverSetup] (Android has no picker for third-party screensavers on TV).
 *
 * The dream runs in the app's process and can run for hours, so it is kept lean: preview-size photos, a capped
 * playlist and caches ([SlideshowNetworking]), no zoom and pan before Android 8 unless the user turned it on, and
 * videos only when asked for. Everything is released in [onDreamingStopped].
 */
class ImmichDreamService : DreamService(), MediaSliderListener {
    private var slider: SlideshowSliderView? = null
    private var scope: CoroutineScope? = null
    private var client: ImmichClient? = null
    private var settings = ScreensaverSettings()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = true
        isFullscreen = true

        val container = (application as ImmichTvApp).container
        val signedIn = container.client.value
        if (signedIn == null) {
            toast(R.string.screensaver_signed_out)
            finish()
            return
        }
        client = signedIn
        settings = SlideshowSettingsRepository.get(this).screensaver.value
        SlideshowNetworking.install(this, container.okHttp, settings.playback.lowMemory)
        // The service itself is the context: the slider asks it (as MediaSliderListener) before it acts on a key.
        slider = SlideshowConfig.newSlider(this, container.okHttp).also { setContentView(it) }
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        val view = slider ?: return
        val signedIn = client ?: return
        val loading = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = loading
        loading.launch {
            try {
                play(view, signedIn)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "The screensaver failed", e)
                exitWith(R.string.immich_errors_failed_to_load_assets)
            }
        }
    }

    private suspend fun play(view: SlideshowSliderView, signedIn: ImmichClient) {
        val container = (application as ImmichTvApp).container
        val textureForVideos = container.settings.compatVideo.value
        val playback = settings.playback
        val loader = SlideshowLoader(
            settings.toSource(),
            ImmichSlideshowBackend(signedIn, container.settings.showPartnerPhotos.value),
            playback.loaderOptions(inApp = false),
        )
        val first = withContext(Dispatchers.Default) { firstBatch(loader) }
        when {
            first == null -> exitWith(R.string.immich_errors_failed_to_load_assets)
            first.items.isEmpty() -> exitWith(R.string.immich_nothing_here_yet)
            else -> view.start(
                SlideshowConfig.create(
                    settings = playback,
                    items = first.items.map { it.toSliderItemViewHolder(signedIn.media, textureForVideos) },
                    loadMore = if (first.hasMore) loader.asLoadMore(signedIn.media, textureForVideos) else null,
                    selectTogglesPlayback = false,
                ),
            )
        }
    }

    // The network may still be coming up when the TV wakes into the screensaver: try a few times before giving up.
    private suspend fun firstBatch(loader: SlideshowLoader): SlideshowLoader.Batch? {
        repeat(FIRST_LOAD_ATTEMPTS) { attempt ->
            try {
                return loader.next()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading the screensaver failed (attempt ${attempt + 1})", e)
                if (attempt < FIRST_LOAD_ATTEMPTS - 1) delay(FIRST_LOAD_PAUSE_MS * (attempt + 1))
            }
        }
        return null
    }

    private fun exitWith(@StringRes message: Int) {
        toast(message)
        finish()
    }

    private fun toast(@StringRes message: Int) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun onButtonPressed(keyEvent: KeyEvent): Boolean {
        if (!DreamKeys.exitsDream(keyEvent.keyCode, slider?.isControllerVisible() == true)) return false
        finish()
        return true
    }

    override fun onDreamingStopped() {
        release()
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    private fun release() {
        scope?.cancel()
        scope = null
        slider?.onDestroy()
        slider = null
        client = null
        SlideshowNetworking.release(this)
    }

    private companion object {
        const val TAG = "ImmichDream"
        const val FIRST_LOAD_ATTEMPTS = 3
        const val FIRST_LOAD_PAUSE_MS = 2_000L
    }
}
