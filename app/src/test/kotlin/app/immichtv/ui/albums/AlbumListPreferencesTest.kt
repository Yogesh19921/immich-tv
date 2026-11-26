package app.immichtv.ui.albums

import app.immichtv.slideshow.FakeSharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Test

class AlbumListPreferencesTest {
    private val store = FakeSharedPreferences()

    @Test
    fun sortAndFilterSurviveARestart() {
        AlbumListPreferences(store).apply {
            setSort(AlbumSort(AlbumSortKey.NAME, descending = true))
            setFilter(AlbumFilter.SHARED_WITH_ME)
        }

        val reopened = AlbumListPreferences(store)

        assertEquals(AlbumSort(AlbumSortKey.NAME, descending = true), reopened.sort.value)
        assertEquals(AlbumFilter.SHARED_WITH_ME, reopened.filter.value)
    }

    @Test
    fun changesAreVisibleToObserversAtOnce() {
        val preferences = AlbumListPreferences(store)

        preferences.setSort(AlbumSort(AlbumSortKey.ITEM_COUNT, descending = false))
        preferences.setFilter(AlbumFilter.OWNED)

        assertEquals(AlbumSort(AlbumSortKey.ITEM_COUNT, descending = false), preferences.sort.value)
        assertEquals(AlbumFilter.OWNED, preferences.filter.value)
    }

    @Test
    fun storedValuesThisVersionDoesNotKnowFallBackToTheDefaults() {
        store.edit().putString("sort_key", "BY_COLOR").putBoolean("sort_descending", false).putString("filter", "FAVORITES").apply()

        val preferences = AlbumListPreferences(store)

        assertEquals(AlbumSort(), preferences.sort.value)
        assertEquals(AlbumFilter.ALL, preferences.filter.value)
    }
}
