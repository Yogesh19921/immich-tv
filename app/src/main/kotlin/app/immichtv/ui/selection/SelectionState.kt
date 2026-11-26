package app.immichtv.ui.selection

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import app.immichtv.core.data.AssetItem
import app.immichtv.ui.viewer.ViewerContext

/**
 * The photos picked in a grid. Selection mode starts with the first pick and ends when the last pick is removed
 * (or [clear] is called), like in the mobile apps. The picked [AssetItem]s are kept, not only their ids, so the
 * actions know what they act on even after the grid has unloaded those months.
 *
 * Reads are snapshot-aware: a tile that asks [isSelected] is recomposed when its pick changes.
 */
@Stable
class SelectionState {
    private val picked = mutableStateMapOf<String, AssetItem>()

    /** True while at least one photo is picked. */
    val active: Boolean get() = picked.isNotEmpty()

    val count: Int get() = picked.size

    fun isSelected(id: String): Boolean = picked.containsKey(id)

    /** Picks [item], or un-picks it when it is picked already. */
    fun toggle(item: AssetItem) {
        if (picked.remove(item.id) == null) picked[item.id] = item
    }

    fun select(item: AssetItem) {
        picked[item.id] = item
    }

    fun selectAll(items: List<AssetItem>) {
        items.forEach { picked[it.id] = it }
    }

    fun clear() {
        picked.clear()
    }

    /** The picked photos in no particular order. */
    fun items(): List<AssetItem> = picked.values.toList()

    /** Drops picks that are no longer wanted (for example photos that were deleted). */
    fun remove(ids: Set<String>) {
        ids.forEach { picked.remove(it) }
    }
}

/** What the user can do with the picked photos. */
enum class BulkAction {
    FAVORITE,
    UNFAVORITE,
    ADD_TO_ALBUM,
    REMOVE_FROM_ALBUM,
    ADD_TAG,
    STACK,
    ARCHIVE,
    UNARCHIVE,
    MOVE_TO_LOCKED,
    REMOVE_FROM_LOCKED,
    TRASH,
    RESTORE,
    DELETE_PERMANENTLY,
    SELECT_ALL_LOADED,
    CLEAR,
}

/**
 * The actions offered for [selected] when the photos are listed in [context], in the order they are shown.
 * Which ones make sense depends on where the photos are: the trash can only restore or delete for good, an album can
 * also remove from itself, the locked folder moves photos out instead of in, and so on.
 */
fun bulkActionsFor(context: ViewerContext, selected: List<AssetItem>): List<BulkAction> {
    if (selected.isEmpty()) return emptyList()
    if (context == ViewerContext.Trash) {
        return listOf(BulkAction.RESTORE, BulkAction.DELETE_PERMANENTLY, BulkAction.SELECT_ALL_LOADED, BulkAction.CLEAR)
    }
    return buildList {
        add(if (selected.all { it.isFavorite }) BulkAction.UNFAVORITE else BulkAction.FAVORITE)
        if (context != ViewerContext.Locked) add(BulkAction.ADD_TO_ALBUM)
        if (context is ViewerContext.Album) add(BulkAction.REMOVE_FROM_ALBUM)
        add(BulkAction.ADD_TAG)
        // Stacking one photo makes no sense, and photos that are stacked already cannot be stacked again.
        if (selected.size >= 2 && selected.none { it.stackId != null } && context != ViewerContext.Locked) add(BulkAction.STACK)
        when (context) {
            ViewerContext.Archive -> {
                add(BulkAction.UNARCHIVE)
                add(BulkAction.MOVE_TO_LOCKED)
            }
            ViewerContext.Locked -> add(BulkAction.REMOVE_FROM_LOCKED)
            else -> {
                add(BulkAction.ARCHIVE)
                add(BulkAction.MOVE_TO_LOCKED)
            }
        }
        add(BulkAction.TRASH)
        add(BulkAction.SELECT_ALL_LOADED)
        add(BulkAction.CLEAR)
    }
}

/** Splits [items] into the ones the signed-in user owns (the only ones the server lets them change) and the rest. */
fun splitOwned(items: List<AssetItem>, userId: String): Pair<List<AssetItem>, List<AssetItem>> =
    items.partition { it.ownerId == null || it.ownerId == userId }
