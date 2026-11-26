package app.immichtv.ui.map

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.map.AreaSummary
import app.immichtv.core.data.map.DoubleTapDetector
import app.immichtv.core.data.map.GeoBounds
import app.immichtv.core.data.map.GeoPoint
import app.immichtv.core.data.map.HoldRepeatLimiter
import app.immichtv.core.data.map.MapMarkerIndex
import app.immichtv.ui.components.Spinner
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors

/** An arrow key held down pans at most once per this long, whatever the remote's repeat rate. */
private const val PAN_REPEAT_MS = 160L

/** Zooming (and Select, which zooms) repeats at most once per this long; a zoom animation takes about as long. */
private const val ZOOM_REPEAT_MS = 450L

/** Two presses of Down within this long focus the "show photos" button. */
private const val DOUBLE_TAP_MS = 280L

/**
 * The interactive photo map, for a remote with a D-pad and no touchscreen.
 *
 * The photos are clustered bubbles with their counts; the crosshair at the centre of the view is the pointer.
 *
 *  - Arrows pan by a quarter of the view per press; hold to keep going.
 *  - Select zooms in one level at the crosshair. On a cluster it zooms into that cluster; on a single photo
 *    location it opens the photos taken there ([onOpenArea] with a box of about 30 m).
 *  - Menu or Rewind zoom out; Fast-forward zooms in.
 *  - Play/Pause opens the photos in view, as does the bottom bar's button. To reach the button press Down twice
 *    quickly; Up returns to the map. (Down pans the map, so the button cannot be reached by moving down.)
 *  - Back calls [onClose].
 *
 * If the base map cannot be loaded (no internet, an unreachable tile server) a message with a retry button is shown.
 * All the memory and GPU safeguards for the Fire TV Stick are in [MapController]; MapLibre is told about low
 * memory from here, and the map is destroyed when this leaves the composition.
 *
 * @param markers every photo location; at least one (an empty library has nothing to show, see [MapScreenHost])
 * @param styleUrl the MapLibre style JSON URL of the base map
 * @param initialCenter where to start, with [initialZoom]; by default the view fits every photo
 * @param onOpenArea the user wants the photos of an area: `bbox` is `west,south,east,north`, `title` the place
 *   name when there is a clear one
 * @param onCameraChanged the view the map settled in (the centre and zoom), for restoring it later
 */
