package app.immichtv.ui.albums

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.core.data.AlbumItem
import app.immichtv.ui.common.Load
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The albums of the signed-in user for the Albums tab. It loads once, and loads again quietly (the list stays on screen,
 * so focus is not lost) whenever another screen reports a change to albums; [reload] is for the retry button.
 */
class AlbumsViewModel(private val gateway: AlbumGateway) : ViewModel() {
    private val _state = MutableStateFlow<Load<List<AlbumItem>>>(Load.Loading)

    /** Unsorted and unfiltered: see [AlbumListOptions]. */
    val state: StateFlow<Load<List<AlbumItem>>> = _state.asStateFlow()

    private var job: Job? = null

    init {
        load(withSpinner = true)
        viewModelScope.launch { gateway.albumChanges.collect { load(withSpinner = false) } }
    }

    /** Loads again behind the spinner. */
    fun reload() = load(withSpinner = true)

    private fun load(withSpinner: Boolean) {
        job?.cancel()
        if (withSpinner) _state.value = Load.Loading
        job = viewModelScope.launch {
            try {
                _state.value = Load.Loaded(gateway.albums())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading albums failed", e)
                // A quiet refresh that fails keeps what is on screen.
                if (_state.value !is Load.Loaded) _state.value = Load.Failed
            }
        }
    }

    private companion object {
        const val TAG = "AlbumsViewModel"
    }
}
