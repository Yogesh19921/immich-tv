package app.immichtv.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

class ViewerContextTest {

    @Test
    fun theViewerKnowsWhereItsPhotosComeFrom() {
        assertEquals(ViewerContext.Favorites, ViewerContext.fromSourceKey("collection:favorites"))
        assertEquals(ViewerContext.Trash, ViewerContext.fromSourceKey("collection:trash"))
        assertEquals(ViewerContext.Archive, ViewerContext.fromSourceKey("collection:archive"))
        assertEquals(ViewerContext.Locked, ViewerContext.fromSourceKey(ViewerContext.LOCKED_KEY))
        assertEquals(ViewerContext.Album("abc-123"), ViewerContext.fromSourceKey("collection:album:abc-123"))
    }

    @Test
    fun everythingElseIsTheLibrary() {
        listOf("timeline:all", "collection:recent", "collection:person:p1", "search:3", "memory:m1", "stack:s1").forEach {
            assertEquals(it, ViewerContext.Library, ViewerContext.fromSourceKey(it))
        }
    }
}
