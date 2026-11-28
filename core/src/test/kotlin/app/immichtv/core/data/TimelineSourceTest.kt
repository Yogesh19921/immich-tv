package app.immichtv.core.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class TimelineSourceTest {

    private class FakeBackend(private val counts: List<Int>) : TimelineBackend {
        val requested = mutableListOf<String>()
        val failing = mutableSetOf<String>()
        val actualCounts = mutableMapOf<Int, Int>()
        val bucketFilters = mutableListOf<TimelineFilter>()

        override suspend fun buckets(filter: TimelineFilter): List<TimelineBucket> {
            bucketFilters += filter
            return counts.mapIndexed { i, c -> TimelineBucket("b$i", c) }
        }

        override suspend fun bucket(filter: TimelineFilter, bucketKey: String): List<AssetItem> {
            requested += bucketKey
            if (bucketKey in failing) throw IOException("boom")
            val i = bucketKey.removePrefix("b").toInt()
            return List(actualCounts[i] ?: counts[i]) { AssetItem("$bucketKey-$it", isVideo = false) }
        }
    }

    private fun TimelineSource.state() = timeline.value

    @Test
    fun setNewestFirstReloadsOnlyWhenTheOrderChanges() = runTest {
        val backend = FakeBackend(listOf(2, 2))
        val source = TimelineSource("t", backend, TimelineFilter(albumId = "a"), this)
        source.refresh()

        source.setNewestFirst(true)
        assertEquals("already newest first: no reload", 1, backend.bucketFilters.size)

        source.setNewestFirst(false)
        assertEquals(2, backend.bucketFilters.size)
        assertEquals(false, backend.bucketFilters.last().newestFirst)
        assertEquals("a", backend.bucketFilters.last().albumId)
    }

    @Test
    fun setWithPartnersReloadsOnlyWhenTheSettingChanges() = runTest {
        val backend = FakeBackend(listOf(2, 2))
        val source = TimelineSource("t", backend, TimelineFilter.library(withPartners = true), this)
        source.refresh()

        source.setWithPartners(true)
        assertEquals("already including partners: no reload", 1, backend.bucketFilters.size)

        source.setWithPartners(false)
        assertEquals(2, backend.bucketFilters.size)
        assertEquals(false, backend.bucketFilters.last().withPartners)
        assertEquals("the rest of the filter is kept", true, backend.bucketFilters.last().withStacked)

        source.setWithPartners(true)
        assertEquals(true, backend.bucketFilters.last().withPartners)
    }

    @Test
    fun partnersAreOnlyLeftOutOfFiltersThatAskedForThem() {
        assertEquals(false, TimelineFilter.library().allowingPartners(false).withPartners)
        assertEquals(true, TimelineFilter.library().allowingPartners(true).withPartners)

        val album = TimelineFilter.album("a")
        assertEquals("an album never asked for partners", album, album.allowingPartners(false))
    }
    @Test
    fun refreshLaysOutBucketsBackToBack() = runTest {
        val source = TimelineSource("t", FakeBackend(listOf(3, 5, 2)), TimelineFilter(), this)

        source.refresh()
        val s = source.state()

        assertEquals(10, s.total)
        assertEquals(listOf(0, 1, 1, 2, 2), listOf(0, 3, 7, 8, 9).map { s.bucketIndexOf(it) })
        assertEquals(3, s.startOf(1))
        assertNull("nothing is loaded before ensure()", s.itemAt(0))
    }

    @Test
    fun ensureLoadsVisibleBucketPlusOneNeighbourEachSide() = runTest {
        val backend = FakeBackend(List(6) { 4 })
        val source = TimelineSource("t", backend, TimelineFilter(), this)
        source.refresh()

        source.ensure(from = 9, to = 10) // bucket 2
        advanceUntilIdle()

        assertEquals(setOf("b1", "b2", "b3"), backend.requested.toSet())
        assertEquals("b2-1", source.state().itemAt(9)?.id)
        assertNull(source.state().itemAt(0))
    }

    @Test
    fun serverCountMismatchRelaysOutOffsets() = runTest {
        val backend = FakeBackend(listOf(3, 5, 2)).also { it.actualCounts[1] = 4 }
        val source = TimelineSource("t", backend, TimelineFilter(), this)
        source.refresh()

        source.ensure(3, 3)
        advanceUntilIdle()

        val s = source.state()
        assertEquals(9, s.total)
        assertEquals("b2-0", s.itemAt(7)?.id)
    }

    @Test
    fun farBucketsAreEvictedToBoundMemory() = runTest {
        val backend = FakeBackend(List(10) { 2 })
        val source = TimelineSource("t", backend, TimelineFilter(), this, maxLoadedBuckets = 3)
        source.refresh()

        source.ensure(0, 0)
        advanceUntilIdle()
        source.ensure(18, 19)
        advanceUntilIdle()
        source.ensure(18, 19) // triggers eviction once the new buckets are present
        advanceUntilIdle()

        val s = source.state()
        assertTrue("loaded=${s.loadedBucketCount}", s.loadedBucketCount <= 3)
        assertNotNull(s.itemAt(18))
        assertNull("bucket 0 is far from the viewport and must be evicted", s.itemAt(0))
    }

    @Test
    fun failedBucketIsRetriedOnlyAfterTheDelay() = runTest {
        var now = 0L
        val backend = FakeBackend(listOf(2, 2)).also { it.failing += "b0" }
        val source = TimelineSource("t", backend, TimelineFilter(), this, retryDelayMs = 1_000, clock = { now })
        source.refresh()

        source.ensure(0, 0)
        advanceUntilIdle()
        val firstAttempts = backend.requested.count { it == "b0" }
        source.ensure(0, 0)
        advanceUntilIdle()
        assertEquals("no retry before the delay", firstAttempts, backend.requested.count { it == "b0" })

        backend.failing.clear()
        now = 2_000
        source.ensure(0, 0)
        advanceUntilIdle()

        assertEquals("b0-0", source.state().itemAt(0)?.id)
    }

    @Test
    fun refreshWithErrorKeepsTheScreenInAnErrorState() = runTest {
        val failing = object : TimelineBackend {
            override suspend fun buckets(filter: TimelineFilter): List<TimelineBucket> = throw IOException("offline")
            override suspend fun bucket(filter: TimelineFilter, bucketKey: String): List<AssetItem> = emptyList()
        }
        val source = TimelineSource("t", failing, TimelineFilter(), this)

        source.refresh()

        assertEquals("offline", source.state().error)
        assertEquals(false, source.state().loading)
    }

    @Test
    fun removeShiftsLaterAssetsAndDropsMonthsThatBecomeEmpty() = runTest {
        val source = TimelineSource("t", FakeBackend(listOf(2, 1, 3)), TimelineFilter(), this)
        source.refresh()
        source.ensure(0, 5)
        advanceUntilIdle()

        source.remove(setOf("b1-0", "b0-1"))

        val s = source.state()
        assertEquals(4, s.total)
        assertEquals(listOf("b0", "b2"), s.buckets.map { it.key })
        assertEquals(listOf("b0-0", "b2-0", "b2-1", "b2-2"), (0 until s.total).map { s.itemAt(it)?.id })
        assertEquals(1, s.startOf(1))
    }

    @Test
    fun removeIgnoresAssetsThatAreNotCached() = runTest {
        val source = TimelineSource("t", FakeBackend(listOf(2, 2)), TimelineFilter(), this)
        source.refresh()
        source.ensure(0, 0)
        advanceUntilIdle()

        source.remove(setOf("unknown"))

        assertEquals(4, source.state().total)
    }

    @Test
    fun patchRewritesOnlyTheMatchingAssets() = runTest {
        val source = TimelineSource("t", FakeBackend(listOf(2, 2)), TimelineFilter(), this)
        source.refresh()
        source.ensure(0, 3)
        advanceUntilIdle()

        source.patch(setOf("b1-1")) { it.copy(isFavorite = true) }

        val s = source.state()
        assertEquals(listOf(false, false, false, true), (0 until 4).map { s.itemAt(it)?.isFavorite })
    }

    @Test
    fun aBucketLoadFinishingAfterAnEarlierMonthWasRemovedLandsInTheRightMonth() = runTest {
        val backend = FakeBackend(listOf(1, 2))
        val source = TimelineSource("t", backend, TimelineFilter(), this)
        source.refresh()
        source.ensure(0, 0) // loads b0 and its neighbour b1
        advanceUntilIdle()

        source.remove(setOf("b0-0")) // b0 becomes empty and disappears; b1 is now at position 0
        source.ensure(0, 1)
        advanceUntilIdle()

        val s = source.state()
        assertEquals(listOf("b1"), s.buckets.map { it.key })
        assertEquals(listOf("b1-0", "b1-1"), (0 until s.total).map { s.itemAt(it)?.id })
    }
}
