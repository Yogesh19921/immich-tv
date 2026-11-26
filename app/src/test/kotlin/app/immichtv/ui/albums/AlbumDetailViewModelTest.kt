package app.immichtv.ui.albums

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AlbumDetailViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val gateway = FakeGateway().apply {
        albums["alb"] = anAlbum("alb", name = "Holiday", members = listOf(member(ALEX)))
    }

    @Test
    fun loadsTheAlbumAndCanLoadItAgainAfterAFailure() {
        gateway.failing += "album"
        val viewModel = AlbumDetailViewModel("alb", gateway)
        assertNull(viewModel.album.value)

        gateway.failing.clear()
        viewModel.reload()

        assertEquals("Holiday", viewModel.album.value?.name)
    }

    @Test
    fun theOptionsAndCommentsPanelsOpenAndClose() {
        val viewModel = AlbumDetailViewModel("alb", gateway)
        assertEquals(AlbumDetailPanel.NONE, viewModel.panel.value)

        viewModel.open(AlbumDetailPanel.COMMENTS)
        assertEquals(AlbumDetailPanel.COMMENTS, viewModel.panel.value)
        viewModel.open(AlbumDetailPanel.OPTIONS)
        assertEquals(AlbumDetailPanel.OPTIONS, viewModel.panel.value)
        viewModel.closePanel()

        assertEquals(AlbumDetailPanel.NONE, viewModel.panel.value)
    }

    @Test
    fun anAlbumChangedByTheOptionsPanelReplacesTheLoadedOne() {
        val viewModel = AlbumDetailViewModel("alb", gateway)

        viewModel.onAlbumChanged(viewModel.album.value!!.copy(name = "Renamed"))

        assertEquals("Renamed", viewModel.album.value?.name)
    }

    @Test
    fun commentsNeedASharedAlbumWithActivitySwitchedOn() {
        assertTrue(anAlbum("a", members = listOf(member(ALEX)), activity = true).hasActivity)
        assertFalse(anAlbum("b", members = listOf(member(ALEX)), activity = false).hasActivity)
        assertFalse(anAlbum("c", members = emptyList(), activity = true).hasActivity)
    }

    @Test
    fun theViewerOffersCommentsOnSharedAlbumsAndTheCoverOnlyToTheOwner() {
        val mine = anAlbum("a", members = listOf(member(ALEX)))
        val theirs = anAlbum("b", owner = ALEX, members = listOf(member(ME)))
        val unshared = anAlbum("c")

        assertEquals(AlbumViewerOptions(comments = true, setCover = true), AlbumViewerOptions.of(mine, ME))
        assertEquals(AlbumViewerOptions(comments = true, setCover = false), AlbumViewerOptions.of(theirs, ME))
        assertEquals(AlbumViewerOptions(comments = false, setCover = true), AlbumViewerOptions.of(unshared, ME))
    }
}
