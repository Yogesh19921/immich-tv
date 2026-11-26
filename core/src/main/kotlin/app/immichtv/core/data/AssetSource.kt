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

    /**
     * Rewrites the cached assets whose id is in [ids] so the UI shows a change (a favorite toggled, ...)
     * without refetching. Assets that are not cached are unaffected; they are correct when fetched.
     */
    fun patch(ids: Set<String>, transform: (AssetItem) -> AssetItem)

    /** Drops cached assets (trashed, archived, removed from the album, ...) from the list without refetching. */
    fun remove(ids: Set<String>)
}

/** An immutable view of an [AssetSource] at one moment. */
interface AssetListSnapshot {
    val total: Int
    val loading: Boolean
    val error: String?

    /** True while [total] is only what has been fetched so far and more pages remain. */
    val hasMore: Boolean get() = false

    fun itemAt(index: Int): AssetItem?
}
