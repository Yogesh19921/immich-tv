package app.immichtv.nav

import app.immichtv.core.data.AssetItem
import app.immichtv.core.data.StaticAssetSource
import app.immichtv.core.data.TimelineBackend
import app.immichtv.core.data.TimelineBucket
import app.immichtv.core.data.TimelineFilter
import app.immichtv.core.data.TimelineSource
import app.immichtv.di.SessionServices
import app.immichtv.slideshow.SlideshowSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlideshowRoutingTest {

    private fun item(id: String) = AssetItem(id, isVideo = false)

    @Test
    fun serverBackedListsAreStreamedByTheSlideshowFromTheSamePosition() {
        assertEquals(
            SlideshowTarget(SlideshowSource.MainTimeline(), 42),
            slideshowTargetFor(SessionServices.MAIN_TIMELINE_KEY, source = null, startIndex = 42),
        )
        assertEquals(
            SlideshowTarget(SlideshowSource.Favorites, 3),
            slideshowTargetFor("collection:favorites", null, 3),
        )
        assertEquals(
            SlideshowTarget(SlideshowSource.Album("a1", ""), 0),
            slideshowTargetFor("collection:album:a1", null, 0),
        )
        assertEquals(
            SlideshowTarget(SlideshowSource.Person("p9", ""), 5),
            slideshowTargetFor("collection:person:p9", null, 5),
        )
    }

    @Test
    fun anAlbumSetUpOldestFirstIsPlayedInThatOrder() {
        val backend = object : TimelineBackend {
            override suspend fun buckets(filter: TimelineFilter) = emptyList<TimelineBucket>()
            override suspend fun bucket(filter: TimelineFilter, bucketKey: String) = emptyList<AssetItem>()
        }
        val source = TimelineSource("collection:album:a1", backend, TimelineFilter.album("a1", newestFirst = false), CoroutineScope(Job()))

        assertEquals(
            SlideshowTarget(SlideshowSource.Album("a1", "", newestFirst = false), 2),
            slideshowTargetFor("collection:album:a1", source, 2),
        )
    }

    @Test
    fun otherListsPlayWhatIsLoaded() {
        val source = StaticAssetSource("search:1", listOf(item("a"), item("b"), item("c")))

        val target = slideshowTargetFor("search:1", source, startIndex = 1)

        val items = (target!!.source as SlideshowSource.Items)
        assertEquals("search:1", items.key)
        assertEquals(listOf("a", "b", "c"), items.items.map { it.id })
        assertEquals(1, target.startIndex)
    }

    @Test
    fun anEmptyOrMissingListHasNothingToPlay() {
        assertNull(slideshowTargetFor("search:1", StaticAssetSource("search:1", emptyList()), 0))
        assertNull(slideshowTargetFor("search:1", null, 0))
    }

    @Test
    fun aTrashSlideshowIsNotOfferedAsAServerList() {
        // The trash is not one of the streamed sources: it only plays what is loaded.
        val target = slideshowTargetFor("collection:trash", StaticAssetSource("collection:trash", listOf(item("t"))), 0)
        assertTrue(target!!.source is SlideshowSource.Items)
    }
}
