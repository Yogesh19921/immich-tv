package app.immichtv.ui.photos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.core.data.AssetSource
import app.immichtv.core.data.ImmichClient
import app.immichtv.core.data.TimelineFilter
import app.immichtv.core.data.TimelineSource
import app.immichtv.di.AssetSourceRegistry
import kotlinx.coroutines.launch

/** Holds the timeline of all photos and videos shown by [PhotosScreen]. */
class PhotosViewModel(val client: ImmichClient, registry: AssetSourceRegistry) : ViewModel() {

    val source: TimelineSource = client.repository.timeline(
        key = KEY,
        filter = TimelineFilter(withStacked = true, withPartners = true),
        scope = viewModelScope,
    )

    init {
        registry.put(source)
        refresh()
    }

    fun refresh() {
        viewModelScope.launch { source.refresh() }
    }

    companion object {
        const val KEY = "timeline:all"
    }
}
