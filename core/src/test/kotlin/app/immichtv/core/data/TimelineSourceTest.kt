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

        override suspend fun buckets(filter: TimelineFilter) = counts.mapIndexed { i, c -> TimelineBucket("b$i", c) }

        override suspend fun bucket(filter: TimelineFilter, bucketKey: String): List<AssetItem> {
            requested += bucketKey
            if (bucketKey in failing) throw IOException("boom")
            val i = bucketKey.removePrefix("b").toInt()
            return List(actualCounts[i] ?: counts[i]) { AssetItem("$bucketKey-$it", isVideo = false) }
        }
    }

    private fun TimelineSource.state() = timeline.value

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
}
