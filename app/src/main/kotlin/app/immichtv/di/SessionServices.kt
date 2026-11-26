package app.immichtv.di

import app.immichtv.core.data.ImmichClient
import app.immichtv.core.data.ImmichRepository
import app.immichtv.core.data.ServerCapabilities
import app.immichtv.core.data.TimelineFilter
import app.immichtv.core.data.TimelineSource
import app.immichtv.core.media.MediaUrls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * State that lives exactly as long as one signed-in session: the shared main timeline (used by the
 * home rows, the Photos grid and the viewer) and the server's capabilities. Closed on sign-out.
 */
class SessionServices(val client: ImmichClient, registry: AssetSourceRegistry) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val repository: ImmichRepository get() = client.repository
    val media: MediaUrls get() = client.media

    val mainTimeline: TimelineSource = client.repository.timeline(
        key = MAIN_TIMELINE_KEY,
        filter = TimelineFilter(withStacked = true, withPartners = true),
        scope = scope,
    ).also { registry.put(it) }

    private val _capabilities = MutableStateFlow(ServerCapabilities())
    val capabilities: StateFlow<ServerCapabilities> = _capabilities.asStateFlow()

    init {
        scope.launch { mainTimeline.refresh() }
        scope.launch { runCatching { _capabilities.value = client.repository.capabilities() } }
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
