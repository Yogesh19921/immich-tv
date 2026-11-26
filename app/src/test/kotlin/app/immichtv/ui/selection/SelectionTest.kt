package app.immichtv.ui.selection

import app.immichtv.core.data.AssetItem
import app.immichtv.ui.viewer.ViewerContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionTest {

    private fun item(id: String, favorite: Boolean = false, owner: String? = "me", stack: String? = null) =
        AssetItem(id, isVideo = false, isFavorite = favorite, ownerId = owner, stackId = stack)

    @Test
    fun selectionModeStartsWithTheFirstPickAndEndsWithTheLast() {
        val s = SelectionState()
        assertFalse(s.active)

        s.toggle(item("a"))
        s.toggle(item("b"))
        assertTrue(s.active)
        assertEquals(2, s.count)

        s.toggle(item("a"))
        assertTrue(s.active)
        s.toggle(item("b"))
        assertFalse(s.active)
    }

    @Test
    fun theSelectionRemembersTheItemsNotOnlyTheirIds() {
        val s = SelectionState()
        val a = item("a", favorite = true)

        s.select(a)

        assertEquals(listOf(a), s.items())
        assertTrue(s.isSelected("a"))
        assertFalse(s.isSelected("b"))
    }

    @Test
    fun clearAndRemoveDropPicks() {
        val s = SelectionState()
        s.selectAll(listOf(item("a"), item("b"), item("c")))

        s.remove(setOf("a", "zzz"))
        assertEquals(setOf("b", "c"), s.items().map { it.id }.toSet())

        s.clear()
        assertFalse(s.active)
    }

    @Test
    fun theFavoriteActionFollowsWhatIsPicked() {
        val mixed = listOf(item("a", favorite = true), item("b"))
        val allFavorite = listOf(item("a", favorite = true), item("b", favorite = true))

        assertEquals(BulkAction.FAVORITE, bulkActionsFor(ViewerContext.Library, mixed).first())
        assertEquals(BulkAction.UNFAVORITE, bulkActionsFor(ViewerContext.Library, allFavorite).first())
    }

    @Test
    fun theTrashOnlyRestoresOrDeletesForGood() {
        val actions = bulkActionsFor(ViewerContext.Trash, listOf(item("a")))

        assertEquals(
            listOf(BulkAction.RESTORE, BulkAction.DELETE_PERMANENTLY, BulkAction.SELECT_ALL_LOADED, BulkAction.CLEAR),
            actions,
        )
    }

    @Test
    fun anAlbumCanRemoveFromItselfAndTheArchiveUnarchives() {
        val picks = listOf(item("a"), item("b"))

        val album = bulkActionsFor(ViewerContext.Album("x"), picks)
        assertTrue(BulkAction.REMOVE_FROM_ALBUM in album)
        assertTrue(BulkAction.ARCHIVE in album)

        val archive = bulkActionsFor(ViewerContext.Archive, picks)
        assertTrue(BulkAction.UNARCHIVE in archive)
        assertFalse(BulkAction.ARCHIVE in archive)
        assertFalse(BulkAction.REMOVE_FROM_ALBUM in archive)
    }

    @Test
    fun theLockedFolderMovesPhotosOutAndCannotAddThemToAlbums() {
        val actions = bulkActionsFor(ViewerContext.Locked, listOf(item("a"), item("b")))

        assertTrue(BulkAction.REMOVE_FROM_LOCKED in actions)
        assertFalse(BulkAction.MOVE_TO_LOCKED in actions)
        assertFalse(BulkAction.ADD_TO_ALBUM in actions)
        assertFalse(BulkAction.STACK in actions)
    }

    @Test
    fun stackingNeedsTwoPhotosThatAreNotStackedYet() {
        assertFalse(BulkAction.STACK in bulkActionsFor(ViewerContext.Library, listOf(item("a"))))
        assertTrue(BulkAction.STACK in bulkActionsFor(ViewerContext.Library, listOf(item("a"), item("b"))))
        assertFalse(BulkAction.STACK in bulkActionsFor(ViewerContext.Library, listOf(item("a"), item("b", stack = "s"))))
    }

    @Test
    fun nothingPickedNothingToDo() {
        assertEquals(emptyList<BulkAction>(), bulkActionsFor(ViewerContext.Library, emptyList()))
    }

    @Test
    fun onlyThePhotosOfTheSignedInUserCanBeChanged() {
        val mine = item("a", owner = "me")
        val unknownOwner = item("b", owner = null)
        val partners = item("c", owner = "partner")

        val (owned, others) = splitOwned(listOf(mine, unknownOwner, partners), userId = "me")

        assertEquals(listOf(mine, unknownOwner), owned)
        assertEquals(listOf(partners), others)
    }
}
