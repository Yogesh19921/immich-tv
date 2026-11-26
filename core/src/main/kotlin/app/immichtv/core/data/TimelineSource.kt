package app.immichtv.core.data

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.math.abs

/** One month of the timeline: [key] is the bucket id the server expects (e.g. `2025-04-01`). */
data class TimelineBucket(val key: String, val count: Int)

/** Which assets a timeline shows. Anything null is left to the server default. */
data class TimelineFilter(
    val albumId: String? = null,
    val personId: String? = null,
    val tagId: String? = null,
    val userId: String? = null,
    val isFavorite: Boolean? = null,
    val isTrashed: Boolean? = null,
    val visibility: Visibility? = Visibility.TIMELINE,
    val withPartners: Boolean? = null,
    val withStacked: Boolean? = null,
    val newestFirst: Boolean = true,
    /** Only assets taken inside this area: `west,south,east,north` in WGS84 degrees (see `GeoBounds.toBboxParam`). */
    val bbox: String? = null,
) {
    enum class Visibility { TIMELINE, ARCHIVE, HIDDEN, LOCKED }
}

/** The two calls a timeline needs; implemented over the Immich API (and by fakes in tests). */
interface TimelineBackend {
    suspend fun buckets(filter: TimelineFilter): List<TimelineBucket>
    suspend fun bucket(filter: TimelineFilter, bucketKey: String): List<AssetItem>
}

/**
 * Immutable timeline view: month [buckets] with their loaded assets (null = not loaded yet) laid out
 * back to back, so any global index maps to a bucket and an offset without loading everything.
 */
class TimelineState(
    val buckets: List<TimelineBucket>,
    private val loaded: List<List<AssetItem>?>,
    private val starts: IntArray,
    override val total: Int,
    override val loading: Boolean,
    override val error: String?,
) : AssetListSnapshot {

    val loadedBucketCount: Int get() = loaded.count { it != null }

    fun isLoaded(bucketIndex: Int): Boolean = loaded[bucketIndex] != null

    fun startOf(bucketIndex: Int): Int = starts[bucketIndex]

    /** Index of the bucket holding global [index] (binary search over the bucket start offsets). */
    fun bucketIndexOf(index: Int): Int {
        if (buckets.isEmpty()) return -1
        var lo = 0
        var hi = buckets.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (starts[mid] <= index) lo = mid else hi = mid - 1
        }
        return lo
    }

    override fun itemAt(index: Int): AssetItem? {
        if (index < 0 || index >= total) return null
        val b = bucketIndexOf(index)
        return loaded[b]?.getOrNull(index - starts[b])
    }

    fun bucketAt(index: Int): TimelineBucket? = bucketIndexOf(index).takeIf { it >= 0 }?.let { buckets[it] }

    internal fun withLoaded(bucketIndex: Int, items: List<AssetItem>): TimelineState {
        val newLoaded = loaded.toMutableList().also { it[bucketIndex] = items }
        if (items.size == buckets[bucketIndex].count) {
            return TimelineState(buckets, newLoaded, starts, total, loading, error)
        }
        // The server returned a different number of assets than announced: re-lay-out the offsets.
        val newBuckets = buckets.toMutableList().also { it[bucketIndex] = it[bucketIndex].copy(count = items.size) }
        return create(newBuckets, newLoaded, loading, error)
    }

    internal fun withoutLoaded(bucketIndexes: Collection<Int>): TimelineState {
        val newLoaded = loaded.toMutableList().also { list -> bucketIndexes.forEach { list[it] = null } }
        return TimelineState(buckets, newLoaded, starts, total, loading, error)
    }

    internal fun copyStatus(loading: Boolean = this.loading, error: String? = this.error) =
        TimelineState(buckets, loaded, starts, total, loading, error)

    companion object {
        val EMPTY = TimelineState(emptyList(), emptyList(), IntArray(0), 0, loading = true, error = null)

        fun create(
            buckets: List<TimelineBucket>,
            loaded: List<List<AssetItem>?>,
            loading: Boolean,
            error: String?,
        ): TimelineState {
            val starts = IntArray(buckets.size)
            var running = 0
            buckets.forEachIndexed { i, b ->
                starts[i] = running
                running += b.count
            }
            return TimelineState(buckets, loaded, starts, running, loading, error)
        }
    }
}