@Composable
fun MapScreen(
    markers: MapMarkerIndex,
    styleUrl: String,
    initialCenter: GeoPoint? = null,
    initialZoom: Double? = null,
    onOpenArea: (bbox: String, title: String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onCameraChanged: (center: GeoPoint, zoom: Double) -> Unit = { _, _ -> },
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var status by remember { mutableStateOf<MapStatus>(MapStatus.Loading) }
    // Until the camera has settled the whole library is in view, or close to it.
    var summary by remember(markers) { mutableStateOf(AreaSummary(count = markers.size, place = null)) }
    val latestOnCameraChanged by rememberUpdatedState(onCameraChanged)
    val mapTitle = stringResource(R.string.immich_map)

    val controller = remember(markers, styleUrl) {
        MapController(
            context = context,
            markers = markers,
            styleUrl = styleUrl,
            startCamera = initialCenter?.let { MapCamera(it, initialZoom ?: MapTuning.DEFAULT_ZOOM) },
            events = MapEvents(
                onStatus = { status = it },
                onSettled = { settled, camera ->
                    summary = settled
                    latestOnCameraChanged(camera.center, camera.zoom)
                },
            ),
        )
    }

    DisposableEffect(controller, lifecycle) {
        lifecycle.addObserver(controller.lifecycleObserver)
        controller.start()
        val appContext = context.applicationContext
        val memory = object : ComponentCallbacks2 {
            // The RUNNING_* levels are deprecated from Android 14, but they are what Android 7.1 sends under pressure.
            @Suppress("DEPRECATION")
            override fun onTrimMemory(level: Int) {
                if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) controller.onLowMemory()
            }

            @Suppress("OVERRIDE_DEPRECATION")
            override fun onLowMemory() = controller.onLowMemory()

            override fun onConfigurationChanged(newConfig: Configuration) = Unit
        }
        appContext.registerComponentCallbacks(memory)
        onDispose {
            appContext.unregisterComponentCallbacks(memory)
            lifecycle.removeObserver(controller.lifecycleObserver)
            controller.release()
        }
    }

    val mapFocus = remember { FocusRequester() }
    val buttonFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    var buttonFocused by remember { mutableStateOf(false) }
    val failure = status as? MapStatus.Failed

    // The retry button takes the focus while the map is failed, and gives it back to the map afterwards.
    LaunchedEffect(failure != null) {
        runCatching { (if (failure != null) retryFocus else mapFocus).requestFocus() }
    }

    val panLimiter = remember { HoldRepeatLimiter(PAN_REPEAT_MS) }
    val zoomLimiter = remember { HoldRepeatLimiter(ZOOM_REPEAT_MS) }
    val downTap = remember { DoubleTapDetector(DOUBLE_TAP_MS) }

    fun openVisibleArea() {
        val bounds = controller.visibleBounds() ?: return
        val area = markers.summarize(bounds)
        if (area.count > 0) onOpenArea(bounds.toBboxParam(), area.place?.title ?: mapTitle)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ImmichColors.Background)
            .focusRequester(mapFocus)
            .focusable()
            .onPreviewKeyEvent { event ->
                // While the retry button is up it needs the keys; Back is handled by BackHandler.
                if (failure != null || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (buttonFocused) {
                    return@onPreviewKeyEvent when (event.key) {
                        Key.DirectionUp -> {
                            runCatching { mapFocus.requestFocus() }
                            true
                        }
                        Key.DirectionLeft, Key.DirectionRight, Key.DirectionDown -> true
                        else -> false
                    }
                }
                val repeat = event.nativeKeyEvent.repeatCount
                val now = event.nativeKeyEvent.eventTime
                if (event.key != Key.DirectionDown) downTap.reset()
                when (event.key) {
                    Key.DirectionLeft -> pan(controller, panLimiter, PanDirection.Left, now, repeat)
                    Key.DirectionRight -> pan(controller, panLimiter, PanDirection.Right, now, repeat)
                    Key.DirectionUp -> pan(controller, panLimiter, PanDirection.Up, now, repeat)
                    Key.DirectionDown -> {
                        if (repeat == 0 && downTap.onPress(now) && summary.count > 0) {
                            controller.cancelPan()
                            runCatching { buttonFocus.requestFocus() }
                        } else if (panLimiter.accept(now, repeat)) {
                            controller.pan(PanDirection.Down)
                        }
                        true
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (zoomLimiter.accept(now, repeat)) {
                            val outcome = controller.select()
                            if (outcome is SelectOutcome.Place && repeat == 0) {
                                val area = GeoBounds.around(outcome.position, MapTuning.POINT_AREA_RADIUS_METERS)
                                onOpenArea(area.toBboxParam(), outcome.label?.title ?: mapTitle)
                            }
                        }
                        true
                    }
                    Key.Menu, Key.MediaRewind, Key.ZoomOut, Key.Minus, Key.NumPadSubtract -> {
                        if (zoomLimiter.accept(now, repeat)) controller.zoomOut()
                        true
                    }
                    Key.MediaFastForward, Key.ZoomIn, Key.Plus, Key.Equals, Key.NumPadAdd -> {
                        if (zoomLimiter.accept(now, repeat)) controller.zoomIn()
                        true
                    }
                    Key.MediaPlayPause, Key.MediaPlay -> {
                        if (repeat == 0) openVisibleArea()
                        true
                    }
                    else -> false
                }
            },
    ) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(factory = { controller.view }, modifier = Modifier.fillMaxSize())

            when {
                failure != null -> StyleFailure(
                    offline = failure.offline,
                    retryFocus = retryFocus,
                    onRetry = controller::retry,
                    modifier = Modifier.fillMaxSize(),
                )
                status is MapStatus.Loading -> Spinner(Modifier.align(Alignment.Center), size = 48.dp)
                else -> Crosshair(Modifier.align(Alignment.Center))
            }

            Text(
                text = stringResource(R.string.map_attribution),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .background(ImmichColors.Background.copy(alpha = 0.6f), RoundedCornerShape(3.dp))
                    .padding(horizontal = 4.dp),
                color = ImmichColors.TextSecondary,
                fontSize = 10.sp,
            )
        }

        BottomBar(
            summary = summary,
            buttonFocus = buttonFocus,
            onButtonFocusChanged = { buttonFocused = it },
            onShowArea = ::openVisibleArea,
        )
    }
}

