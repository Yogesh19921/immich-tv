package app.immichtv.ui.albums

import app.immichtv.core.data.AlbumItem
import app.immichtv.ui.common.Load
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AlbumsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val gateway = FakeGateway().apply {
        albums["a"] = anAlbum("a")
        albums["b"] = anAlbum("b")
    }

    private fun idsOf(state: Load<List<AlbumItem>>) = (state as Load.Loaded).value.map { it.id }

    @Test
    fun loadsTheAlbumsWhenCreated() {
        val viewModel = AlbumsViewModel(gateway)

        assertEquals(listOf("a", "b"), idsOf(viewModel.state.value))
    }

    @Test
    fun aFailedLoadCanBeRetried() {
        gateway.failing += "albums"
        val viewModel = AlbumsViewModel(gateway)
        assertEquals(Load.Failed, viewModel.state.value)

        gateway.failing -= "albums"
        viewModel.reload()

        assertEquals(listOf("a", "b"), idsOf(viewModel.state.value))
    }

    @Test
    fun retryingShowsTheSpinnerAgain() {
        val viewModel = AlbumsViewModel(gateway)
        val held = CompletableDeferred<Unit>().also { gateway.gate = it }

        viewModel.reload()

        assertEquals(Load.Loading, viewModel.state.value)
        held.complete(Unit)
        assertEquals(listOf("a", "b"), idsOf(viewModel.state.value))
    }

    @Test
    fun aChangeElsewhereRefreshesTheListWithoutTheSpinner() {
        val viewModel = AlbumsViewModel(gateway)
        gateway.albums["c"] = anAlbum("c")
        val held = CompletableDeferred<Unit>().also { gateway.gate = it }

        gateway.changes.tryEmit(Unit)

        assertTrue("the old list stays on screen while refreshing", viewModel.state.value is Load.Loaded)
        assertEquals(listOf("a", "b"), idsOf(viewModel.state.value))
        held.complete(Unit)
        assertEquals(listOf("a", "b", "c"), idsOf(viewModel.state.value))
    }

    @Test
    fun aQuietRefreshThatFailsKeepsTheList() {
        val viewModel = AlbumsViewModel(gateway)
        gateway.failing += "albums"

        gateway.changes.tryEmit(Unit)

        assertEquals(listOf("a", "b"), idsOf(viewModel.state.value))
    }
}