/**
 * A lazily loaded, bucket-based timeline: the month list (with counts) is fetched once so the grid
 * knows its exact size, and each month's assets are fetched on demand around the visible range.
 * Far-away months are evicted to bound memory.
 */
class TimelineSource(
    override val key: String,
    private val backend: TimelineBackend,
    private val filter: TimelineFilter,
    private val scope: CoroutineScope,
    private val maxLoadedBuckets: Int = 80,
    concurrency: Int = 3,
    private val retryDelayMs: Long = 3_000,
    private val clock: () -> Long = System::currentTimeMillis,
) : AssetSource {

    private val state = MutableStateFlow(TimelineState.EMPTY)
    override val snapshot: StateFlow<AssetListSnapshot> get() = stateFlow
    private val stateFlow: StateFlow<TimelineState> = state.asStateFlow()

    /** Typed access for UI that needs the buckets (month chips, date labels). */
    val timeline: StateFlow<TimelineState> get() = stateFlow

    private val gate = Semaphore(concurrency)
    private val lock = Any()
    private val inFlight = HashSet<Int>()
    private val failedAt = HashMap<Int, Long>()
    private var generation = 0

    override suspend fun refresh() {
        val gen = synchronized(lock) {
            inFlight.clear()
            failedAt.clear()
            ++generation
        }
        state.update { it.copyStatus(loading = true, error = null) }
        try {
            val buckets = backend.buckets(filter)
            if (gen != generation) return
            state.value = TimelineState.create(buckets, List(buckets.size) { null }, loading = false, error = null)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Loading the timeline failed", e)
            state.update { it.copyStatus(loading = false, error = e.message ?: e.javaClass.simpleName) }
        }
    }

    override fun ensure(from: Int, to: Int) {
        val snap = state.value
        if (snap.total == 0) return
        val first = snap.bucketIndexOf(from.coerceIn(0, snap.total - 1))
        val last = snap.bucketIndexOf(to.coerceIn(0, snap.total - 1))
        val lastIndex = snap.buckets.lastIndex
        // Visible buckets first, then one neighbour on each side.
        val order = (first..last) + listOfNotNull((first - 1).takeIf { it >= 0 }, (last + 1).takeIf { it <= lastIndex })
        val gen: Int
        val toLoad = ArrayList<Int>()
        synchronized(lock) {
            gen = generation
            val now = clock()
            for (b in order) {
                if (snap.isLoaded(b) || b in inFlight) continue
                val failed = failedAt[b]
                if (failed != null && now - failed < retryDelayMs) continue
                inFlight.add(b)
                toLoad.add(b)
            }
        }
        toLoad.forEach { b -> scope.launch { load(b, gen) } }
        evictFarBuckets(center = (first + last) / 2)
    }

    private suspend fun load(bucketIndex: Int, gen: Int) {
        try {
            val bucket = state.value.buckets.getOrNull(bucketIndex) ?: return
            val items = gate.withPermit { backend.bucket(filter, bucket.key) }
            synchronized(lock) {
                if (gen != generation) return
                inFlight.remove(bucketIndex)
                failedAt.remove(bucketIndex)
            }
            state.update { s -> if (bucketIndex < s.buckets.size) s.withLoaded(bucketIndex, items) else s }
        } catch (e: kotlinx.coroutines.CancellationException) {
            synchronized(lock) { inFlight.remove(bucketIndex) }
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Loading bucket $bucketIndex failed", e)
            synchronized(lock) {
                inFlight.remove(bucketIndex)
                failedAt[bucketIndex] = clock()
            }
        }
    }

    private fun evictFarBuckets(center: Int) {
        val snap = state.value
        if (snap.loadedBucketCount <= maxLoadedBuckets) return
        val loadedIndexes = snap.buckets.indices.filter { snap.isLoaded(it) }
        val evict = loadedIndexes.sortedByDescending { abs(it - center) }.take(loadedIndexes.size - maxLoadedBuckets)
        state.update { it.withoutLoaded(evict) }
    }

    private companion object {
        const val TAG = "TimelineSource"
    }
}
