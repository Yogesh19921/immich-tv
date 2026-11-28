package app.immichtv.slideshow

import app.immichtv.core.data.AssetItem
import app.immichtv.core.data.ImmichClient
import app.immichtv.core.data.ImmichTimelineBackend
import app.immichtv.core.data.TimelineBackend
import app.immichtv.core.data.TimelineBucket
import app.immichtv.core.data.TimelineFilter
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlin.random.Random

/** The server calls a slideshow needs. Small on purpose so that tests can fake them. */
interface SlideshowBackend : TimelineBackend {
    suspend fun randomAssets(count: Int): List<AssetItem>
}

/**
 * [SlideshowBackend] over the signed-in server: timeline buckets for ordered sources, `search/random` for the rest.
 * Without [includePartners] (the Settings switch) the photos partners share are left out: the main timeline is asked
 * without them, and the random results are filtered by owner.
 */
class ImmichSlideshowBackend(private val client: ImmichClient, private val includePartners: Boolean = true) : SlideshowBackend {
    private val timeline = ImmichTimelineBackend(client.api)

    override suspend fun buckets(filter: TimelineFilter): List<TimelineBucket> = timeline.buckets(filter.allowingPartners(includePartners))

    override suspend fun bucket(filter: TimelineFilter, bucketKey: String): List<AssetItem> =
        timeline.bucket(filter.allowingPartners(includePartners), bucketKey)

    override suspend fun randomAssets(count: Int): List<AssetItem> =
        client.repository.randomAssets(count).let { if (includePartners) it else it.ownedBy(client.session.userId) }
}

/** Only the assets of [userId]: what a random search returns minus the photos partners share. Assets with no known owner stay. */
internal fun List<AssetItem>.ownedBy(userId: String): List<AssetItem> = filter { it.ownerId == null || it.ownerId == userId }

/**
 * Turns a [SlideshowSource] into batches of assets for the slider, on demand.
 *
 * - [next] is a plain suspend function: cancelling the caller cancels the network calls, and a failed or
 *   cancelled call leaves the loader intact so the same call can simply be repeated.
 * - Ordered sources are read one timeline bucket (month) at a time from the start index, wrapping around to the
 *   beginning, so one pass plays every asset once. With [Options.shuffle] a source that fits into
 *   [Options.maxItems] is read completely and shuffled; a bigger one is sampled: short runs of neighbouring assets
 *   from random places, so that the whole library is represented and not only its newest part.
 * - [SlideshowSource.Random] asks the server for random assets again and again, de-duplicating them; when the
 *   server keeps returning only assets that were already delivered (a small library) the source counts as exhausted.
 * - Memory is bounded: at most [Options.maxItems] assets are ever delivered (after that [Batch.hasMore] is false and
 *   the slider simply loops over what it has). Apart from the ids of the delivered assets the loader keeps nothing
 *   that was already handed out: one bucket (or one random batch), plus a fully shuffled source of at most
 *   [Options.maxItems] assets.
 */
