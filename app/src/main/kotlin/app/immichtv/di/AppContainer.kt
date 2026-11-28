package app.immichtv.di

import android.app.Application
import android.os.Build
import app.immichtv.BuildConfig
import app.immichtv.core.data.AssetSource
import app.immichtv.core.data.AuthRepository
import app.immichtv.core.data.ImmichClient
import app.immichtv.core.net.AuthInterceptor
import app.immichtv.core.net.HttpClientFactory
import app.immichtv.core.net.ServerDiscovery
import app.immichtv.core.session.Session
import app.immichtv.core.session.SessionStore
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

/**
 * Hand-rolled service locator (no DI framework: fewer classes to load and no annotation processing).
 * One instance lives in the [Application]; [client] is rebuilt whenever the user signs in or out.
 */
class AppContainer(private val app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val userAgent: String =
        "ImmichTV/${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE}; ${Build.MANUFACTURER} ${Build.MODEL})"

    val sessionStore = SessionStore(app)

    /** Shared by the API, the image loader and the video player. The view-only build refuses every write. */
    val okHttp: OkHttpClient = HttpClientFactory.create(
        AuthInterceptor(
            currentSession = { sessionStore.currentSession },
            userAgent = userAgent,
            onSessionExpired = { sessionStore.clear() },
        ),
        readOnly = !BuildConfig.MANAGE_ENABLED,
    )
    private val anonymousClient: OkHttpClient = HttpClientFactory.createAnonymous(userAgent)

    val auth = AuthRepository(sessionStore, ServerDiscovery(anonymousClient), anonymousClient, okHttp)

    private val _client = MutableStateFlow<ImmichClient?>(null)

    /** The client for the signed-in server, or null when signed out. */
    val client: StateFlow<ImmichClient?> = _client.asStateFlow()

    /** Hands the same loaded list from a grid to the full-screen viewer. */
    val sources = AssetSourceRegistry()

    private val _services = MutableStateFlow<SessionServices?>(null)

    /** Per-session state (main timeline, capabilities); null when signed out. */
    val services: StateFlow<SessionServices?> = _services.asStateFlow()

    val settings = AppSettings(app)

    private val imageLoaderLazy = lazy {
        ImageLoader.Builder(app)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { okHttp })) }
            // The Fire TV Stick 4K (1st gen) has a 192 MB Java heap; keep decoded bitmaps well below that.
            .memoryCache { MemoryCache.Builder().maxSizeBytes(MEMORY_CACHE_BYTES).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(app.cacheDir.resolve("images").toOkioPath())
                    .maxSizeBytes(DISK_CACHE_BYTES)
                    .build()
            }
            .build()
    }

    val imageLoader: ImageLoader by imageLoaderLazy

    init {
        // Created synchronously so the first frame already knows whether to show the login screen.
        sessionStore.currentSession?.let { startSession(it) }
        appScope.launch {
            sessionStore.session.collect { session ->
                val current = _client.value
                if (session == null) {
                    endSession()
                } else if (current?.session != session) {
                    endSession()
                    startSession(session)
                }
            }
        }
    }

    private fun startSession(session: Session) {
        val client = ImmichClient(session, okHttp)
        _client.value = client
        _services.value = SessionServices(client, sources, settings.showPartnerPhotos)
    }

    private fun endSession() {
        _services.value?.close()
        _services.value = null
        _client.value = null
        sources.clear()
        // The next person to sign in must not see this library's thumbnails.
        if (imageLoaderLazy.isInitialized()) {
            imageLoader.memoryCache?.clear()
            appScope.launch(Dispatchers.IO) { imageLoader.diskCache?.clear() }
        }
    }

    private companion object {
        const val MEMORY_CACHE_BYTES = 40L * 1024 * 1024
        const val DISK_CACHE_BYTES = 256L * 1024 * 1024
    }
}

/** A small LRU of live [AssetSource]s keyed by [AssetSource.key], plus the last grid/viewer position per source. */
class AssetSourceRegistry(private val capacity: Int = 12) {
    private val map = object : LinkedHashMap<String, AssetSource>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AssetSource>?): Boolean = size > capacity
    }
    private val lastIndex = HashMap<String, Int>()

    @Synchronized
    fun put(source: AssetSource) {
        map[source.key] = source
    }

    @Synchronized
    fun get(key: String): AssetSource? = map[key]

    /** The index last focused in the grid or shown in the viewer, so the grid can restore focus on return. */
    @Synchronized
    fun lastIndex(key: String): Int = lastIndex[key] ?: 0

    @Synchronized
    fun setLastIndex(key: String, index: Int) {
        lastIndex[key] = index
    }

    /** A snapshot of the live sources, e.g. to apply one change to all of them. */
    @Synchronized
    fun all(): List<AssetSource> = map.values.toList()

    @Synchronized
    fun clear() {
        map.clear()
        lastIndex.clear()
    }
}
