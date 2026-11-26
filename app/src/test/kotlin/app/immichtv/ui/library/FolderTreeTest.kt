package app.immichtv.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderTreeTest {

    private val paths = listOf(
        "Photos/2024/Berlin",
        "Photos/2024/Paris",
        "Photos/2023",
        "photos/Archive",
        "Videos",
        "/Leading/Slash",
    )

    @Test
    fun rootShowsTheFirstSegmentsSortedIgnoringCase() {
        // "Photos" and "photos" are different folders on a case-sensitive file system, but must both be listed.
        assertEquals(listOf("Leading", "Photos", "photos", "Videos"), FolderTree.children(paths, ""))
    }

    @Test
    fun aFolderShowsOnlyItsDirectSubfolders() {
        assertEquals(listOf("2023", "2024"), FolderTree.children(paths, "Photos"))
        assertEquals(listOf("Berlin", "Paris"), FolderTree.children(paths, "Photos/2024"))
    }

    @Test
    fun aLeafFolderHasNoChildren() {
        assertEquals(emptyList<String>(), FolderTree.children(paths, "Photos/2024/Berlin"))
        assertEquals(emptyList<String>(), FolderTree.children(paths, "Videos"))
    }

    @Test
    fun anUnknownParentHasNoChildren() {
        assertEquals(emptyList<String>(), FolderTree.children(paths, "Nope"))
    }

    @Test
    fun leadingAndDoubleSlashesDoNotCreateEmptyFolders() {
        assertEquals(listOf("Slash"), FolderTree.children(paths, "/Leading"))
        assertEquals(listOf("b"), FolderTree.children(listOf("a//b"), "a"))
    }

    @Test
    fun duplicatePathsListAFolderOnce() {
        assertEquals(listOf("x"), FolderTree.children(listOf("p/x", "p/x", "p/x/y"), "p"))
    }
}
