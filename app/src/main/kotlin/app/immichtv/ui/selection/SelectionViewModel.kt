package app.immichtv.ui.selection

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.R
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.AssetItem
import app.immichtv.core.data.AssetSource
import app.immichtv.core.data.TagItem
import app.immichtv.di.SessionServices
import app.immichtv.di.SessionServices.DataKind
import app.immichtv.ui.common.Load
import app.immichtv.ui.viewer.UiText
import app.immichtv.ui.viewer.ViewerContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The side panel shown over a grid while photos are picked. */
sealed interface SelectionPanel {
    data object None : SelectionPanel
    data object Actions : SelectionPanel
    data object AlbumPicker : SelectionPanel
    data object NewAlbum : SelectionPanel
    data object Tags : SelectionPanel
    data object NewTag : SelectionPanel
    data class Confirm(val action: BulkAction) : SelectionPanel
}

/**
 * Picks photos in a grid and applies actions to all of them at once. Like the viewer's actions, a change is shown
 * everywhere straight away (every cached list is patched) and the user is told when the server refused it.
 */
class SelectionViewModel(
    private val services: SessionServices,
    val context: ViewerContext,
    private val source: AssetSource,
) : ViewModel() {

    val selection = SelectionState()

    private val _panel = MutableStateFlow<SelectionPanel>(SelectionPanel.None)
    val panel: StateFlow<SelectionPanel> = _panel.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    private val actions get() = services.actions
    private val userId: String get() = services.client.session.userId

    /** False when the server has no trash: deleting then removes the photos for good. */
    val trashEnabled: Boolean get() = services.capabilities.value.trash

    fun showPanel(panel: SelectionPanel) {
        _panel.value = panel
    }

    fun closePanel() {
        _panel.value = SelectionPanel.None
    }

    // ---- Pickers ---------------------------------------------------------------------------

    private val _albums = MutableStateFlow<Load<List<AlbumItem>>>(Load.Loading)
    val albums: StateFlow<Load<List<AlbumItem>>> = _albums.asStateFlow()

    private val _tags = MutableStateFlow<Load<List<TagItem>>>(Load.Loading)
    val tags: StateFlow<Load<List<TagItem>>> = _tags.asStateFlow()

    fun loadAlbums() {
        _albums.value = Load.Loading
        viewModelScope.launch {
            _albums.value = loading("albums") {
                services.repository.albums()
                    .filter { it.canAddAssets(userId) && (context as? ViewerContext.Album)?.albumId != it.id }
                    .sortedByDescending { it.endDate ?: it.startDate }
            }
        }
    }

    fun loadTags() {
        _tags.value = Load.Loading
        viewModelScope.launch {
            _tags.value = loading("tags") { services.repository.tags().sortedBy { it.value.lowercase() } }
        }
    }

    private suspend fun <T> loading(what: String, block: suspend () -> T): Load<T> = try {
        Load.Loaded(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Loading $what failed", e)
        Load.Failed
    }

    // ---- Actions ---------------------------------------------------------------------------

    /** Runs [action] on the picked photos. Panels that need more input (album, tag) open instead. */
    fun perform(action: BulkAction) {
        val items = selection.items()
        if (items.isEmpty()) return
        when (action) {
            BulkAction.ADD_TO_ALBUM -> {
                loadAlbums()
                showPanel(SelectionPanel.AlbumPicker)
            }
            BulkAction.ADD_TAG -> {
                loadTags()
                showPanel(SelectionPanel.Tags)
            }
            BulkAction.TRASH, BulkAction.DELETE_PERMANENTLY -> showPanel(SelectionPanel.Confirm(action))
            BulkAction.SELECT_ALL_LOADED -> {
                closePanel()
                val snapshot = source.snapshot.value
                selection.selectAll((0 until snapshot.total).mapNotNull(snapshot::itemAt))
            }
            BulkAction.CLEAR -> {
                closePanel()
                selection.clear()
            }
            BulkAction.FAVORITE -> setFavorite(items, true)
            BulkAction.UNFAVORITE -> setFavorite(items, false)
            BulkAction.ARCHIVE -> setArchived(items, true)
            BulkAction.UNARCHIVE -> setArchived(items, false)
            BulkAction.MOVE_TO_LOCKED -> setLocked(items, true)
            BulkAction.REMOVE_FROM_LOCKED -> setLocked(items, false)
            BulkAction.REMOVE_FROM_ALBUM -> removeFromAlbum(items)
            BulkAction.STACK -> stack(items)
            BulkAction.RESTORE -> restore(items)
        }
    }

    /** Called when the user confirmed a destructive action. */
    fun confirm(action: BulkAction) {
        val items = selection.items()
        when (action) {
            BulkAction.TRASH -> trash(items)
            BulkAction.DELETE_PERMANENTLY -> deletePermanently(items)
            else -> closePanel()
        }
    }

    fun addToAlbum(album: AlbumItem) {
        val items = selection.items()
        finish()
        run(error = UiText(R.string.action_failed)) {
            val result = actions.addToAlbum(album.id, items.map { it.id })
            say(
                when {
                    result.succeeded > 0 -> UiText(R.string.immich_add_to_album_bottom_sheet_added, album.name)
                    else -> UiText(R.string.immich_add_to_album_bottom_sheet_already_exists, album.name)
                },
            )
            services.notifyChanged(DataKind.ALBUMS)
        }
    }

    fun addToNewAlbum(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val items = selection.items()
        finish()
        run(error = UiText(R.string.immich_errors_failed_to_create_album)) {
            val album = actions.createAlbum(clean, assetIds = items.map { it.id })
            say(UiText(R.string.immich_add_to_album_bottom_sheet_added, album.name))
            services.notifyChanged(DataKind.ALBUMS)
        }
    }

    fun tag(tag: TagItem) {
        val items = selection.items()
        finish()
        run(error = UiText(R.string.action_failed)) {
            actions.tagAssets(tag.id, items.map { it.id })
            say(UiText(R.string.selection_tagged, tag.value))
        }
    }

    fun addToNewTag(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val items = selection.items()
        finish()
        run(error = UiText(R.string.action_failed)) {
            val tag = actions.createTag(clean)
            actions.tagAssets(tag.id, items.map { it.id })
            say(UiText(R.string.selection_tagged, tag.value))
        }
    }

    private fun setFavorite(items: List<AssetItem>, favorite: Boolean) = onOwned(items) { owned ->
        val ids = owned.map { it.id }.toSet()
        services.patchAssets(ids) { it.copy(isFavorite = favorite) }
        run(
            error = UiText(R.string.immich_errors_unable_to_change_favorite),
            rollback = { owned.forEach { original -> services.patchAssets(setOf(original.id)) { it.copy(isFavorite = original.isFavorite) } } },
        ) {
            actions.setFavorite(ids.toList(), favorite)
            say(UiText(if (favorite) R.string.immich_added_to_favorites else R.string.immich_removed_from_favorites))
            if (!favorite && context == ViewerContext.Favorites) source.remove(ids)
            services.notifyChanged(DataKind.FAVORITES)
        }
    }

    private fun setArchived(items: List<AssetItem>, archived: Boolean) = onOwned(items) { owned ->
        val ids = owned.map { it.id }.toSet()
        run(error = UiText(R.string.action_failed)) {
            actions.setArchived(ids.toList(), archived)
            say(UiText(if (archived) R.string.immich_added_to_archive else R.string.immich_removed_from_archive))
            services.removeAssets(ids)
            if (!archived) services.refreshTimeline()
        }
    }

    private fun setLocked(items: List<AssetItem>, locked: Boolean) = onOwned(items) { owned ->
        val ids = owned.map { it.id }.toSet()
        run(error = UiText(R.string.action_failed)) {
            actions.setLockedFolder(ids.toList(), locked)
            say(UiText(if (locked) R.string.viewer_moved_to_locked else R.string.viewer_removed_from_locked))
            services.removeAssets(ids)
            if (!locked) services.refreshTimeline()
            services.notifyChanged(DataKind.FAVORITES)
            services.notifyChanged(DataKind.ALBUMS)
        }
    }

    private fun trash(items: List<AssetItem>) = onOwned(items) { owned ->
        val ids = owned.map { it.id }.toSet()
        val toTrash = trashEnabled
        run(error = UiText(R.string.immich_errors_unable_to_trash_asset)) {
            actions.trash(ids.toList())
            say(UiText(if (toTrash) R.string.immich_moved_to_trash else R.string.viewer_deleted))
            services.removeAssets(ids)
            services.notifyChanged(DataKind.FAVORITES)
            services.notifyChanged(DataKind.ALBUMS)
        }
    }

    private fun deletePermanently(items: List<AssetItem>) = onOwned(items) { owned ->
        val ids = owned.map { it.id }.toSet()
        run(error = UiText(R.string.immich_errors_unable_to_delete_asset)) {
            actions.deletePermanently(ids.toList())
            say(UiText(R.string.viewer_deleted))
            services.removeAssets(ids)
        }
    }

    private fun restore(items: List<AssetItem>) = onOwned(items) { owned ->
        val ids = owned.map { it.id }.toSet()
        run(error = UiText(R.string.immich_errors_unable_to_restore_assets)) {
            actions.restoreFromTrash(ids.toList())
            say(UiText(R.string.viewer_restored))
            services.removeAssets(ids)
            services.refreshTimeline()
        }
    }

    private fun removeFromAlbum(items: List<AssetItem>) {
        val albumId = (context as? ViewerContext.Album)?.albumId ?: return
        val ids = items.map { it.id }.toSet()
        finish()
        run(error = UiText(R.string.action_failed)) {
            actions.removeFromAlbum(albumId, ids.toList())
            say(UiText(R.string.viewer_removed_from_album))
            source.remove(ids)
            services.notifyChanged(DataKind.ALBUMS)
        }
    }

    private fun stack(items: List<AssetItem>) = onOwned(items) { owned ->
        if (owned.size < 2) {
            say(UiText(R.string.selection_stack_needs_two))
            return@onOwned
        }
        run(error = UiText(R.string.action_failed)) {
            actions.createStack(owned.map { it.id })
            say(UiText(R.string.selection_stacked))
            services.refreshTimeline()
        }
    }

    /** Applies [block] to the photos the user may change; tells them when photos of partners were left out. */
    private fun onOwned(items: List<AssetItem>, block: (List<AssetItem>) -> Unit) {
        val (owned, others) = splitOwned(items, userId)
        finish()
        if (owned.isEmpty()) {
            say(UiText(R.string.selection_not_yours))
            return
        }
        if (others.isNotEmpty()) say(UiText(R.string.selection_skipped_partners, others.size))
        block(owned)
    }

    /** Closes the panel and leaves selection mode. */
    private fun finish() {
        closePanel()
        selection.clear()
    }

    private fun say(text: UiText) {
        _messages.tryEmit(text)
    }

    private fun run(error: UiText, rollback: () -> Unit = {}, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Bulk action failed", e)
                rollback()
                say(error)
            }
        }
    }

    private companion object {
        const val TAG = "SelectionViewModel"
    }
}