private fun pan(controller: MapController, limiter: HoldRepeatLimiter, direction: PanDirection, now: Long, repeat: Int): Boolean {
    if (limiter.accept(now, repeat)) controller.pan(direction)
    return true
}

@Composable
private fun BottomBar(
    summary: AreaSummary,
    buttonFocus: FocusRequester,
    onButtonFocusChanged: (Boolean) -> Unit,
    onShowArea: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ImmichColors.Surface)
            .padding(start = Dimens.ScreenPaddingHorizontal, end = Dimens.ScreenPaddingHorizontal, top = 10.dp, bottom = Dimens.ScreenPaddingVertical),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val count = if (summary.count > 0) {
                pluralStringResource(R.plurals.immich_map_assets_in_bounds, summary.count, summary.count)
            } else {
                stringResource(R.string.map_no_photos_here)
            }
            Text(
                text = listOfNotNull(count, summary.place?.title).joinToString("  ·  "),
                style = MaterialTheme.typography.titleMedium,
                color = ImmichColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.map_hint),
                style = MaterialTheme.typography.labelSmall,
                color = ImmichColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Button(
            onClick = onShowArea,
            enabled = summary.count > 0,
            modifier = Modifier
                .focusRequester(buttonFocus)
                .onFocusChanged { onButtonFocusChanged(it.isFocused) },
            colors = ButtonDefaults.colors(
                containerColor = ImmichColors.SurfaceVariant,
                contentColor = ImmichColors.TextPrimary,
                focusedContainerColor = ImmichColors.TextPrimary,
                focusedContentColor = ImmichColors.OnPrimary,
            ),
        ) { Text(stringResource(R.string.immich_show_photos_in_area)) }
    }
}

@Composable
private fun StyleFailure(offline: Boolean, retryFocus: FocusRequester, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.background(ImmichColors.Background.copy(alpha = 0.92f)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                text = stringResource(if (offline) R.string.map_error_offline else R.string.immich_errors_unable_to_load_map),
                style = MaterialTheme.typography.titleMedium,
                color = ImmichColors.TextSecondary,
            )
            Button(
                onClick = onRetry,
                modifier = Modifier.focusRequester(retryFocus),
                colors = ButtonDefaults.colors(
                    containerColor = ImmichColors.SurfaceVariant,
                    contentColor = ImmichColors.TextPrimary,
                    focusedContainerColor = ImmichColors.TextPrimary,
                    focusedContentColor = ImmichColors.OnPrimary,
                ),
            ) { Text(stringResource(R.string.immich_retry)) }
        }
    }
}

/** The pointer: a small cross with a gap at the middle, dark-edged so it shows on any map colour. */
@Composable
private fun Crosshair(modifier: Modifier = Modifier) {
    Canvas(modifier.size(36.dp)) {
        val reach = size.minDimension / 2f
        val gap = reach * 0.3f
        fun arms(color: Color, width: Float) {
            drawLine(color, Offset(center.x - reach, center.y), Offset(center.x - gap, center.y), width, StrokeCap.Round)
            drawLine(color, Offset(center.x + gap, center.y), Offset(center.x + reach, center.y), width, StrokeCap.Round)
            drawLine(color, Offset(center.x, center.y - reach), Offset(center.x, center.y - gap), width, StrokeCap.Round)
            drawLine(color, Offset(center.x, center.y + gap), Offset(center.x, center.y + reach), width, StrokeCap.Round)
        }
        arms(Color.Black.copy(alpha = 0.55f), width = 7f)
        arms(Color.White, width = 3f)
    }
}
