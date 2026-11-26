package app.immichtv.slideshow

import app.immichtv.core.data.AssetItem
import app.immichtv.core.data.ImmichClient
import app.immichtv.core.data.ImmichTimelineBackend
import app.immichtv.core.data.TimelineBackend
import app.immichtv.core.data.TimelineBucket
import app.immichtv.core.data.TimelineFilter
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

/** The server calls a slideshow needs. Small on purpose so that tests can fake them. */
interface SlideshowBackend : TimelineBackend {
    suspend fun randomAssets(count: Int): List<AssetItem>
}

/** [SlideshowBackend] over the signed-in server: timeline buckets for ordered sources, `search/random` for the rest. */
class ImmichSlideshowBackend(private val client: ImmichClient) :
    SlideshowBackend,
    TimelineBackend by ImmichTimelineBackend(client.api) {
    override suspend fun randomAssets(count: Int): List<AssetItem> = client.repository.randomAssets(count)
}

/**
 * Turns a [SlideshowSource] into batches of assets for the slider, on demand.
 *
 * - [next] is a plain suspend function: cancelling the caller cancels the network calls, and a failed or
 *   cancelled call leaves the loader intact so the same call can simply be repeated.
 * - Ordered sources are read bucket by bucket (one month at a time) from the start index, wrapping around to the
 *   beginning, and every asset is delivered at most once. [Options.shuffle] shuffles windows of [Options.maxItems].
 * - [SlideshowSource.Random] asks the server for random assets again and again, de-duplicating them; when the
 *   server keeps returning only assets that were already delivered (a small library) the source counts as exhausted.
 * - Memory is bounded: the loader never delivers more than [Options.maxItems] assets (after that [Batch.hasMore] is
 *   false and the slider simply loops over what it has), and apart from the ids of the delivered assets it keeps
 *   nothing that was already handed out: one timeline bucket, or one random batch, plus the shuffle window.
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

    private fun resolveStart(startIndex: Int): Int {
        if (options.shuffle) return 0
        val own = (source as? SlideshowSource.MainTimeline)?.startIndex ?: 0
        return (if (startIndex > 0) startIndex else own).coerceAtLeast(0)
    }

    private fun createFeed(start: Int): Feed = when (source) {
        is SlideshowSource.Album -> TimelineFeed(backend, TimelineFilter(albumId = source.id), start)
        is SlideshowSource.Person -> TimelineFeed(backend, TimelineFilter(personId = source.id), start)
        SlideshowSource.Favorites -> TimelineFeed(backend, TimelineFilter(isFavorite = true), start)
        is SlideshowSource.MainTimeline -> TimelineFeed(backend, MAIN_TIMELINE_FILTER, start)
        SlideshowSource.Random -> RandomFeed(backend, RANDOM_FETCH_SIZE)
        is SlideshowSource.Memory -> ListFeed(source.items, start)
        is SlideshowSource.Items -> ListFeed(source.items, start)
    }

    /** Pulls from the feed until [buffer] holds a full shuffle window (or one asset); false when nothing is left. */
    private suspend fun refill(): Boolean {
        if (feedDone) return false
        val shuffleWindow = options.shuffle && !feed.endless
        val wanted = if (shuffleWindow) options.maxItems else 1
        while (buffer.size < wanted) {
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
        if (shuffleWindow && buffer.size > 1) {
            val shuffled = buffer.toMutableList().apply { shuffle(random) }
            buffer.clear()
            buffer.addAll(shuffled)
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

    /** A source of raw assets in source order, before filtering. */
    private interface Feed {
        /** True when the feed never ends by itself; it is abandoned after repeated rounds without new assets. */
        val endless: Boolean

        /** The next chunk (may be empty, e.g. a month with videos only) or null when the source is exhausted. */
        suspend fun pull(): List<AssetItem>?
    }

    private class ListFeed(items: List<AssetItem>, start: Int) : Feed {
        override val endless = false
        private var pending: List<AssetItem>? = if (start in 1 until items.size) items.drop(start) + items.take(start) else items

        override suspend fun pull(): List<AssetItem>? = pending.also { pending = null }
    }

    private class RandomFeed(private val backend: SlideshowBackend, private val size: Int) : Feed {
        override val endless = true

        override suspend fun pull(): List<AssetItem> = backend.randomAssets(size)
    }

    /**
     * One timeline bucket per [pull], starting with the bucket that holds [start] (without the assets before it),
     * then the following buckets, then the buckets before it, and finally the assets that precede [start].
     */
    private class TimelineFeed(
        private val backend: TimelineBackend,
        private val filter: TimelineFilter,
        private val start: Int,
    ) : Feed {
        override val endless = false

        private var buckets: List<TimelineBucket> = emptyList()
        private var order: List<Int>? = null
        private var cursor = 0

        /** Assets of the start bucket that precede the start index; they are played last. */
        private var head: List<AssetItem>? = null
        private var skip = 0

        override suspend fun pull(): List<AssetItem>? {
            val plan = order ?: open().also { order = it }
            if (cursor < plan.size) {
                val items = backend.bucket(filter, buckets[plan[cursor]].key)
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

        private suspend fun open(): List<Int> {
            buckets = backend.buckets(filter)
            var remaining = if (start in 0 until buckets.sumOf { it.count }) start else 0
            var first = 0
            while (first < buckets.size && remaining >= buckets[first].count) {
                remaining -= buckets[first].count
                first++
            }
            skip = if (first < buckets.size) remaining else 0
            return (first until buckets.size) + (0 until first)
        }
    }

    companion object {
        /** More than the 40 assets the slider wants ahead, so that it does not ask for more right away. */
        const val DEFAULT_BATCH_SIZE = 48
        const val DEFAULT_MAX_ITEMS = 400
        val DEFAULT_EMPTY_ROUND_DELAYS_MS = listOf(0L, 500L, 1_000L, 2_000L, 4_000L)
        private const val RANDOM_FETCH_SIZE = 100

        /** Same filter as the Photos grid, so a start index means the same photo in both. */
        private val MAIN_TIMELINE_FILTER = TimelineFilter(withStacked = true, withPartners = true)
    }
}
