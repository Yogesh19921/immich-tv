package app.immichtv.slideshow

import app.immichtv.core.data.AssetItem

/**
 * What a slideshow plays. Ordered sources (everything except [Random]) are played from the start index
 * onwards and then wrap around to the beginning, so one pass covers every asset exactly once.
 */
sealed interface SlideshowSource {
    /** Stable identifier for logs and for telling two slideshows apart. */
    val key: String

    data class Album(val id: String, val name: String, val newestFirst: Boolean = true) : SlideshowSource {
        override val key: String get() = "album:$id"
    }

    data class Person(val id: String, val name: String) : SlideshowSource {
        override val key: String get() = "person:$id"
    }

    data object Favorites : SlideshowSource {
        override val key: String get() = "favorites"
    }

    /** Endless stream of random assets from the server; never repeats until the library is exhausted. */
    data object Random : SlideshowSource {
        override val key: String get() = "random"
    }

    /**
     * The whole library in the same order as the Photos grid. [startIndex] is a convenience for the case where
     * the caller has no separate start index; a start index passed to the slideshow itself wins when it is > 0.
     */
    data class MainTimeline(val startIndex: Int = 0) : SlideshowSource {
        override val key: String get() = "timeline"
    }

    /** The assets of one memory, already loaded. */
    data class Memory(val items: List<AssetItem>) : SlideshowSource {
        override val key: String get() = "memory:${items.firstOrNull()?.id}:${items.size}"
    }

    /** Any list the caller already holds (search results, a folder, ...). */
    data class Items(override val key: String, val items: List<AssetItem>) : SlideshowSource
}
