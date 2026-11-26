package app.immichtv.ui.albums

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.core.data.AlbumItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The panel an album's detail screen shows over its photos. */
enum class AlbumDetailPanel { NONE, OPTIONS, COMMENTS }

/**
 * What an album's detail screen needs besides its photos: the album itself (name, who owns it, whether comments are
 * on) and which panel is open. The screen offers "Options" once [album] is loaded and "Comments" when it [hasActivity].
 */
class AlbumDetailViewModel(private val albumId: String, private val gateway: AlbumGateway) : ViewModel() {
    private val _album = MutableStateFlow<AlbumItem?>(null)

    /** Null until the album has been read from the server. */
    val album: StateFlow<AlbumItem?> = _album.asStateFlow()

    private val _panel = MutableStateFlow(AlbumDetailPanel.NONE)
    val panel: StateFlow<AlbumDetailPanel> = _panel.asStateFlow()

    init {
        reload()
    }

    /** Reads the album from the server (again). */
    fun reload() {
        viewModelScope.launch {
            try {
                _album.value = gateway.album(albumId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading album $albumId failed", e)
            }
        }
    }

    fun open(panel: AlbumDetailPanel) {
        _panel.value = panel
    }

    fun closePanel() {
        _panel.value = AlbumDetailPanel.NONE
    }

    /** The options panel changed the album (renamed, shared, ...). */
    fun onAlbumChanged(album: AlbumItem) {
        _album.value = album
    }

    private companion object {
        const val TAG = "AlbumDetailViewModel"
    }
}

/** Whether comments and likes work on this album: it is shared and its owner switched them on. */
val AlbumItem.hasActivity: Boolean get() = shared && isActivityEnabled
