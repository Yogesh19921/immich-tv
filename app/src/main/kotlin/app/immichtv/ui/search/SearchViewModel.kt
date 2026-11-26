package app.immichtv.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.core.data.AssetSource
import app.immichtv.di.AppSettings
import app.immichtv.di.AssetSourceRegistry
import app.immichtv.di.SessionServices
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Runs searches: natural-language (CLIP) search when the server has smart search enabled, otherwise
 * a metadata search on file name, description and place.
 */
class SearchViewModel(
    private val services: SessionServices,
    private val registry: AssetSourceRegistry,
    private val settings: AppSettings,
) : ViewModel() {

    private var counter = 0

    private val _results = MutableStateFlow<AssetSource?>(null)

    /** The source of the latest search, or null before the first one. */
    val results: StateFlow<AssetSource?> = _results.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    fun setQuery(value: String) {
        _query.value = value
    }

    fun submit(text: String = _query.value) {
        val q = text.trim()
        if (q.isEmpty()) return
        _query.value = q
        settings.addRecentSearch(q)
        val key = "search:${counter++}"
        val repo = services.repository
        val smart = services.capabilities.value.smartSearch
        val source = if (smart) {
            repo.smartSearch(key, q, viewModelScope)
        } else {
            repo.metadataSearch(key, viewModelScope) { it.copy(originalFileName = q) }
        }
        registry.put(source)
        _results.value = source
        viewModelScope.launch { source.refresh() }
    }

    fun retry() {
        viewModelScope.launch { _results.value?.refresh() }
    }
}
