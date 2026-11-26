package app.immichtv.ui.map

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.immichtv.BuildConfig
import app.immichtv.R
import app.immichtv.core.data.ImmichClient
import app.immichtv.core.data.map.GeoPoint
import app.immichtv.core.data.map.MapRepository
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.theme.ImmichColors

/**
 * The map destination: loads the photo locations and the map style, then shows [MapScreen]; until then, or when
 * that fails or there is nothing to show, a state view instead.
 *
 * This file deliberately has no MapLibre types in it. With `-Pimmichtv.map=false` MapLibre is not packaged,
 * [BuildConfig.MAP_ENABLED] is false, and [MapScreen] (the only code that touches MapLibre) is never reached,
 * so R8 drops it.
 *
 * @param initialCenter where to start instead of fitting every photo, with [initialZoom] (a default zoom if null)
 * @param onOpenArea the user wants the photos of an area: `bbox` is `west,south,east,north` for
 *   `TimelineFilter(bbox = ...)` and [MapRepository.areaTimeline], `title` a place name or "Map" for its header
 * @param onClose Back was pressed
 */
@Composable
fun MapScreenHost(
    client: ImmichClient,
    initialCenter: GeoPoint? = null,
    initialZoom: Double? = null,
    onOpenArea: (bbox: String, title: String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!BuildConfig.MAP_ENABLED) {
        BackHandler(onBack = onClose)
        MessageState(stringResource(R.string.map_unavailable), modifier.fillMaxSize())
        return
    }
    val viewModel: MapViewModel = viewModel(
        factory = viewModelFactory { initializer { MapViewModel(MapRepository(client.api, client.repository)) } },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()

    // MapScreen handles Back itself while it is on screen.
    BackHandler(enabled = state !is MapUiState.Ready, onBack = onClose)

    Box(modifier.fillMaxSize().background(ImmichColors.Background)) {
        when (val current = state) {
            MapUiState.Loading -> LoadingState(Modifier.fillMaxSize())
            MapUiState.Empty -> MessageState(stringResource(R.string.map_empty), Modifier.fillMaxSize())
            is MapUiState.Failed -> MessageState(
                message = stringResource(if (current.offline) R.string.map_error_offline else R.string.immich_errors_unable_to_load_map),
                modifier = Modifier.fillMaxSize(),
                actionLabel = stringResource(R.string.immich_retry),
                onAction = viewModel::retry,
            )
            is MapUiState.Ready -> MapScreen(
                markers = current.markers,
                styleUrl = current.styleUrl,
                onOpenArea = onOpenArea,
                onClose = onClose,
                initialCenter = viewModel.savedCamera?.center ?: initialCenter,
                initialZoom = viewModel.savedCamera?.zoom ?: initialZoom,
                onCameraChanged = { center, zoom -> viewModel.savedCamera = MapCamera(center, zoom) },
            )
        }
    }
}