class SlideshowLoader(
    private val source: SlideshowSource,
    private val backend: SlideshowBackend,
    private val options: Options = Options(),
    startIndex: Int = 0,
    private val random: Random = Random.Default,
) {
    data class Options(
        val includeVideos: Boolean = true,
        val shuffle: Boolean = false,
        /** Assets per [next] call unless the caller asks for another count. */
        val batchSize: Int = DEFAULT_BATCH_SIZE,
        /** Upper bound of assets ever delivered; also bounds the id set kept for de-duplication. */
        val maxItems: Int = DEFAULT_MAX_ITEMS,
        /** Waits between rounds of a random source that returned nothing new; running out of them ends the source. */
        val emptyRoundDelaysMs: List<Long> = DEFAULT_EMPTY_ROUND_DELAYS_MS,
    ) {
        init {
            require(batchSize > 0 && maxItems > 0)
        }
    }

    /** [hasMore] is false once the source is exhausted or [Options.maxItems] assets were delivered. */
    data class Batch(val items: List<AssetItem>, val hasMore: Boolean)

    private val feed: Feed = createFeed(resolveStart(startIndex))
    private val lock = Mutex()
    private val seen = HashSet<String>()
    private val buffer = ArrayDeque<AssetItem>()
    private var feedDone = false
    private var delivered = 0
    private var emptyRounds = 0

    /** Returns up to [count] assets that were not delivered before. Fewer than asked means the source ended. */
    suspend fun next(count: Int = options.batchSize): Batch = lock.withLock {
        val limit = minOf(count, options.maxItems - delivered)
        val out = ArrayList<AssetItem>(maxOf(limit, 0))
        while (out.size < limit) {
            if (buffer.isEmpty() && !refill()) break
            out += buffer.removeFirst()
        }
        delivered += out.size
        Batch(out, hasMore = delivered < options.maxItems && !(feedDone && buffer.isEmpty()))
    }

    // A shuffled slideshow has no start position: every asset is equally likely to come first.
    private fun resolveStart(startIndex: Int): Int {
        if (options.shuffle) return 0
        val own = (source as? SlideshowSource.MainTimeline)?.startIndex ?: 0
        return (if (startIndex > 0) startIndex else own).coerceAtLeast(0)
    }

    private fun createFeed(start: Int): Feed {
        val shuffle = if (options.shuffle) random else null
        return when (source) {
            is SlideshowSource.Album -> TimelineFeed(backend, TimelineFilter.album(source.id, source.newestFirst), start, shuffle, options.maxItems)
            is SlideshowSource.Person -> TimelineFeed(backend, TimelineFilter.person(source.id), start, shuffle, options.maxItems)
            SlideshowSource.Favorites -> TimelineFeed(backend, TimelineFilter.favorites(), start, shuffle, options.maxItems)
            is SlideshowSource.MainTimeline -> TimelineFeed(backend, MAIN_TIMELINE_FILTER, start, shuffle, options.maxItems)
            SlideshowSource.Random -> RandomFeed(backend, RANDOM_FETCH_SIZE)
            is SlideshowSource.Memory -> ListFeed(source.items, start, shuffle)
            is SlideshowSource.Items -> ListFeed(source.items, start, shuffle)
        }
    }

    /** Pulls from the feed until [buffer] holds something to deliver; false when the feed is exhausted. */
    private suspend fun refill(): Boolean {
        if (feedDone) return false
        while (buffer.isEmpty()) {
            val raw = feed.pull()
            if (raw == null) {
                feedDone = true
                break
            }
            val fresh = raw.filter(::accept)
            if (fresh.isNotEmpty()) {
                emptyRounds = 0
                buffer.addAll(fresh)
            } else if (feed.endless && !waitForNewAssets()) {
                feedDone = true
                break
            }
        }
        return buffer.isNotEmpty()
    }

    private fun accept(item: AssetItem): Boolean = (options.includeVideos || !item.isVideo) && seen.add(item.id)

    private suspend fun waitForNewAssets(): Boolean {
        val delays = options.emptyRoundDelaysMs
        if (emptyRounds >= delays.size) return false
        delay(delays[emptyRounds++])
        return true
    }

    /** A source of raw assets in the order they should play, before filtering. */
    private interface Feed {
        /** True when the feed never ends by itself; it is abandoned after repeated rounds without new assets. */
        val endless: Boolean

        /** The next chunk (may be empty, e.g. a month with videos only) or null when the source is exhausted. */
        suspend fun pull(): List<AssetItem>?
    }

    private class ListFeed(items: List<AssetItem>, start: Int, shuffle: Random?) : Feed {
        override val endless = false
        private var pending: List<AssetItem>? = when {
            shuffle != null -> items.shuffled(shuffle)
            start in 1 until items.size -> items.drop(start) + items.take(start)
            else -> items
        }

        override suspend fun pull(): List<AssetItem>? = pending.also { pending = null }
    }

    private class RandomFeed(private val backend: SlideshowBackend, private val size: Int) : Feed {
        override val endless = true

        override suspend fun pull(): List<AssetItem> = backend.randomAssets(size)
    }

    /** A timeline read as [Mode.IN_ORDER] (random == null), or shuffled: [Mode.ALL_SHUFFLED] if it fits, else [Mode.SAMPLED]. */
    private class TimelineFeed(
        private val backend: TimelineBackend,
        private val filter: TimelineFilter,
        private val start: Int,
        private val random: Random?,
        private val maxItems: Int,
    ) : Feed {
        override val endless = false

        private enum class Mode { IN_ORDER, ALL_SHUFFLED, SAMPLED }

        private var mode: Mode? = null
        private var buckets: List<TimelineBucket> = emptyList()
        private var total = 0

        // IN_ORDER: the start bucket (without the assets before the start index), the buckets after it, the buckets
        // before it, and finally the assets of the start bucket that precede the start index.
        private var order: List<Int> = emptyList()
        private var cursor = 0
        private var skip = 0
        private var head: List<AssetItem>? = null

        private var allLoaded = false

        // SAMPLED
        private var firstIndexOfBucket = IntArray(0)
        private var samples = 0
        private var cachedKey: String? = null
        private var cachedItems: List<AssetItem> = emptyList()

        override suspend fun pull(): List<AssetItem>? = when (mode ?: open()) {
            Mode.IN_ORDER -> pullInOrder()
            Mode.ALL_SHUFFLED -> pullAllShuffled()
            Mode.SAMPLED -> pullSample()
        }

        private suspend fun open(): Mode {
            val loaded = backend.buckets(filter)
            buckets = loaded
            total = loaded.sumOf { it.count }
            val chosen = when {
                random == null -> Mode.IN_ORDER
                total <= maxItems -> Mode.ALL_SHUFFLED
                else -> Mode.SAMPLED
            }
            when (chosen) {
                Mode.IN_ORDER -> planOrder()
                Mode.SAMPLED -> firstIndexOfBucket = IntArray(loaded.size).also { starts ->
                    var running = 0
                    loaded.forEachIndexed { i, bucket ->
                        starts[i] = running
                        running += bucket.count
                    }
                }
                Mode.ALL_SHUFFLED -> Unit
            }
            mode = chosen
            return chosen
        }

        private fun planOrder() {
            var remaining = if (start in 0 until total) start else 0
            var first = 0
            while (first < buckets.size && remaining >= buckets[first].count) {
                remaining -= buckets[first].count
                first++
            }
            skip = if (first < buckets.size) remaining else 0
            order = (first until buckets.size) + (0 until first)
        }

        private suspend fun pullInOrder(): List<AssetItem>? {
            if (cursor < order.size) {
                val items = backend.bucket(filter, buckets[order[cursor]].key)
                val isStartBucket = cursor == 0
                cursor++
                if (isStartBucket && skip > 0) {
                    head = items.take(skip)
                    return items.drop(skip)
                }
                return items
            }
            return head.also { head = null }
        }

        private suspend fun pullAllShuffled(): List<AssetItem>? {
            if (allLoaded) return null
            val everything = coroutineScope {
                val gate = Semaphore(PARALLEL_BUCKETS)
                buckets.map { bucket -> async { gate.withPermit { backend.bucket(filter, bucket.key) } } }.awaitAll().flatten()
            }
            allLoaded = true
            return everything.shuffled(checkNotNull(random))
        }

        private suspend fun pullSample(): List<AssetItem>? {
            if (samples++ >= maxOf(MIN_SAMPLES, 4 * maxItems / SAMPLE_RUN)) return null
            val rnd = checkNotNull(random)
            val index = rnd.nextInt(total)
            val bucketIndex = bucketIndexOf(index)
            val items = bucketItems(bucketIndex)
            if (items.isEmpty()) return emptyList()
            val from = (index - firstIndexOfBucket[bucketIndex]).coerceIn(0, maxOf(items.size - SAMPLE_RUN, 0))
            return items.subList(from, minOf(items.size, from + SAMPLE_RUN)).shuffled(rnd)
        }

        private suspend fun bucketItems(bucketIndex: Int): List<AssetItem> {
            val key = buckets[bucketIndex].key
            if (key == cachedKey) return cachedItems
            val items = backend.bucket(filter, key)
            cachedKey = key
            cachedItems = items
            return items
        }

        // The last bucket that starts at or before [index]: empty buckets share their start with the next one.
        private fun bucketIndexOf(index: Int): Int {
            var lo = 0
            var hi = firstIndexOfBucket.lastIndex
            while (lo < hi) {
                val mid = (lo + hi + 1) ushr 1
                if (firstIndexOfBucket[mid] <= index) lo = mid else hi = mid - 1
            }
            return lo
        }

        private companion object {
            const val PARALLEL_BUCKETS = 3
            const val SAMPLE_RUN = 16
            const val MIN_SAMPLES = 32
        }
    }

    companion object {
        /** More than the 40 assets the slider wants ahead, so that it does not ask for more right away. */
        const val DEFAULT_BATCH_SIZE = 48
        const val DEFAULT_MAX_ITEMS = 400
        val DEFAULT_EMPTY_ROUND_DELAYS_MS = listOf(0L, 500L, 1_000L, 2_000L, 4_000L)
        private const val RANDOM_FETCH_SIZE = 100

        /** Same filter as the Photos grid, so a start index means the same photo in both. */
        private val MAIN_TIMELINE_FILTER = TimelineFilter.library()
    }
}
