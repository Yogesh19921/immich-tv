package app.immichtv.ui.player

import android.util.Log
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import androidx.tv.material3.Text
import app.immichtv.BuildConfig
import app.immichtv.R
import app.immichtv.ui.common.Formatters
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.components.Spinner
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.Locale

/**
 * Full-screen video player. [sources] are tried in order: normally the progressive stream, then the
 * adaptive HLS rendition as a fallback when the device cannot decode the first. Remote control:
 * Select / Play-Pause toggles, Left/Right (or Rewind/Fast-forward) seek with acceleration while held,
 * any key reveals the controls, Back leaves.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    sources: List<String>,
    okHttp: OkHttpClient,
    modifier: Modifier = Modifier,
    title: String? = null,
    /**
     * Draw the video into a TextureView instead of a SurfaceView. Needed for vertical phone videos: they carry a
     * "rotate 90" flag, and on TV hardware such as the Fire TV Stick 4K and some Sony sets the hardware video layer of a
     * SurfaceView ignores it, so the picture shows sideways and stretched inside a correctly shaped vertical canvas.
     * A TextureView is drawn by the app's own window and rotates properly. Everything else keeps the cheaper SurfaceView,
     * unless the "video compatibility mode" setting asks for a TextureView everywhere.
     */
    textureView: Boolean = false,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    var sourceIndex by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var position by remember { mutableLongStateOf(0L) }
    var bufferedPosition by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var controlsVisible by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var seekTarget by remember { mutableStateOf<Long?>(null) }
    var seekJob by remember { mutableStateOf<Job?>(null) }
    var diagnostics by remember {
        mutableStateOf(VideoDiagnostics(surface = if (textureView) "TextureView" else "SurfaceView"))
    }
    // Test builds show what the player decodes right away; in the release build the Menu key toggles it.
    var showInfo by remember { mutableStateOf(BuildConfig.DEBUG_SCREENS) }

    val player = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(okHttp)))
            // If the preferred hardware decoder fails, let ExoPlayer try the next one before giving up.
            .setRenderersFactory(DefaultRenderersFactory(context).setEnableDecoderFallback(true))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true,
            )
            .build()
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) controlsVisible = true
            }

            override fun onPlayerError(e: PlaybackException) {
                if (sourceIndex < sources.lastIndex) sourceIndex += 1 else error = e.errorCodeName
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                diagnostics = diagnostics.withShown(videoSize)
            }
        }
        val analytics = object : AnalyticsListener {
            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: DecoderReuseEvaluation?,
            ) {
                diagnostics = diagnostics.withFormat(format)
            }

            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                diagnostics = diagnostics.copy(decoder = decoderName)
            }

            override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                diagnostics = diagnostics.copy(droppedFrames = diagnostics.droppedFrames + droppedFrames)
            }
        }
        player.addListener(listener)
        player.addAnalyticsListener(analytics)
        onDispose {
            player.removeListener(listener)
            player.removeAnalyticsListener(analytics)
            player.release()
        }
    }

    LaunchedEffect(sourceIndex) {
        error = null
        player.setMediaItem(MediaItem.fromUri(sources[sourceIndex]))
        player.prepare()
        player.playWhenReady = true
    }

    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    // Everything the player knows about the picture goes to the log too, for `adb logcat -s PlayerInfo`.
    LaunchedEffect(diagnostics) {
        if (diagnostics.hasVideo) {
            val lines = diagnostics.lines(view.displayDescription(), view.width, view.height)
            Log.i(INFO_TAG, lines.joinToString(" | "))
        }
    }
    // Poll the position only while the controls are on screen.
    LaunchedEffect(controlsVisible) {
        while (controlsVisible) {
            position = player.currentPosition
            bufferedPosition = player.bufferedPosition
            duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            delay(400)
        }
    }

    // Hide the controls a few seconds after the last interaction while playing.
    LaunchedEffect(controlsVisible, isPlaying, interaction) {
        if (controlsVisible && isPlaying) {
            delay(CONTROLS_TIMEOUT_MS)
            controlsVisible = false
        }
    }

    fun seekBy(deltaMs: Long) {
        val base = seekTarget ?: player.currentPosition
        val limit = if (duration > 0) duration else Long.MAX_VALUE
        val target = (base + deltaMs).coerceIn(0L, limit)
        seekTarget = target
        seekJob?.cancel()
        // Apply the seek once the key presses pause, so holding the key does not hammer the network.
        seekJob = scope.launch {
            delay(SEEK_DEBOUNCE_MS)
            player.seekTo(target)
            seekTarget = null
        }
    }

    fun togglePlay() {
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        if (player.isPlaying) player.pause() else player.play()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                interaction++
                val repeat = event.nativeKeyEvent.repeatCount
                // Hold to accelerate: 10 s, growing by 5 s per repeat up to 2 minutes.
                val step = (SEEK_STEP_MS + repeat * 5_000L).coerceAtMost(120_000L)
                when (event.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause, Key.Spacebar -> {
                        controlsVisible = true
                        togglePlay()
                        true
                    }
                    Key.MediaPlay -> {
                        controlsVisible = true
                        player.play()
                        true
                    }
                    Key.MediaPause -> {
                        controlsVisible = true
                        player.pause()
                        true
                    }
                    Key.DirectionLeft, Key.MediaRewind -> {
                        controlsVisible = true
                        seekBy(-(if (event.key == Key.MediaRewind) step * 3 else step))
                        true
                    }
                    Key.DirectionRight, Key.MediaFastForward -> {
                        controlsVisible = true
                        seekBy(if (event.key == Key.MediaFastForward) step * 3 else step)
                        true
                    }
                    Key.DirectionUp, Key.DirectionDown -> {
                        controlsVisible = true
                        true
                    }
                    Key.Menu -> {
                        showInfo = !showInfo
                        true
                    }
                    else -> false
                }
            },
    ) {
        ContentFrame(
            player = player,
            modifier = Modifier.fillMaxSize(),
            surfaceType = if (textureView) SURFACE_TYPE_TEXTURE_VIEW else SURFACE_TYPE_SURFACE_VIEW,
            contentScale = ContentScale.Fit,
        )

        if (showInfo) {
            VideoInfoOverlay(
                lines = diagnostics.lines(view.displayDescription(), view.width, view.height),
                modifier = Modifier.align(Alignment.TopStart),
            )
        }

        if (buffering && error == null) {
            Spinner(modifier = Modifier.align(Alignment.Center), size = 56.dp, color = Color.White)
        }

        AnimatedVisibility(
            visible = controlsVisible && error == null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Controls(
                title = title,
                isPlaying = isPlaying,
                position = seekTarget ?: position,
                bufferedPosition = bufferedPosition,
                duration = duration,
                seeking = seekTarget != null,
            )
        }

        error?.let {
            MessageState(
                message = androidx.compose.ui.res.stringResource(R.string.player_error),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun Controls(
    title: String?,
    isPlaying: Boolean,
    position: Long,
    bufferedPosition: Long,
    duration: Long,
    seeking: Boolean,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
            .padding(horizontal = Dimens.ScreenPaddingHorizontal, vertical = Dimens.ScreenPaddingVertical),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!title.isNullOrBlank()) {
            Text(title, fontSize = 20.sp, color = ImmichColors.TextPrimary)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Image(
                imageVector = if (isPlaying && !seeking) AppIcons.Pause else AppIcons.PlayArrow,
                contentDescription = null,
                colorFilter = ColorFilter.tint(Color.White),
                modifier = Modifier.size(28.dp),
            )
            Text(Formatters.duration(position.coerceAtLeast(0)) ?: "0:00", fontSize = 16.sp, color = ImmichColors.TextPrimary, modifier = Modifier.width(60.dp))
            SeekBar(
                progress = if (duration > 0) position.toFloat() / duration else 0f,
                buffered = if (duration > 0) bufferedPosition.toFloat() / duration else 0f,
                modifier = Modifier.weight(1f).height(14.dp),
            )
            Text(Formatters.duration(duration) ?: "--:--", fontSize = 16.sp, color = ImmichColors.TextSecondary, modifier = Modifier.width(60.dp))
        }
    }
}

@Composable
private fun SeekBar(progress: Float, buffered: Float, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val trackHeight = 6.dp.toPx()
        val top = (size.height - trackHeight) / 2
        val radius = CornerRadius(trackHeight / 2)
        drawRoundRect(Color.White.copy(alpha = 0.25f), Offset(0f, top), Size(size.width, trackHeight), radius)
        drawRoundRect(Color.White.copy(alpha = 0.35f), Offset(0f, top), Size(size.width * buffered.coerceIn(0f, 1f), trackHeight), radius)
        val x = size.width * progress.coerceIn(0f, 1f)
        drawRoundRect(ImmichColors.Primary, Offset(0f, top), Size(x, trackHeight), radius)
        drawCircle(Color.White, radius = 7.dp.toPx(), center = Offset(x, size.height / 2))
    }
}

