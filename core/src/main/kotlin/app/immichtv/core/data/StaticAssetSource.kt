package app.immichtv.core.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A fixed list of assets (a memory, the favorites row on the home screen, ...) as an [AssetSource]. */
class StaticAssetSource(override val key: String, items: List<AssetItem>) : AssetSource {

    private class Snapshot(val items: List<AssetItem>) : AssetListSnapshot {
        override val total: Int get() = items.size
        override val loading: Boolean get() = false
        override val error: String? get() = null
        override fun itemAt(index: Int): AssetItem? = items.getOrNull(index)
    }

    private val state = MutableStateFlow(Snapshot(items))
    override val snapshot: StateFlow<AssetListSnapshot> get() = stateFlow
    private val stateFlow: StateFlow<Snapshot> = state.asStateFlow()

    override fun ensure(from: Int, to: Int) = Unit

    override suspend fun refresh() = Unit

    override fun patch(ids: Set<String>, transform: (AssetItem) -> AssetItem) {
        state.update { s -> Snapshot(s.items.map { if (it.id in ids) transform(it) else it }) }
    }

    override fun remove(ids: Set<String>) {
        state.update { s -> Snapshot(s.items.filterNot { it.id in ids }) }
    }
}
