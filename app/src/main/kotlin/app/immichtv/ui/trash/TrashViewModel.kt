package app.immichtv.ui.trash

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.R
import app.immichtv.core.data.ImmichRepository
import app.immichtv.core.data.actions.ImmichActions
import app.immichtv.ui.viewer.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the trash tools need from the server; the repository and actions in the app, fakes in tests. */
interface TrashBackend {
    /** Days the server keeps trashed items before it deletes them for good. */
    suspend fun trashDays(): Int

    /** Puts everything in the trash back into the library; returns how many items that was. */
    suspend fun restoreAll(): Int

    suspend fun emptyTrash()
}

/** The trash backend of a signed-in session. */
class ServicesTrashBackend(private val repository: ImmichRepository, private val actions: ImmichActions) : TrashBackend {
    override suspend fun trashDays(): Int = repository.trashDays()

    override suspend fun restoreAll(): Int = actions.restoreAllFromTrash()

    override suspend fun emptyTrash() = actions.emptyTrash()
}

/** What the user asked the trash tools to do, pending their confirmation. */
enum class TrashRequest { RESTORE_ALL, EMPTY }

/**
 * The tools of the Trash screen: restore everything or empty the bin, each after a confirmation, and how long the server
 * keeps trashed items. The screen's lists are not known here; the caller says how to refresh them.
 *
 * @param onTrashChanged called after the trash changed (restored or emptied): reload the list of trashed items.
 * @param onRestored called after items went back to the library: reload what shows library photos (timeline, favorites,
 *   albums). Not called after emptying, which only removes what no other list shows.
 */
class TrashViewModel(
    private val backend: TrashBackend,
    private val onTrashChanged: () -> Unit,
    private val onRestored: () -> Unit,
) : ViewModel() {

    private val _trashDays = MutableStateFlow<Int?>(null)

    /** Days until trashed items are deleted for good; null until the server told (or when it did not). */
    val trashDays: StateFlow<Int?> = _trashDays.asStateFlow()

    private val _pending = MutableStateFlow<TrashRequest?>(null)

    /** The request waiting for the user's confirmation. */
    val pending: StateFlow<TrashRequest?> = _pending.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Short confirmations and errors to show as a toast. */
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    private var busy = false

    init {
        viewModelScope.launch {
            try {
                _trashDays.value = backend.trashDays()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Reading the trash retention failed", e)
            }
        }
    }

    fun ask(request: TrashRequest) {
        if (!busy) _pending.value = request
    }

    fun dismiss() {
        _pending.value = null
    }

    /** Does what was asked for. */
    fun confirm() {
        val request = _pending.value ?: return
        _pending.value = null
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                when (request) {
                    TrashRequest.RESTORE_ALL -> {
                        backend.restoreAll()
                        _messages.tryEmit(UiText(R.string.viewer_restored))
                        onRestored()
                    }
                    TrashRequest.EMPTY -> {
                        backend.emptyTrash()
                        _messages.tryEmit(UiText(R.string.viewer_deleted))
                    }
                }
                onTrashChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Trash request $request failed", e)
                val error = if (request == TrashRequest.RESTORE_ALL) R.string.immich_errors_unable_to_restore_assets else R.string.immich_errors_unable_to_empty_trash
                _messages.tryEmit(UiText(error))
            } finally {
                busy = false
            }
        }
    }

    private companion object {
        const val TAG = "TrashViewModel"
    }
}
