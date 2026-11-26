package app.immichtv.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.core.data.map.GeoPoint
import app.immichtv.core.data.map.MapMarkerIndex
import app.immichtv.core.data.map.MapRepository
import app.immichtv.core.net.ApiError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where a map view is looking: its centre and zoom level. */
data class MapCamera(val center: GeoPoint, val zoom: Double)

sealed interface MapUiState {
    data object Loading : MapUiState

    /** The photo locations and the style to draw them on, both loaded. */
    data class Ready(val markers: MapMarkerIndex, val styleUrl: String) : MapUiState

    /** The library has no geotagged photos. */
    data object Empty : MapUiState

    /** The server could not be asked; [offline] when the device has no connection to it at all. */
    data class Failed(val offline: Boolean) : MapUiState
}

/**
 * Loads what the map screen draws: the base map style and every photo location. The locations are packed into a
 * [MapMarkerIndex] (about 25 bytes each instead of a few hundred) as soon as they arrive, and the server's list is
 * dropped, so only the packed form stays in memory for as long as the screen is on the back stack.
 */
class MapViewModel(private val repository: MapRepository) : ViewModel() {

    private val mutableState = MutableStateFlow<MapUiState>(MapUiState.Loading)
    val state: StateFlow<MapUiState> = mutableState.asStateFlow()

    /**
     * The view the user left the map in. The screen leaves the composition while the photos of an area are open
     * on top of it, and picks up from here when it comes back.
     */
    var savedCamera: MapCamera? = null

    init {
        load()
    }

    private var loading: Job? = null

    fun retry() = load()

    private fun load() {
        mutableState.value = MapUiState.Loading
        loading?.cancel()
        loading = viewModelScope.launch {
            try {
                val (index, styleUrl) = coroutineScope {
                    val style = async { repository.styleUrl(dark = true) }
                    val markers = async { repository.markers() }
                    withContext(Dispatchers.Default) { MapMarkerIndex.from(markers.await()) } to style.await()
                }
                mutableState.value = if (index.size == 0) MapUiState.Empty else MapUiState.Ready(index, styleUrl)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.value = MapUiState.Failed(offline = e is ApiError.Network)
            }
        }
    }
}
