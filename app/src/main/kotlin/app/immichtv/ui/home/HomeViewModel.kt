package app.immichtv.ui.home

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.BuildConfig
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.AssetItem
import app.immichtv.core.data.MemoryItem
import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.PlaceItem
import app.immichtv.di.SessionServices
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Loads the rows of the home screen independently, so each one appears as soon as its data arrives. */
class HomeViewModel(private val services: SessionServices) : ViewModel() {

    @Immutable
    data class State(
        val memories: List<MemoryItem> = emptyList(),
        val albums: List<AlbumItem> = emptyList(),
        val people: List<PersonItem> = emptyList(),
        val places: List<PlaceItem> = emptyList(),
        val favorites: List<AssetItem> = emptyList(),
    )

    /** Which card had focus when the user last left the screen, so it can be refocused on return. */
    class FocusMemory {
        var rowId: String? = null
        var key: String? = null
    }

    val focusMemory = FocusMemory()

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        load()
        viewModelScope.launch {
            services.changes.collect { kind ->
                when (kind) {
                    SessionServices.DataKind.FAVORITES -> loadFavorites()
                    SessionServices.DataKind.ALBUMS -> loadAlbums()
                    SessionServices.DataKind.PEOPLE -> loadPeople()
                    SessionServices.DataKind.MEMORIES -> loadMemories()
                }
            }
        }
    }

    fun load() {
        loadMemories()
        loadAlbums()
        loadPeople()
        loadPlaces()
        loadFavorites()
    }

    /** Records that a memory was played so it is not offered as new again; failures are not worth telling the user about. */
    fun markMemorySeen(id: String) {
        // The view-only build never writes, not even this marker.
        if (!BuildConfig.MANAGE_ENABLED) return
        viewModelScope.launch { runCatching { services.actions.markMemorySeen(id) } }
    }

    private fun loadMemories() {
        viewModelScope.launch {
            runCatching { services.repository.memories() }.onSuccess { list -> _state.update { it.copy(memories = list) } }
        }
    }

    private fun loadAlbums() {
        viewModelScope.launch {
            runCatching { services.repository.albums() }.onSuccess { list ->
                _state.update { it.copy(albums = list.sortedByDescending { a -> a.endDate ?: a.startDate }) }
            }
        }
    }

    private fun loadPeople() {
        viewModelScope.launch {
            runCatching { services.repository.people().people }.onSuccess { list ->
                // Named people first; the server already orders by number of photos.
                val (named, unnamed) = list.partition { it.name.isNotBlank() }
                _state.update { it.copy(people = (named + unnamed).take(MAX_PEOPLE)) }
            }
        }
    }

    private fun loadPlaces() {
        viewModelScope.launch {
            runCatching { services.repository.places() }.onSuccess { list -> _state.update { it.copy(places = list.take(MAX_PLACES)) } }
        }
    }

    private fun loadFavorites() {
        viewModelScope.launch {
            runCatching { services.repository.favorites(ROW_ITEMS) }.onSuccess { list -> _state.update { it.copy(favorites = list) } }
        }
    }

    companion object {
        const val ROW_ITEMS = 30
        private const val MAX_PEOPLE = 40
        private const val MAX_PLACES = 40
    }
}
