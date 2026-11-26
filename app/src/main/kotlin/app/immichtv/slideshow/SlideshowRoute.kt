package app.immichtv.slideshow

import kotlinx.serialization.Serializable

/**
 * Navigation route of a slideshow that can be described by plain data. Slideshows over a list that only exists in
 * memory (a memory, search results) are started by calling [SlideshowScreen] with [SlideshowSource.Memory] or
 * [SlideshowSource.Items] directly.
 *
 * ```
 * composable<SlideshowRoute> { entry ->
 *     val route = entry.toRoute<SlideshowRoute>()
 *     SlideshowScreen(route.toSource(), container, route.startIndex, onExit = { nav.popBackStack() })
 * }
 * ```
 */
@Serializable
data class SlideshowRoute(
    val kind: Kind,
    /** Album or person id, for [Kind.ALBUM] and [Kind.PERSON]. */
    val id: String? = null,
    val name: String? = null,
    /** Position in the source to start with (ignored for [Kind.RANDOM]). */
    val startIndex: Int = 0,
) {
    /** Kept by name: Navigation looks the enum class up by its serial name when it builds the route's arguments. */
    @androidx.annotation.Keep
    @Serializable
    enum class Kind { ALBUM, PERSON, FAVORITES, RANDOM, TIMELINE }

    /** An album or person route without an id falls back to the whole library. */
    fun toSource(): SlideshowSource = when {
        kind == Kind.ALBUM && id != null -> SlideshowSource.Album(id, name.orEmpty())
        kind == Kind.PERSON && id != null -> SlideshowSource.Person(id, name.orEmpty())
        kind == Kind.FAVORITES -> SlideshowSource.Favorites
        kind == Kind.RANDOM -> SlideshowSource.Random
        else -> SlideshowSource.MainTimeline()
    }
}
