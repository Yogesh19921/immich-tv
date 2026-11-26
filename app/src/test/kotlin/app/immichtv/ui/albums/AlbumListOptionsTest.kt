package app.immichtv.ui.albums

import app.immichtv.core.data.AlbumItem
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

class AlbumListOptionsTest {
    private fun ids(albums: List<AlbumItem>) = albums.map { it.id }

    private fun sort(albums: List<AlbumItem>, sort: AlbumSort) = ids(AlbumListOptions.sort(albums, sort, Locale.ENGLISH))

    private val mine = anAlbum("mine", owner = ME)
    private val shared = anAlbum("shared", owner = ALEX)
    private val unknownOwner = anAlbum("unknown", owner = null)

    @Test
    fun ownedAndSharedWithMeSplitTheListByOwner() {
        val all = listOf(mine, shared, unknownOwner)

        assertEquals(listOf("mine", "shared", "unknown"), ids(AlbumListOptions.filter(all, AlbumFilter.ALL, ME)))
        assertEquals(listOf("mine"), ids(AlbumListOptions.filter(all, AlbumFilter.OWNED, ME)))
        assertEquals(listOf("shared"), ids(AlbumListOptions.filter(all, AlbumFilter.SHARED_WITH_ME, ME)))
    }

    @Test
    fun mostRecentPhotoSortsByEndDateAndFallsBackToTheStartDate() {
        val albums = listOf(
            anAlbum("old", end = LocalDate.of(2020, 1, 1)),
            anAlbum("new", end = LocalDate.of(2025, 5, 1)),
            anAlbum("startOnly", start = LocalDate.of(2023, 3, 3)),
        )

        assertEquals(listOf("new", "startOnly", "old"), sort(albums, AlbumSort(AlbumSortKey.RECENT_PHOTO)))
        assertEquals(listOf("old", "startOnly", "new"), sort(albums, AlbumSort(AlbumSortKey.RECENT_PHOTO, descending = false)))
    }

    @Test
    fun albumsWithoutTheSortedPropertyAlwaysComeLastInBothDirections() {
        val albums = listOf(
            anAlbum("empty-b", name = "B"),
            anAlbum("dated", end = LocalDate.of(2024, 1, 1)),
            anAlbum("empty-a", name = "A"),
        )

        assertEquals(listOf("dated", "empty-a", "empty-b"), sort(albums, AlbumSort(AlbumSortKey.RECENT_PHOTO, descending = true)))
        assertEquals(listOf("dated", "empty-a", "empty-b"), sort(albums, AlbumSort(AlbumSortKey.RECENT_PHOTO, descending = false)))
    }

    @Test
    fun namesSortIgnoringCase() {
        val albums = listOf(anAlbum("1", name = "banana"), anAlbum("2", name = "Apple"), anAlbum("3", name = "cherry"))

        assertEquals(listOf("2", "1", "3"), sort(albums, AlbumSort(AlbumSortKey.NAME)))
        assertEquals(listOf("3", "1", "2"), sort(albums, AlbumSort(AlbumSortKey.NAME, descending = true)))
    }

    @Test
    fun itemCountSortsNumericallyAndTiesAreOrderedByName() {
        val albums = listOf(
            anAlbum("ten", name = "Ten", count = 10),
            anAlbum("two", name = "Two", count = 2),
            anAlbum("alsoTwo", name = "Another two", count = 2),
        )

        assertEquals(listOf("ten", "alsoTwo", "two"), sort(albums, AlbumSort(AlbumSortKey.ITEM_COUNT)))
        assertEquals(listOf("alsoTwo", "two", "ten"), sort(albums, AlbumSort(AlbumSortKey.ITEM_COUNT, descending = false)))
    }

    @Test
    fun createdAndModifiedUseTheirOwnTimestamps() {
        val albums = listOf(
            anAlbum("a", created = LocalDateTime.of(2026, 1, 1, 0, 0), updated = LocalDateTime.of(2026, 3, 1, 0, 0)),
            anAlbum("b", created = LocalDateTime.of(2026, 2, 1, 0, 0), updated = LocalDateTime.of(2026, 2, 1, 0, 0)),
            anAlbum("c"),
        )

        assertEquals(listOf("b", "a", "c"), sort(albums, AlbumSort(AlbumSortKey.CREATED)))
        assertEquals(listOf("a", "b", "c"), sort(albums, AlbumSort(AlbumSortKey.MODIFIED)))
    }

    @Test
    fun applyFiltersBeforeSorting() {
        val albums = listOf(
            anAlbum("theirs", owner = ALEX, name = "A", count = 99),
            anAlbum("small", owner = ME, name = "S", count = 1),
            anAlbum("big", owner = ME, name = "B", count = 5),
        )

        val result = AlbumListOptions.apply(albums, AlbumFilter.OWNED, AlbumSort(AlbumSortKey.ITEM_COUNT), ME, Locale.ENGLISH)

        assertEquals(listOf("big", "small"), ids(result))
    }
}
