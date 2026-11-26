package app.immichtv.nav

import app.immichtv.core.data.AssetSource
import app.immichtv.core.data.TimelineSource
import app.immichtv.di.SessionServices
import app.immichtv.slideshow.SlideshowSource
import app.immichtv.ui.library.Collections

/** What to play and where to start in it. */
internal data class SlideshowTarget(val source: SlideshowSource, val startIndex: Int)

/**
 * The slideshow that plays what the list behind [sourceKey] shows, starting at [startIndex] of that list.
 * Lists the server can page through (the timeline, an album, a person, favorites) are streamed by the
 * slideshow itself, so it covers all of them, not just the part the grid has loaded; any other list is
 * played from what is currently loaded.
 */
internal fun slideshowTargetFor(sourceKey: String, source: AssetSource?, startIndex: Int): SlideshowTarget? = when {
    sourceKey == SessionServices.MAIN_TIMELINE_KEY -> SlideshowTarget(SlideshowSource.MainTimeline(), startIndex)
    sourceKey == "collection:${Collections.FAVORITES}" -> SlideshowTarget(SlideshowSource.Favorites, startIndex)
    sourceKey.startsWith("collection:${Collections.ALBUM}") -> SlideshowTarget(
        SlideshowSource.Album(
            sourceKey.removePrefix("collection:${Collections.ALBUM}"),
            name = "",
            // The grid lists the album in its own order; the slideshow must, or the start index points elsewhere.
            newestFirst = (source as? TimelineSource)?.newestFirst ?: true,
        ),
        startIndex,
    )
    sourceKey.startsWith("collection:${Collections.PERSON}") ->
        SlideshowTarget(SlideshowSource.Person(sourceKey.removePrefix("collection:${Collections.PERSON}"), name = ""), startIndex)
    source != null -> {
        val snapshot = source.snapshot.value
        val loaded = (0 until snapshot.total).mapNotNull(snapshot::itemAt)
        // Items that are not loaded yet are skipped, so the start position moves up by the number skipped before it.
        val skippedBefore = (0 until minOf(startIndex, snapshot.total)).count { snapshot.itemAt(it) == null }
        if (loaded.isEmpty()) null else SlideshowTarget(SlideshowSource.Items(sourceKey, loaded), (startIndex - skippedBefore).coerceAtLeast(0))
    }
    else -> null
}
