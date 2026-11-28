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
    /** Order by upload time ("recently added") instead of capture time. */
    val orderByAdded: Boolean = false,
    /** Only assets taken inside this area: `west,south,east,north` in WGS84 degrees (see `GeoBounds.toBboxParam`). */
    val bbox: String? = null,
) {
    enum class Visibility { TIMELINE, ARCHIVE, HIDDEN, LOCKED }

    /** This filter, with the photos partners share left out unless [allowed] (a filter that never asked for them is unchanged). */
    fun allowingPartners(allowed: Boolean): TimelineFilter = if (allowed || withPartners != true) this else copy(withPartners = false)

    /**
     * The filters behind the app's photo lists. Every grid and the slideshow build theirs from here, so the
     * same position means the same photo in both.
     */
    companion object {
        /** The Photos tab: the timeline with stacks collapsed, optionally including partners' photos. */
        fun library(withPartners: Boolean = true) = TimelineFilter(withStacked = true, withPartners = withPartners)

        /** An album's photos; pass the album's own order (see `AlbumItem.order`) to list them the way it is set up. */
        fun album(id: String, newestFirst: Boolean = true) =
            TimelineFilter(albumId = id, visibility = null, withStacked = true, newestFirst = newestFirst)

        fun person(id: String) = TimelineFilter(personId = id, withStacked = true)

        fun tag(id: String) = TimelineFilter(tagId = id, visibility = null, withStacked = true)

        fun favorites() = TimelineFilter(isFavorite = true, visibility = null, withStacked = true)

        fun recentlyAdded() = TimelineFilter(orderByAdded = true, withStacked = true)

        fun archive() = TimelineFilter(visibility = Visibility.ARCHIVE)

        fun trash() = TimelineFilter(isTrashed = true, visibility = null)

        fun locked() = TimelineFilter(visibility = Visibility.LOCKED)

        /** The photos inside a map area; [bbox] is `west,south,east,north`. */
        fun area(bbox: String) = TimelineFilter(bbox = bbox, withStacked = true, withPartners = true)
    }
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

    /** This state with [transform] applied to the loaded assets whose id is in [ids]. */
    internal fun patched(ids: Set<String>, transform: (AssetItem) -> AssetItem): TimelineState {
        var changed = false
        val newLoaded = loaded.map { list ->
            if (list == null || list.none { it.id in ids }) {
                list
            } else {
                changed = true
                list.map { if (it.id in ids) transform(it) else it }
            }
        }
        return if (changed) TimelineState(buckets, newLoaded, starts, total, loading, error) else this
    }

    /** This state without the loaded assets in [ids]; months left empty disappear and offsets are recomputed. */
    internal fun without(ids: Set<String>): TimelineState {
        var changed = false
        val newBuckets = ArrayList<TimelineBucket>(buckets.size)
        val newLoaded = ArrayList<List<AssetItem>?>(buckets.size)
        buckets.forEachIndexed { i, bucket ->
            val list = loaded[i]
            if (list == null || list.none { it.id in ids }) {
                newBuckets += bucket
                newLoaded += list
                return@forEachIndexed
            }
            changed = true
            val kept = list.filterNot { it.id in ids }
            if (kept.isNotEmpty()) {
                newBuckets += bucket.copy(count = kept.size)
                newLoaded += kept
            }
        }
        return if (changed) create(newBuckets, newLoaded, loading, error) else this
    }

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
    initialFilter: TimelineFilter,
    private val scope: CoroutineScope,
    private val maxLoadedBuckets: Int = 80,
    concurrency: Int = 3,
    private val retryDelayMs: Long = 3_000,
    private val clock: () -> Long = System::currentTimeMillis,
) : AssetSource {

    @Volatile
    private var filter: TimelineFilter = initialFilter

    /** False when the photos are listed oldest first (an album's own order). */
    val newestFirst: Boolean get() = filter.newestFirst

    /** Lists the photos oldest first instead of newest first (an album's own order) and reloads if that changes anything. */
    suspend fun setNewestFirst(newestFirst: Boolean) {
        if (filter.newestFirst == newestFirst) return
        filter = filter.copy(newestFirst = newestFirst)
        refresh()
    }

    /** Includes (or leaves out) the photos partners share with the user and reloads if that changes anything. */
    suspend fun setWithPartners(withPartners: Boolean) {
        if (filter.withPartners == withPartners) return
        filter = filter.copy(withPartners = withPartners)
        refresh()
    }

    private val state = MutableStateFlow(TimelineState.EMPTY)
    override val snapshot: StateFlow<AssetListSnapshot> get() = stateFlow
    private val stateFlow: StateFlow<TimelineState> = state.asStateFlow()

    /** Typed access for UI that needs the buckets (month chips, date labels). */
    val timeline: StateFlow<TimelineState> get() = stateFlow

    private val gate = Semaphore(concurrency)
    private val lock = Any()

    // Keyed by bucket id rather than position: removing assets can drop empty months and shift positions.
    private val inFlight = HashSet<String>()
    private val failedAt = HashMap<String, Long>()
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

    override fun patch(ids: Set<String>, transform: (AssetItem) -> AssetItem) {
        state.update { it.patched(ids, transform) }
    }

    override fun remove(ids: Set<String>) {
        state.update { it.without(ids) }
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
        val toLoad = ArrayList<String>()
        synchronized(lock) {
            gen = generation
            val now = clock()
            for (b in order) {
                val bucketKey = snap.buckets[b].key
                if (snap.isLoaded(b) || bucketKey in inFlight) continue
                val failed = failedAt[bucketKey]
                if (failed != null && now - failed < retryDelayMs) continue
                inFlight.add(bucketKey)
                toLoad.add(bucketKey)
            }
        }
        toLoad.forEach { bucketKey -> scope.launch { load(bucketKey, gen) } }
        evictFarBuckets(center = (first + last) / 2)
    }

    private suspend fun load(bucketKey: String, gen: Int) {
        try {
            val items = gate.withPermit { backend.bucket(filter, bucketKey) }
            synchronized(lock) {
                if (gen != generation) return
                inFlight.remove(bucketKey)
                failedAt.remove(bucketKey)
            }
            state.update { s ->
                val index = s.buckets.indexOfFirst { it.key == bucketKey }
                if (index >= 0) s.withLoaded(index, items) else s
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            synchronized(lock) { inFlight.remove(bucketKey) }
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Loading bucket $bucketKey failed", e)
            synchronized(lock) {
                inFlight.remove(bucketKey)
                failedAt[bucketKey] = clock()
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
