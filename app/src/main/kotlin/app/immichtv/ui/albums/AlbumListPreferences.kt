package app.immichtv.ui.albums

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Remembers how the user last sorted and filtered the Albums tab. Values that cannot be read back (a stored name this
 * version does not know) fall back to the defaults.
 */
class AlbumListPreferences(private val prefs: SharedPreferences) {
    private val _sort = MutableStateFlow(readSort())
    private val _filter = MutableStateFlow(readFilter())

    val sort: StateFlow<AlbumSort> = _sort.asStateFlow()
    val filter: StateFlow<AlbumFilter> = _filter.asStateFlow()

    fun setSort(sort: AlbumSort) {
        prefs.edit().putString(KEY_SORT, sort.key.name).putBoolean(KEY_DESCENDING, sort.descending).apply()
        _sort.value = sort
    }

    fun setFilter(filter: AlbumFilter) {
        prefs.edit().putString(KEY_FILTER, filter.name).apply()
        _filter.value = filter
    }

    private fun readSort(): AlbumSort {
        val key = prefs.getString(KEY_SORT, null)?.let { name -> AlbumSortKey.entries.firstOrNull { it.name == name } }
            ?: return AlbumSort()
        return AlbumSort(key, prefs.getBoolean(KEY_DESCENDING, key.defaultDescending))
    }

    private fun readFilter(): AlbumFilter =
        prefs.getString(KEY_FILTER, null)?.let { name -> AlbumFilter.entries.firstOrNull { it.name == name } } ?: AlbumFilter.ALL

    companion object {
        private const val FILE = "immichtv_albums"
        private const val KEY_SORT = "sort_key"
        private const val KEY_DESCENDING = "sort_descending"
        private const val KEY_FILTER = "filter"

        fun from(context: Context): AlbumListPreferences =
            AlbumListPreferences(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))
    }
}

/** The preferences of the Albums tab, read once per composition. */
@Composable
fun rememberAlbumListPreferences(): AlbumListPreferences {
    val context = LocalContext.current
    return remember(context) { AlbumListPreferences.from(context) }
}
