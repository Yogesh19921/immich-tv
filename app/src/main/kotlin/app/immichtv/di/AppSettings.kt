package app.immichtv.di

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Small SharedPreferences-backed app settings exposed as [StateFlow]s so the UI reacts to changes. */
class AppSettings(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("immichtv_settings", Context.MODE_PRIVATE)

    private val _gridColumns = MutableStateFlow(prefs.getInt(KEY_GRID_COLUMNS, DEFAULT_COLUMNS).coerceIn(MIN_COLUMNS, MAX_COLUMNS))

    /** Number of photo tiles per row (Amazon Photos uses 8 on a 1080p TV). */
    val gridColumns: StateFlow<Int> = _gridColumns.asStateFlow()

    fun setGridColumns(value: Int) {
        val v = value.coerceIn(MIN_COLUMNS, MAX_COLUMNS)
        prefs.edit().putInt(KEY_GRID_COLUMNS, v).apply()
        _gridColumns.value = v
    }

    private val _fullQualityPhotos = MutableStateFlow(prefs.getBoolean(KEY_FULL_QUALITY, false))

    /** Load the full-size rendition in the viewer instead of the 1440 px preview. */
    val fullQualityPhotos: StateFlow<Boolean> = _fullQualityPhotos.asStateFlow()

    fun setFullQualityPhotos(value: Boolean) {
        prefs.edit().putBoolean(KEY_FULL_QUALITY, value).apply()
        _fullQualityPhotos.value = value
    }

    private val _compatVideo = MutableStateFlow(prefs.getBoolean(KEY_COMPAT_VIDEO, false))

    /**
     * Draw every video inside the app's own window (a TextureView) instead of a hardware video layer (a SurfaceView).
     * Vertical videos always are (see `PlayerScreen`); this is the way out when other videos look wrong on a TV too.
     */
    val compatVideo: StateFlow<Boolean> = _compatVideo.asStateFlow()

    fun setCompatVideo(value: Boolean) {
        prefs.edit().putBoolean(KEY_COMPAT_VIDEO, value).apply()
        _compatVideo.value = value
    }

    private val _showPartners = MutableStateFlow(prefs.getBoolean(KEY_SHOW_PARTNERS, true))

    /** Include partners' photos in the main timeline. */
    val showPartnerPhotos: StateFlow<Boolean> = _showPartners.asStateFlow()

    fun setShowPartnerPhotos(value: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_PARTNERS, value).apply()
        _showPartners.value = value
    }

    private val _recentSearches = MutableStateFlow(
        prefs.getString(KEY_RECENT_SEARCHES, "").orEmpty().split('\n').filter { it.isNotBlank() },
    )

    /** The last searches, newest first. */
    val recentSearches: StateFlow<List<String>> = _recentSearches.asStateFlow()

    fun addRecentSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val updated = (listOf(q) + _recentSearches.value.filterNot { it.equals(q, ignoreCase = true) }).take(MAX_RECENT_SEARCHES)
        prefs.edit().putString(KEY_RECENT_SEARCHES, updated.joinToString("\n")).apply()
        _recentSearches.value = updated
    }

    fun clearRecentSearches() {
        prefs.edit().remove(KEY_RECENT_SEARCHES).apply()
        _recentSearches.value = emptyList()
    }

    companion object {
        const val MIN_COLUMNS = 5
        const val MAX_COLUMNS = 10
        const val DEFAULT_COLUMNS = 8
        private const val MAX_RECENT_SEARCHES = 8
        private const val KEY_GRID_COLUMNS = "grid_columns"
        private const val KEY_FULL_QUALITY = "full_quality_photos"
        private const val KEY_SHOW_PARTNERS = "show_partner_photos"
        private const val KEY_COMPAT_VIDEO = "compat_video"
        private const val KEY_RECENT_SEARCHES = "recent_searches"
    }
}
