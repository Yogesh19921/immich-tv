package app.immichtv.core.data

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One page of a sequential result list (search results, a folder, ...). */
data class AssetPage(val items: List<AssetItem>, val hasNext: Boolean)

/**
 * An [AssetSource] that grows page by page. Immich's search endpoints report only the size of the
 * page they return, so the total is unknown and the list simply extends as the user scrolls near
 * its end ([prefetchDistance] items before it).
 */
class PagedAssetSource(
    override val key: String,
    private val scope: CoroutineScope,
    private val prefetchDistance: Int = 24,
    private val fetch: suspend (page: Int) -> AssetPage,
) : AssetSource {

    class State(
        val items: List<AssetItem>,
        val hasNext: Boolean,
        override val loading: Boolean,
        override val error: String?,
    ) : AssetListSnapshot {
        override val total: Int get() = items.size
        override val hasMore: Boolean get() = hasNext
        override fun itemAt(index: Int): AssetItem? = items.getOrNull(index)
    }

    private val state = MutableStateFlow(State(emptyList(), hasNext = true, loading = true, error = null))
    override val snapshot: StateFlow<AssetListSnapshot> get() = stateFlow
    private val stateFlow: StateFlow<State> = state.asStateFlow()

    private val lock = Any()
    private var nextPage = 1
    private var loadingPage = false
    private var generation = 0

    override suspend fun refresh() {
        val gen = synchronized(lock) {
            nextPage = 1
            loadingPage = false
            ++generation
        }
        state.value = State(emptyList(), hasNext = true, loading = true, error = null)
        loadNext(gen)
    }

    override fun ensure(from: Int, to: Int) {
        val s = state.value
        if (!s.hasNext || s.error != null) return
        if (to < s.items.size - prefetchDistance) return
        val gen = synchronized(lock) { generation }
        scope.launch { loadNext(gen) }
    }

    /** Lets the user retry after an error (e.g. pressing Select on the error state). */
    suspend fun retry() {
        state.update { State(it.items, it.hasNext, loading = true, error = null) }
        val gen = synchronized(lock) { generation }
        loadNext(gen)
    }

    override fun patch(ids: Set<String>, transform: (AssetItem) -> AssetItem) {
        state.update { s -> State(s.items.map { if (it.id in ids) transform(it) else it }, s.hasNext, s.loading, s.error) }
    }

    override fun remove(ids: Set<String>) {
        state.update { s -> State(s.items.filterNot { it.id in ids }, s.hasNext, s.loading, s.error) }
    }

    private suspend fun loadNext(gen: Int) {
        val page = synchronized(lock) {
            if (loadingPage || gen != generation) return
            loadingPage = true
            nextPage
        }
        try {
            val result = fetch(page)
            synchronized(lock) {
                if (gen != generation) return
                nextPage = page + 1
                loadingPage = false
            }
            state.update { State(it.items + result.items, result.hasNext, loading = false, error = null) }
        } catch (e: CancellationException) {
            synchronized(lock) { loadingPage = false }
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Loading page $page of $key failed", e)
            synchronized(lock) { loadingPage = false }
            state.update { State(it.items, it.hasNext, loading = false, error = e.message ?: e.javaClass.simpleName) }
        }
    }

    private companion object {
        const val TAG = "PagedAssetSource"
    }
}