private const val CONTROLS_TIMEOUT_MS = 4_000L
private const val SEEK_DEBOUNCE_MS = 350L
private const val SEEK_STEP_MS = 10_000L
private const val INFO_TAG = "PlayerInfo"

/** The info overlay (Menu key): what the player decodes and how it lays the picture out, small monospace text top left. */
@Composable
private fun VideoInfoOverlay(lines: List<String>, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .padding(horizontal = Dimens.ScreenPaddingHorizontal, vertical = Dimens.ScreenPaddingVertical)
            .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        lines.forEach { Text(it, fontSize = 13.sp, color = Color.White, fontFamily = FontFamily.Monospace) }
    }
}

/** `3840x2160 @ 60 Hz`: the mode of the screen this view is on, or null when it cannot be told. */
private fun View.displayDescription(): String? = display?.mode?.let {
    "${it.physicalWidth}x${it.physicalHeight} @ ${"%.0f".format(Locale.US, it.refreshRate)} Hz"
}

/** What the player lays out: the size (after rotation and pixel ratio) it reports. */
private fun VideoDiagnostics.withShown(size: VideoSize): VideoDiagnostics = copy(
    shownWidth = size.width,
    shownHeight = size.height,
    shownPixelRatio = size.pixelWidthHeightRatio,
)

/** What the file says about the video: codec, size, rotation flag, frame rate, colours. */
@OptIn(UnstableApi::class)
private fun VideoDiagnostics.withFormat(format: Format): VideoDiagnostics = copy(
    mimeType = format.sampleMimeType,
    codecs = format.codecs,
    streamWidth = format.width.coerceAtLeast(0),
    streamHeight = format.height.coerceAtLeast(0),
    rotationDegrees = format.rotationDegrees,
    pixelRatio = format.pixelWidthHeightRatio,
    frameRate = format.frameRate.coerceAtLeast(0f),
    bitrate = (format.bitrate.takeIf { it > 0 } ?: format.averageBitrate).coerceAtLeast(0),
    dynamicRange = when (format.colorInfo?.colorTransfer) {
        C.COLOR_TRANSFER_HLG -> "HLG"
        C.COLOR_TRANSFER_ST2084 -> "HDR10 (PQ)"
        else -> null
    },
)
