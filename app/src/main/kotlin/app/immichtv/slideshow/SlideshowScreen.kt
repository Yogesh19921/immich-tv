package app.immichtv.slideshow

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.immichtv.R
import app.immichtv.core.data.ImmichClient
import app.immichtv.di.AppContainer
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.MessageState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Full-screen slideshow of [source], hosted in the media slider (a classic View) through [AndroidView].
 * [startIndex] is the position in the source to begin with (ignored for [SlideshowSource.Random]).
 *
 * Remote: Select pauses/resumes, Left/Right go to the previous/next asset, Up/Down open the controller (seek bar,
 * mute, ...), Back closes the controller or leaves via [onExit]. The settings are read once when the screen opens.
 * Everything is released when the screen leaves the composition.
 */
@Composable
fun SlideshowScreen(
    source: SlideshowSource,
    container: AppContainer,
    startIndex: Int = 0,
    onExit: () -> Unit,
) {
    val client by container.client.collectAsStateWithLifecycle()
    val current = client
    if (current == null) {
        LaunchedEffect(Unit) { onExit() }
    } else {
        SlideshowContent(source, current, container, startIndex, onExit)
    }
}

private sealed interface LoadState {
    data object Loading : LoadState
    data object Empty : LoadState
    data class Failed(val message: String?) : LoadState
    class Ready(val loader: SlideshowLoader, val first: SlideshowLoader.Batch) : LoadState
}

@Composable
private fun SlideshowContent(
    source: SlideshowSource,
    client: ImmichClient,
    container: AppContainer,
    startIndex: Int,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val settings = remember { SlideshowSettingsRepository.get(context).slideshow.value }
    val includePartners = remember { container.settings.showPartnerPhotos.value }
    var attempt by remember { mutableIntStateOf(0) }
    val state by produceState<LoadState>(LoadState.Loading, source, startIndex, attempt) {
        value = LoadState.Loading
        // Glide's setup must run on the main thread, which is where a producer starts; only the network part moves off it.
        SlideshowNetworking.install(context, container.okHttp, settings.lowMemory)
        value = withContext(Dispatchers.Default) {
            open(source, client, settings, startIndex, includePartners)
        }
    }

    when (val s = state) {
        is LoadState.Ready -> SlideshowPlayer(s, settings, client, container, onExit)
        LoadState.Loading -> {
            BackHandler(onBack = onExit)
            LoadingState(Modifier.fillMaxSize())
        }
        LoadState.Empty -> {
            BackHandler(onBack = onExit)
            MessageState(stringResource(R.string.immich_nothing_here_yet), Modifier.fillMaxSize())
        }
        is LoadState.Failed -> {
            BackHandler(onBack = onExit)
            RetryMessage(onRetry = { attempt++ })
        }
    }
}

/** The failure message with the Retry button already focused, so that one press of Select retries. */
@Composable
private fun RetryMessage(onRetry: () -> Unit) {
    val focus = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().focusRequester(focus).focusGroup()) {
        MessageState(
            message = stringResource(R.string.immich_errors_failed_to_load_assets),
            modifier = Modifier.fillMaxSize(),
            actionLabel = stringResource(R.string.immich_retry),
            onAction = onRetry,
        )
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

private suspend fun open(
    source: SlideshowSource,
    client: ImmichClient,
    settings: SlideshowSettings,
    startIndex: Int,
    includePartners: Boolean,
): LoadState {
    val loader = SlideshowLoader(source, ImmichSlideshowBackend(client, includePartners), settings.loaderOptions(inApp = true), startIndex)
    return try {
        val first = loader.next()
        if (first.items.isEmpty()) LoadState.Empty else LoadState.Ready(loader, first)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("Slideshow", "Opening ${source.key} failed", e)
        LoadState.Failed(e.message)
    }
}

private class SliderHolder {
    var view: SlideshowSliderView? = null
}

@Composable
private fun SlideshowPlayer(
    ready: LoadState.Ready,
    settings: SlideshowSettings,
    client: ImmichClient,
    container: AppContainer,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val holder = remember { SliderHolder() }
    val focusRequester = remember { FocusRequester() }
    val config = remember(ready) {
        val textureForVideos = container.settings.compatVideo.value
        SlideshowConfig.create(
            settings = settings,
            items = ready.first.items.map { it.toSliderItemViewHolder(client.media, textureForVideos) },
            loadMore = if (ready.first.hasMore) ready.loader.asLoadMore(client.media, textureForVideos) else null,
            selectTogglesPlayback = true,
        )
    }

    // The slider closes its controller on Back by itself on Android 7 (the key reaches it first); where Back is
    // routed to the activity's back dispatcher first (Android 13+) the same is done here.
    BackHandler {
        val slider = holder.view
        if (slider != null && slider.isControllerVisible()) slider.hideControls() else onExit()
    }
    PauseWhileStopped(holder)
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    DisposableEffect(Unit) { onDispose { SlideshowNetworking.release(context) } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            // Keys that reach Compose because it holds the focus (not the slider) go to the slider all the same.
            .onPreviewKeyEvent { holder.view?.dispatchKeyEvent(it.nativeKeyEvent) == true },
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                SlideshowConfig.newSlider(ctx, container.okHttp).also {
                    it.start(config)
                    it.keepScreenOn = true
                    holder.view = it
                }
            },
            onRelease = {
                holder.view = null
                it.onDestroy()
            },
        )
    }
}

/** Stops the timer and the video while the screen is in the background; resumes what was playing. */
@Composable
private fun PauseWhileStopped(holder: SliderHolder) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        var slideshowWasPlaying = false
        var videoWasPlaying = false
        val observer = LifecycleEventObserver { _, event ->
            val slider = holder.view ?: return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    slideshowWasPlaying = slider.isSlideshowPlaying
                    videoWasPlaying = slider.pauseVideo()
                    slider.setSlideshowPlaying(false)
                }
                Lifecycle.Event.ON_START -> {
                    if (slideshowWasPlaying) slider.setSlideshowPlaying(true)
                    if (videoWasPlaying) slider.resumeVideo()
                    slideshowWasPlaying = false
                    videoWasPlaying = false
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}
