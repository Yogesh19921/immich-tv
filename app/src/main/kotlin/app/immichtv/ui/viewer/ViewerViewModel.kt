package app.immichtv.ui.viewer

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.BuildConfig
import app.immichtv.R
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.AssetDetails
import app.immichtv.core.data.AssetItem
import app.immichtv.core.data.AssetSource
import app.immichtv.core.data.StaticAssetSource
import app.immichtv.core.data.TagItem
import app.immichtv.di.AssetSourceRegistry
import app.immichtv.di.SessionServices
import app.immichtv.di.SessionServices.DataKind
import app.immichtv.ui.albums.AlbumViewerOptions
import app.immichtv.ui.common.Load
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * State and actions of the full-screen viewer: which side panel is open, the details shown in the info
 * panel, and everything that changes the current photo (favorite, archive, trash, albums). Changes are applied
 * to every cached list straight away so grids stay in step, and rolled back if the server refuses.
 */
class ViewerViewModel(
    val sourceKey: String,
    val source: AssetSource,
    val services: SessionServices,
    private val registry: AssetSourceRegistry,
) : ViewModel() {

    val context: ViewerContext = ViewerContext.fromSourceKey(sourceKey)

    /** False when the server has no trash: deleting then removes the photo for good. */
    val trashEnabled: Boolean get() = services.capabilities.value.trash

    private val userId: String get() = services.client.session.userId
    private val actions get() = services.actions

    private val _panel = MutableStateFlow<ViewerPanel>(ViewerPanel.None)
    val panel: StateFlow<ViewerPanel> = _panel.asStateFlow()

    private val _albumOptions = MutableStateFlow(AlbumViewerOptions())

    /** What the album the photo is viewed in allows: comments and a new cover. Nothing outside an album. */
    val albumOptions: StateFlow<AlbumViewerOptions> = _albumOptions.asStateFlow()

    init {
        // Only the album owner's extras (comments, new cover) need the album; the view-only build offers neither.
        (context as? ViewerContext.Album)?.takeIf { BuildConfig.MANAGE_ENABLED }?.let { album ->
            viewModelScope.launch {
                try {
                    _albumOptions.value = AlbumViewerOptions.of(services.repository.album(album.albumId), userId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Loading album ${album.albumId} failed", e)
                }
            }
        }
    }

    /** Makes the photo the cover of the album it is viewed in (album owners only). */
    fun setAlbumCover(item: AssetItem) {
        val albumId = (context as? ViewerContext.Album)?.albumId ?: return
        closePanel()
        perform(error = UiText(R.string.action_failed)) {
            actions.setAlbumCover(albumId, item.id)
            say(UiText(R.string.immich_set_as_album_cover))
            services.notifyChanged(DataKind.ALBUMS)
        }
    }

    fun showPanel(panel: ViewerPanel) {
        _panel.value = panel
    }

    fun closePanel() {
        _panel.value = ViewerPanel.None
    }

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Short confirmations and errors to show as a toast. */
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    // ---- Info panel ------------------------------------------------------------------------

    /** Everything the info panel shows for one photo. */
    data class InfoState(val details: AssetDetails, val albums: List<AlbumItem>)

    private val _info = MutableStateFlow<Load<InfoState>>(Load.Loading)
    val info: StateFlow<Load<InfoState>> = _info.asStateFlow()
    private var infoJob: Job? = null

    fun loadInfo(assetId: String) {
        infoJob?.cancel()
        _info.value = Load.Loading
        infoJob = viewModelScope.launch {
            _info.value = try {
                coroutineScope {
                    val details = async { services.repository.details(assetId) }
                    val albums = async { runCatching { actions.albumsContaining(assetId) }.getOrDefault(emptyList()) }
                    Load.Loaded(InfoState(details.await(), albums.await()))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading details of $assetId failed", e)
                Load.Failed
            }
        }
    }

    // ---- Album picker ----------------------------------------------------------------------

    private val _albums = MutableStateFlow<Load<List<AlbumItem>>>(Load.Loading)

    /** Albums the user may add photos to, newest first. */
    val albums: StateFlow<Load<List<AlbumItem>>> = _albums.asStateFlow()

    fun loadAlbums() {
        _albums.value = Load.Loading
        viewModelScope.launch {
            _albums.value = try {
                val usable = services.repository.albums()
                    .filter { it.canAddAssets(userId) && (context as? ViewerContext.Album)?.albumId != it.id }
                    .sortedByDescending { it.endDate ?: it.startDate }
                Load.Loaded(usable)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading albums failed", e)
                Load.Failed
            }
        }
    }

    // ---- Actions on the current photo ------------------------------------------------------

    fun toggleFavorite(item: AssetItem) {
        val favorite = !item.isFavorite
        val ids = setOf(item.id)
        closePanel()
        services.patchAssets(ids) { it.copy(isFavorite = favorite) }
        perform(
            error = UiText(R.string.immich_errors_unable_to_change_favorite),
            rollback = { services.patchAssets(ids) { it.copy(isFavorite = !favorite) } },
        ) {
            actions.setFavorite(listOf(item.id), favorite)
            say(UiText(if (favorite) R.string.immich_added_to_favorites else R.string.immich_removed_from_favorites))
            if (!favorite && context == ViewerContext.Favorites) source.remove(ids)
            services.notifyChanged(DataKind.FAVORITES)
        }
    }

    fun setArchived(item: AssetItem, archived: Boolean) {
        val ids = setOf(item.id)
        closePanel()
        perform(error = UiText(R.string.action_failed)) {
            actions.setArchived(listOf(item.id), archived)
            say(UiText(if (archived) R.string.immich_added_to_archive else R.string.immich_removed_from_archive))
            services.removeAssets(ids)
            // An unarchived photo now belongs in the main timeline, which does not know about it yet.
            if (!archived) services.refreshTimeline()
        }
    }

    /** Moves the photo to the trash (or deletes it for good when the server has no trash). */
    fun trash(item: AssetItem) {
        val ids = setOf(item.id)
        val toTrash = trashEnabled
        closePanel()
        perform(error = UiText(R.string.immich_errors_unable_to_trash_asset)) {
            actions.trash(listOf(item.id))
            say(UiText(if (toTrash) R.string.immich_moved_to_trash else R.string.viewer_deleted))
            services.removeAssets(ids)
            services.notifyChanged(DataKind.FAVORITES)
        }
    }

    fun restore(item: AssetItem) {
        val ids = setOf(item.id)
        closePanel()
        perform(error = UiText(R.string.immich_errors_unable_to_restore_assets)) {
            actions.restoreFromTrash(listOf(item.id))
            say(UiText(R.string.viewer_restored))
            services.removeAssets(ids)
            services.refreshTimeline()
        }
    }

    fun deletePermanently(item: AssetItem) {
        val ids = setOf(item.id)
        closePanel()
        perform(error = UiText(R.string.immich_errors_unable_to_delete_asset)) {
            actions.deletePermanently(listOf(item.id))
            say(UiText(R.string.viewer_deleted))
            services.removeAssets(ids)
        }
    }

    fun addToAlbum(item: AssetItem, album: AlbumItem) {
        closePanel()
        perform(error = UiText(R.string.action_failed)) {
            val result = actions.addToAlbum(album.id, listOf(item.id))
            val already = result.succeeded == 0 && result.duplicates > 0
            say(UiText(if (already) R.string.immich_add_to_album_bottom_sheet_already_exists else R.string.immich_add_to_album_bottom_sheet_added, album.name))
            services.notifyChanged(DataKind.ALBUMS)
        }
    }

    /** Creates an album named [name] containing the photo. */
    fun addToNewAlbum(item: AssetItem, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        closePanel()
        perform(error = UiText(R.string.immich_errors_failed_to_create_album)) {
            val album = actions.createAlbum(clean, assetIds = listOf(item.id))
            say(UiText(R.string.immich_add_to_album_bottom_sheet_added, album.name))
            services.notifyChanged(DataKind.ALBUMS)
        }
    }

    fun removeFromAlbum(item: AssetItem) {
        val albumId = (context as? ViewerContext.Album)?.albumId ?: return
        val ids = setOf(item.id)
        closePanel()
        perform(error = UiText(R.string.action_failed)) {
            actions.removeFromAlbum(albumId, listOf(item.id))
            say(UiText(R.string.viewer_removed_from_album))
            // The photo is still in the library: only this album's list loses it.
            source.remove(ids)
            services.notifyChanged(DataKind.ALBUMS)
        }
    }

    private fun say(text: UiText) {
        _messages.tryEmit(text)
    }

    // ---- Tags ------------------------------------------------------------------------------

    private val _tags = MutableStateFlow<Load<List<TagItem>>>(Load.Loading)

    /** Every tag of the library, for the tag picker. */
    val tags: StateFlow<Load<List<TagItem>>> = _tags.asStateFlow()

    fun loadTags() {
        _tags.value = Load.Loading
        viewModelScope.launch {
            _tags.value = try {
                Load.Loaded(services.repository.tags().sortedBy { it.value.lowercase() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading tags failed", e)
                Load.Failed
            }
        }
    }

    /** Adds the tag to the photo, or removes it when [tagged] says it is on it already. */
    fun toggleTag(item: AssetItem, tag: TagItem, tagged: Boolean) {
        perform(error = UiText(R.string.action_failed)) {
            if (tagged) actions.untagAssets(tag.id, listOf(item.id)) else actions.tagAssets(tag.id, listOf(item.id))
            loadInfo(item.id)
        }
    }

    /** Creates a tag called [name] and puts it on the photo. */
    fun addNewTag(item: AssetItem, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        showPanel(ViewerPanel.Tags)
        perform(error = UiText(R.string.action_failed)) {
            val tag = actions.createTag(clean)
            actions.tagAssets(tag.id, listOf(item.id))
            loadTags()
            loadInfo(item.id)
        }
    }

    // ---- Description, locked folder, stacks -------------------------------------------------

    fun saveDescription(item: AssetItem, text: String) {
        closePanel()
        perform(error = UiText(R.string.action_failed)) {
            actions.setDescription(item.id, text.trim())
            say(UiText(R.string.viewer_description_saved))
            loadInfo(item.id)
        }
    }

    /** Moves the photo into the locked folder (it leaves the library's lists and every album). */
    fun moveToLockedFolder(item: AssetItem) {
        closePanel()
        perform(error = UiText(R.string.action_failed)) {
            actions.setLockedFolder(listOf(item.id), true)
            say(UiText(R.string.viewer_moved_to_locked))
            services.removeAssets(setOf(item.id))
            services.notifyChanged(DataKind.FAVORITES)
            services.notifyChanged(DataKind.ALBUMS)
        }
    }

    /** Takes the photo out of the locked folder; the server needs the folder to be unlocked for this. */
    fun removeFromLockedFolder(item: AssetItem) {
        closePanel()
        perform(error = UiText(R.string.action_failed)) {
            actions.setLockedFolder(listOf(item.id), false)
            say(UiText(R.string.viewer_removed_from_locked))
            source.remove(setOf(item.id))
            services.refreshTimeline()
        }
    }

    /** Loads the photos of the stack [item] belongs to and hands over the key of a list that shows them. */
    fun viewStack(item: AssetItem, onReady: (sourceKey: String) -> Unit) {
        val stackId = item.stackId ?: return
        closePanel()
        perform(error = UiText(R.string.action_failed)) {
            val assets = services.repository.stackAssets(stackId)
            val key = "stack:$stackId"
            registry.put(StaticAssetSource(key, assets))
            onReady(key)
        }
    }

    fun unstack(item: AssetItem) {
        val stackId = item.stackId ?: return
        closePanel()
        perform(error = UiText(R.string.action_failed)) {
            actions.unstack(stackId)
            say(UiText(R.string.viewer_unstacked))
            services.refreshTimeline()
        }
    }

    private fun perform(error: UiText, rollback: () -> Unit = {}, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Viewer action failed", e)
                rollback()
                say(error)
            }
        }
    }

    private companion object {
        const val TAG = "ViewerViewModel"
    }
}
