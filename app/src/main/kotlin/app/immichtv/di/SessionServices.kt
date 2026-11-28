package app.immichtv.di

import app.immichtv.core.data.AssetItem
import app.immichtv.core.data.ImmichClient
import app.immichtv.core.data.ImmichRepository
import app.immichtv.core.data.ServerCapabilities
import app.immichtv.core.data.TimelineFilter
import app.immichtv.core.data.TimelineSource
import app.immichtv.core.data.actions.ImmichActions
import app.immichtv.core.media.MediaUrls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * State that lives exactly as long as one signed-in session: the shared main timeline (used by the
 * home rows, the Photos grid and the viewer) and the server's capabilities. Closed on sign-out.
 */
class SessionServices(
    val client: ImmichClient,
    private val registry: AssetSourceRegistry,
    /** Whether the main timeline includes the photos partners share (the Settings switch); changes apply at once. */
    private val showPartnerPhotos: StateFlow<Boolean> = MutableStateFlow(true),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val repository: ImmichRepository get() = client.repository
    val actions: ImmichActions get() = client.actions
    val media: MediaUrls get() = client.media

    val mainTimeline: TimelineSource = client.repository.timeline(
        key = MAIN_TIMELINE_KEY,
        filter = TimelineFilter.library(withPartners = showPartnerPhotos.value),
        scope = scope,
    ).also { registry.put(it) }

    private val _capabilities = MutableStateFlow(ServerCapabilities())
    val capabilities: StateFlow<ServerCapabilities> = _capabilities.asStateFlow()

    /** What kind of server data a screen changed, so other screens can refresh just that part. */
    enum class DataKind { FAVORITES, ALBUMS, PEOPLE, MEMORIES }

    private val _changes = MutableSharedFlow<DataKind>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Emits whenever the app changed server data that other screens may be showing (e.g. the home rows). */
    val changes: SharedFlow<DataKind> = _changes.asSharedFlow()

    fun notifyChanged(kind: DataKind) {
        _changes.tryEmit(kind)
    }

    /** Applies a local edit (a favorite toggled, ...) to every cached list so all screens agree at once. */
    fun patchAssets(ids: Set<String>, transform: (AssetItem) -> AssetItem) {
        registry.all().forEach { it.patch(ids, transform) }
    }

    /** Drops assets (trashed, archived, ...) from every cached list. */
    fun removeAssets(ids: Set<String>) {
        registry.all().forEach { it.remove(ids) }
    }

    init {
        scope.launch { mainTimeline.refresh() }
        scope.launch { runCatching { _capabilities.value = client.repository.capabilities() } }
        // The switch in Settings: the timeline reloads when it changes (and does nothing for the value it started with).
        scope.launch { showPartnerPhotos.collect { mainTimeline.setWithPartners(it) } }
    }

    fun refreshTimeline() {
        scope.launch { mainTimeline.refresh() }
    }

    private var cachedFolderPaths: List<String>? = null

    /** Every folder path of the library (can be tens of thousands); loaded once per session. */
    suspend fun folderPaths(): List<String> =
        cachedFolderPaths ?: client.repository.folderPaths().also { cachedFolderPaths = it }

    fun close() {
        scope.cancel()
    }

    companion object {
        const val MAIN_TIMELINE_KEY = "timeline:all"
    }
}
