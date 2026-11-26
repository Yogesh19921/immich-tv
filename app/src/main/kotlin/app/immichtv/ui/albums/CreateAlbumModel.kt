package app.immichtv.ui.albums

import android.util.Log
import app.immichtv.core.data.AlbumItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The state behind "Create album": the two text fields and the request. [create] asks the server for the album,
 * tells the other screens albums changed and hands the new album to [onCreated] (the caller opens it).
 */
class CreateAlbumModel(
    private val scope: CoroutineScope,
    private val gateway: AlbumGateway,
    private val onCreated: (AlbumItem) -> Unit,
) {
    data class State(
        val name: String = "",
        val description: String = "",
        /** True from the moment the album is requested; it stays true after success because the panel is closing. */
        val busy: Boolean = false,
        val failed: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun setName(text: String) = _state.update { it.copy(name = text, failed = false) }

    fun setDescription(text: String) = _state.update { it.copy(description = text, failed = false) }

    /** A blank name becomes [fallbackName]: typing on a remote is slow, and the album can be renamed later. */
    fun create(fallbackName: String) {
        val current = _state.value
        if (current.busy) return
        _state.update { it.copy(busy = true, failed = false) }
        scope.launch {
            try {
                val album = gateway.createAlbum(
                    name = current.name.trim().ifEmpty { fallbackName },
                    description = current.description.trim().ifEmpty { null },
                )
                gateway.notifyChanged()
                onCreated(album)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Creating the album failed", e)
                _state.update { it.copy(busy = false, failed = true) }
            }
        }
    }

    private companion object {
        const val TAG = "CreateAlbumModel"
    }
}
