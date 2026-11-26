package app.immichtv.ui.albums

import app.immichtv.core.data.AlbumItem
import java.text.Collator
import java.util.Locale

/** What the Albums tab can sort by. [defaultDescending] is the direction that usually makes sense for it. */
enum class AlbumSortKey(val defaultDescending: Boolean) {
    /** The date of the newest photo in the album; albums without photos come last. */
    RECENT_PHOTO(defaultDescending = true),
    MODIFIED(defaultDescending = true),
    CREATED(defaultDescending = true),
    NAME(defaultDescending = false),
    ITEM_COUNT(defaultDescending = true),
}

/** How the Albums tab is sorted. Albums that lack the sorted property (a date, for example) always come last. */
data class AlbumSort(
    val key: AlbumSortKey = AlbumSortKey.RECENT_PHOTO,
    val descending: Boolean = key.defaultDescending,
) {
    fun reversed(): AlbumSort = copy(descending = !descending)
}

/** Which albums the Albums tab lists. */
enum class AlbumFilter {
    ALL,

    /** Albums the signed-in user owns, shared or not. */
    OWNED,

    /** Albums somebody else owns and shared with the signed-in user. */
    SHARED_WITH_ME,
}

/** The pure part of the Albums tab: filtering and sorting a loaded list. */
object AlbumListOptions {

    fun filter(albums: List<AlbumItem>, filter: AlbumFilter, userId: String): List<AlbumItem> = when (filter) {
        AlbumFilter.ALL -> albums
        AlbumFilter.OWNED -> albums.filter { it.ownerId == userId }
        AlbumFilter.SHARED_WITH_ME -> albums.filter { it.ownerId != null && it.ownerId != userId }
    }

    /** Sorts by [sort]; albums that tie (or lack the sorted property) are ordered by name. [locale] decides how names compare. */
    fun sort(albums: List<AlbumItem>, sort: AlbumSort, locale: Locale = Locale.getDefault()): List<AlbumItem> {
        val collator = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
        val byName = Comparator<AlbumItem> { a, b -> collator.compare(a.name, b.name) }
        val primary: Comparator<AlbumItem> = when (sort.key) {
            AlbumSortKey.NAME -> if (sort.descending) byName.reversed() else byName
            AlbumSortKey.ITEM_COUNT -> {
                val byCount = compareBy<AlbumItem> { it.assetCount }
                if (sort.descending) byCount.reversed() else byCount
            }
            AlbumSortKey.RECENT_PHOTO -> nullsLast(sort.descending) { it.endDate ?: it.startDate }
            AlbumSortKey.MODIFIED -> nullsLast(sort.descending) { it.updatedAt }
            AlbumSortKey.CREATED -> nullsLast(sort.descending) { it.createdAt }
        }
        return albums.sortedWith(primary.then(byName))
    }

    fun apply(albums: List<AlbumItem>, filter: AlbumFilter, sort: AlbumSort, userId: String, locale: Locale = Locale.getDefault()): List<AlbumItem> =
        sort(filter(albums, filter, userId), sort, locale)

    private fun <T : Comparable<T>> nullsLast(descending: Boolean, selector: (AlbumItem) -> T?): Comparator<AlbumItem> =
        Comparator { a, b ->
            val x = selector(a)
            val y = selector(b)
            when {
                x == null && y == null -> 0
                x == null -> 1
                y == null -> -1
                descending -> y.compareTo(x)
                else -> x.compareTo(y)
            }
        }
}
