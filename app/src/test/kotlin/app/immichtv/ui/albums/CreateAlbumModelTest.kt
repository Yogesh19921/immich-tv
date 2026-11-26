package app.immichtv.ui.albums

import app.immichtv.core.data.AlbumItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CreateAlbumModelTest {
    private val scope = TestScope(UnconfinedTestDispatcher())
    private val gateway = FakeGateway()
    private val created = mutableListOf<AlbumItem>()
    private val model = CreateAlbumModel(scope, gateway) { created += it }

    @Test
    fun createsTheAlbumTellsOtherScreensAndHandsItOver() {
        model.setName("  Summer 2026 ")
        model.setDescription(" Beach days ")

        model.create(fallbackName = "Unnamed")

        assertEquals(listOf("createAlbum(Summer 2026|Beach days)"), gateway.calls)
        assertEquals(1, gateway.notified)
        assertEquals(listOf("Summer 2026"), created.map { it.name })
        assertTrue("the panel is closing, so a second tap must not create another album", model.state.value.busy)
    }

    @Test
    fun aBlankNameBecomesTheFallbackAndABlankDescriptionIsLeftOut() {
        model.setName("   ")
        model.setDescription("")

        model.create(fallbackName = "Unnamed Album")

        assertEquals(listOf("createAlbum(Unnamed Album|null)"), gateway.calls)
    }

    @Test
    fun tappingCreateTwiceCreatesOneAlbum() {
        val held = CompletableDeferred<Unit>().also { gateway.gate = it }
        model.setName("Trip")

        model.create("Unnamed")
        model.create("Unnamed")
        held.complete(Unit)

        assertEquals(1, gateway.calls.count { it.startsWith("createAlbum") })
        assertEquals(1, created.size)
    }

    @Test
    fun aFailureKeepsWhatWasTypedAndAllowsAnotherTry() {
        gateway.failing += "createAlbum"
        model.setName("Trip")

        model.create("Unnamed")

        assertTrue(model.state.value.failed)
        assertFalse(model.state.value.busy)
        assertEquals("Trip", model.state.value.name)
        assertEquals(0, gateway.notified)
        assertTrue(created.isEmpty())

        gateway.failing.clear()
        model.create("Unnamed")

        assertFalse(model.state.value.failed)
        assertEquals(listOf("Trip"), created.map { it.name })
    }

    @Test
    fun typingClearsTheErrorMessage() {
        gateway.failing += "createAlbum"
        model.create("Unnamed")
        assertTrue(model.state.value.failed)

        model.setName("T")

        assertFalse(model.state.value.failed)
        assertNull(created.firstOrNull())
    }
}
