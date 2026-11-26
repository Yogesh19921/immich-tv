package app.immichtv.slideshow

import app.immichtv.core.data.AssetItem
import app.immichtv.core.data.TimelineBucket
import app.immichtv.core.data.TimelineFilter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class SlideshowLoaderTest {

    private fun photo(id: String) = AssetItem(id, isVideo = false)
    private fun video(id: String) = AssetItem(id, isVideo = true)

    /** Buckets b0, b1, ... holding the given items; random assets come from [randomRounds], one list per request. */
    private class FakeBackend(
        private val buckets: List<List<AssetItem>> = emptyList(),
        private val randomRounds: List<List<AssetItem>> = emptyList(),
    ) : SlideshowBackend {
        var filter: TimelineFilter? = null
        val bucketRequests = mutableListOf<String>()
        var randomRequests = 0
        var failNextBucket: Exception? = null
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun buckets(filter: TimelineFilter): List<TimelineBucket> {
            this.filter = filter
            return buckets.mapIndexed { i, items -> TimelineBucket("b$i", items.size) }
        }

        override suspend fun bucket(filter: TimelineFilter, bucketKey: String): List<AssetItem> {
            bucketRequests += bucketKey
            gate?.await()
            failNextBucket?.let {
                failNextBucket = null
                throw it
            }
            return buckets[bucketKey.removePrefix("b").toInt()]
        }

        override suspend fun randomAssets(count: Int): List<AssetItem> =
            randomRounds.getOrElse(randomRequests++) { randomRounds.lastOrNull().orEmpty() }
    }

    private fun bucket(name: String, size: Int, isVideo: (Int) -> Boolean = { false }) =
        List(size) { AssetItem("$name-$it", isVideo = isVideo(it)) }

    private fun SlideshowLoader.Batch.ids() = items.map { it.id }

    private suspend fun SlideshowLoader.drain(): List<String> {
        val ids = mutableListOf<String>()
        while (true) {
            val batch = next(7)
            ids += batch.ids()
            if (!batch.hasMore) return ids
        }
    }

    @Test
    fun orderedSourceIsReadBucketByBucketUntilExhausted() = runTest {
        val backend = FakeBackend(listOf(bucket("a", 3), bucket("b", 2), bucket("c", 4)))
        val loader = SlideshowLoader(SlideshowSource.Album("alb", "Album"), backend)

        val first = loader.next(4)
        val rest = loader.next(10)

        assertEquals(listOf("a-0", "a-1", "a-2", "b-0"), first.ids())
        assertTrue(first.hasMore)
        assertEquals(listOf("b-1", "c-0", "c-1", "c-2", "c-3"), rest.ids())
        assertFalse(rest.hasMore)
        assertEquals("albumId", "alb", backend.filter?.albumId)
    }

    @Test
    fun startIndexRotatesSoThatEveryAssetIsPlayedOnce() = runTest {
        val backend = FakeBackend(listOf(bucket("a", 3), bucket("b", 2), bucket("c", 4)))
        val loader = SlideshowLoader(SlideshowSource.Person("p", "Pat"), backend, startIndex = 4)

        val all = loader.drain()

        // index 4 is b-1; then the rest of the timeline, then what came before.
        assertEquals(listOf("b-1", "c-0", "c-1", "c-2", "c-3", "a-0", "a-1", "a-2", "b-0"), all)
        assertEquals("personId", "p", backend.filter?.personId)
    }

    @Test
    fun theLoaderStartsInTheMiddleOfABucketWithoutLoadingTheBucketsBeforeIt() = runTest {
        val backend = FakeBackend(List(5) { bucket("m$it", 10) })
        val loader = SlideshowLoader(SlideshowSource.Favorites, backend, startIndex = 25)

        loader.next(3)

        assertEquals(listOf("b2"), backend.bucketRequests)
        assertEquals(true, backend.filter?.isFavorite)
    }

    @Test
    fun mainTimelineUsesTheGridFilterAndItsOwnStartIndex() = runTest {
        val backend = FakeBackend(listOf(bucket("a", 5)))

        val own = SlideshowLoader(SlideshowSource.MainTimeline(startIndex = 2), backend).next(2)
        val explicit = SlideshowLoader(SlideshowSource.MainTimeline(startIndex = 2), backend, startIndex = 4).next(2)

        assertEquals(listOf("a-2", "a-3"), own.ids())
        assertEquals("a start index passed to the slideshow wins", listOf("a-4", "a-0"), explicit.ids())
        assertEquals(TimelineFilter(withStacked = true, withPartners = true), backend.filter)
    }

    @Test
    fun aBatchIsFilledAcrossBucketsAndEmptyBucketsAreSkipped() = runTest {
        val backend = FakeBackend(listOf(bucket("a", 0), bucket("b", 2), bucket("c", 0), bucket("d", 3)))
        val loader = SlideshowLoader(SlideshowSource.MainTimeline(), backend)

        val batch = loader.next(4)

        assertEquals(listOf("b-0", "b-1", "d-0", "d-1"), batch.ids())
        assertTrue(batch.hasMore)
    }

    @Test
    fun videosAreLeftOutUnlessIncluded() = runTest {
        val items = bucket("a", 4) { it % 2 == 1 }
        val source = SlideshowSource.Items("list", items)

        val photosOnly = SlideshowLoader(source, FakeBackend(), SlideshowLoader.Options(includeVideos = false)).next(10)
        val everything = SlideshowLoader(source, FakeBackend(), SlideshowLoader.Options(includeVideos = true)).next(10)

        assertEquals(listOf("a-0", "a-2"), photosOnly.ids())
        assertFalse(photosOnly.hasMore)
        assertEquals(4, everything.items.size)
    }

    @Test
    fun listSourcesAreRotatedAndDeduplicated() = runTest {
        val memory = SlideshowSource.Memory(listOf(photo("a"), photo("b"), photo("a"), photo("c")))

        val batch = SlideshowLoader(memory, FakeBackend(), startIndex = 1).next(10)

        assertEquals(listOf("b", "a", "c"), batch.ids())
        assertFalse(batch.hasMore)
    }

    @Test
    fun neverMoreThanTheCapIsDelivered() = runTest {
        val backend = FakeBackend(listOf(bucket("a", 30)))
        val loader = SlideshowLoader(SlideshowSource.Album("x", "X"), backend, SlideshowLoader.Options(maxItems = 12, batchSize = 10))

        val first = loader.next()
        val second = loader.next()
        val third = loader.next()

        assertEquals(10, first.items.size)
        assertTrue(first.hasMore)
        assertEquals(2, second.items.size)
        assertFalse("at the cap the slider loops over what it has", second.hasMore)
        assertTrue(third.items.isEmpty())
        assertFalse(third.hasMore)
    }

    @Test
    fun shuffleDeliversEveryAssetOnceInADifferentOrder() = runTest {
        val items = bucket("a", 12)
        val loader = SlideshowLoader(
            SlideshowSource.Items("list", items),
            FakeBackend(),
            SlideshowLoader.Options(shuffle = true),
            startIndex = 5,
            random = Random(7),
        )

        val all = loader.drain()

        assertEquals(items.map { it.id }.toSet(), all.toSet())
        assertEquals(12, all.size)
        assertNotEquals(items.map { it.id }, all)
    }

    @Test
    fun randomAssetsAreDeduplicatedAcrossRequests() = runTest {
        val backend = FakeBackend(randomRounds = listOf(listOf(photo("a"), photo("b"), photo("c")), listOf(photo("b"), photo("c"), photo("d"))))
        val loader = SlideshowLoader(SlideshowSource.Random, backend)

        val batch = loader.next(4)

        assertEquals(listOf("a", "b", "c", "d"), batch.ids())
        assertTrue(batch.hasMore)
        assertEquals(2, backend.randomRequests)
    }

    @Test
    fun aSmallLibraryEndsTheRandomSourceInsteadOfSpinning() = runTest {
        val library = listOf(photo("a"), photo("b"), photo("c"))
        val backend = FakeBackend(randomRounds = listOf(library))
        val options = SlideshowLoader.Options(emptyRoundDelaysMs = listOf(0, 0))
        val loader = SlideshowLoader(SlideshowSource.Random, backend, options)

        val batch = loader.next(10)

        assertEquals(listOf("a", "b", "c"), batch.ids())
        assertFalse(batch.hasMore)
        assertEquals("one useful request and one per pause", 4, backend.randomRequests)
    }

    @Test
    fun randomAssetsOfAnotherTypeAreSkippedWithoutFailing() = runTest {
        val backend = FakeBackend(randomRounds = listOf(listOf(video("v1"), video("v2")), listOf(photo("p1"))))
        val loader = SlideshowLoader(SlideshowSource.Random, backend, SlideshowLoader.Options(includeVideos = false))

        val batch = loader.next(1)

        assertEquals(listOf("p1"), batch.ids())
    }

    @Test
    fun aFailedLoadCanSimplyBeRepeated() = runTest {
        val backend = FakeBackend(listOf(bucket("a", 2), bucket("b", 2)))
        val loader = SlideshowLoader(SlideshowSource.Album("x", "X"), backend)
        backend.failNextBucket = IOException("offline")

        try {
            loader.next(3)
            fail("expected the failure to reach the caller")
        } catch (e: IOException) {
            assertEquals("offline", e.message)
        }
        val batch = loader.next(3)

        assertEquals("nothing was skipped", listOf("a-0", "a-1", "b-0"), batch.ids())
    }

    @Test
    fun aCancelledLoadLosesNothing() = runTest {
        val backend = FakeBackend(listOf(bucket("a", 3)))
        val loader = SlideshowLoader(SlideshowSource.Album("x", "X"), backend)
        backend.gate = CompletableDeferred()

        val job = launch { loader.next(3) }
        runCurrent()
        job.cancelAndJoin()
        backend.gate = null
        val batch = loader.next(3)

        assertEquals(listOf("a-0", "a-1", "a-2"), batch.ids())
    }

    @Test
    fun aShuffledTimelineThatFitsIsReadCompletelyAndShuffled() = runTest {
        val backend = FakeBackend(List(3) { bucket("m$it", 10) })
        val loader = SlideshowLoader(SlideshowSource.Album("x", "X"), backend, SlideshowLoader.Options(shuffle = true), startIndex = 12, random = Random(11))

        val all = loader.drain()

        val natural = (0 until 3).flatMap { m -> (0 until 10).map { "m$m-$it" } }
        assertEquals(natural.toSet(), all.toSet())
        assertEquals(30, all.size)
        assertNotEquals(natural, all)
        assertEquals(setOf("b0", "b1", "b2"), backend.bucketRequests.toSet())
    }

    @Test
    fun aShuffledTimelineBeyondTheCapIsSampledAcrossTheLibrary() = runTest {
        val backend = FakeBackend(List(20) { bucket("m$it", 40) })
        val options = SlideshowLoader.Options(shuffle = true, maxItems = 100)
        val loader = SlideshowLoader(SlideshowSource.MainTimeline(), backend, options, random = Random(3))

        val batch = loader.next(48)

        assertEquals(48, batch.ids().toSet().size)
        assertTrue("not just the first bucket", batch.ids().map { it.substringBefore('-') }.toSet().size >= 2)
        assertTrue("the library is not read completely: ${backend.bucketRequests.size} buckets", backend.bucketRequests.size < 20)
        val rest = loader.next(200)
        assertEquals("the cap still applies", 52, rest.items.size)
        assertFalse(rest.hasMore)
    }

    @Test
    fun samplingEndsWhenNothingCanBeShown() = runTest {
        val backend = FakeBackend(List(10) { bucket("m$it", 50) { true } })
        val options = SlideshowLoader.Options(shuffle = true, maxItems = 100, includeVideos = false)

        val batch = SlideshowLoader(SlideshowSource.Favorites, backend, options, random = Random(5)).next(10)

        assertTrue(batch.items.isEmpty())
        assertFalse(batch.hasMore)
    }

    @Test
    fun anEmptyServerYieldsAnEmptyEndedBatch() = runTest {
        val random = SlideshowLoader(SlideshowSource.Random, FakeBackend(), SlideshowLoader.Options(emptyRoundDelaysMs = listOf(0))).next()
        val album = SlideshowLoader(SlideshowSource.Album("x", "X"), FakeBackend()).next()

        assertTrue(random.items.isEmpty() && !random.hasMore)
        assertTrue(album.items.isEmpty() && !album.hasMore)
    }
}
