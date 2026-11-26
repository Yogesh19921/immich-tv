package app.immichtv.core.data

import kotlinx.coroutines.flow.StateFlow

/**
 * A scrollable list of assets shown in a grid and in the full-screen viewer. Implementations load
 * lazily: [AssetListSnapshot.itemAt] returns null for items that have not been fetched yet, and
 * [ensure] asks the source to fetch whatever is needed to display the given index range.
 */
interface AssetSource {
    /** Stable id used to hand the same source from a grid to the viewer. */
    val key: String
    val snapshot: StateFlow<AssetListSnapshot>
    fun ensure(from: Int, to: Int)
    suspend fun refresh()
}

/** An immutable view of an [AssetSource] at one moment. */
interface AssetListSnapshot {
    val total: Int
    val loading: Boolean
    val error: String?
    fun itemAt(index: Int): AssetItem?
}
