package app.immichtv.ui.people

import app.immichtv.R
import app.immichtv.core.data.PersonItem
import app.immichtv.ui.viewer.UiText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class PersonDetailViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private var notified = 0

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(gateway: FakePeopleGateway, id: String = "a") = PersonDetailViewModel(id, gateway) { notified++ }

    private fun <T> TestScope.collect(flow: Flow<T>): List<T> {
        val collected = mutableListOf<T>()
        backgroundScope.launch { flow.toList(collected) }
        return collected
    }

    private fun List<UiText>.ids() = map { it.id }

    @Test
    fun itLoadsThePersonAndTheNumberOfTheirPhotos() {
        val born = LocalDate.of(1990, 5, 17)
        val gateway = FakePeopleGateway(listOf(person("a", "Mia", birthDate = born)), photoCount = 128)

        val state = viewModel(gateway).state.value

        assertEquals(person("a", "Mia", birthDate = born), state.person)
        assertEquals(128, state.photoCount)
        assertFalse(state.failed)
    }

    @Test
    fun withoutACountThePersonStillShows() {
        val gateway = object : PeopleGateway by FakePeopleGateway(listOf(person("a", "Mia"))) {
            override suspend fun photoCount(id: String): Int = throw java.io.IOException("no statistics")
        }

        val state = PersonDetailViewModel("a", gateway) { }.state.value

        assertEquals("Mia", state.person?.name)
        assertNull(state.photoCount)
        assertFalse(state.failed)
    }

    @Test
    fun aPersonThatCannotBeLoadedIsReportedAndCanBeReloaded() {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia"))).apply { failing() }
        val viewModel = viewModel(gateway)
        assertTrue(viewModel.state.value.failed)
        assertNull(viewModel.state.value.person)

        gateway.failing(null)
        viewModel.reload()

        assertEquals("Mia", viewModel.state.value.person?.name)
    }

    @Test
    fun optionsChangeThePersonShownInTheHeaderAtOnce() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia")))
        val viewModel = viewModel(gateway)
        val messages = collect(viewModel.editor.messages)
        gateway.gate = CompletableDeferred()

        viewModel.editor.rename(person("a", "Mia"), "Maya")
        viewModel.editor.setFavorite(person("a", "Mia"), true)

        assertEquals("Maya", viewModel.state.value.person?.name)
        assertTrue(viewModel.state.value.person!!.isFavorite)

        gateway.gate!!.complete(Unit)

        assertEquals(listOf("person a", "photoCount a", "rename a 'Maya'", "favorite a true"), gateway.calls)
        assertEquals(listOf(R.string.people_msg_name_saved, R.string.immich_added_to_favorites), messages.ids())
        assertEquals(2, notified)
    }

    @Test
    fun refusedChangesAreUndone() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia")))
        val viewModel = viewModel(gateway)
        gateway.gate = CompletableDeferred()

        viewModel.editor.rename(person("a", "Mia"), "Maya")
        viewModel.editor.setFavorite(person("a", "Mia"), true)
        gateway.failing()
        gateway.gate!!.complete(Unit)

        assertEquals(person("a", "Mia"), viewModel.state.value.person)
    }

    @Test
    fun mergingThePersonReportsTheTargetAndLeavesTheHeaderAlone() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia"), person("b", "Noah")))
        val viewModel = viewModel(gateway)
        val merges = collect(viewModel.editor.merged)

        viewModel.editor.merge(person("a", "Mia"), person("b", "Noah"))

        assertEquals(listOf(MergeResult(person("a", "Mia"), person("b", "Noah"))), merges)
        assertEquals("a", viewModel.state.value.person?.id)
        assertEquals(1, notified)
    }

    @Test
    fun editsToSomebodyElseDoNotTouchThisPerson() {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia"), person("b", "Noah")))
        val viewModel = viewModel(gateway)

        viewModel.editor.rename(PersonItem("b", "Noah"), "Noel")

        assertEquals("Mia", viewModel.state.value.person?.name)
    }
}
