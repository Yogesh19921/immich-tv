package app.immichtv.ui.people

import app.immichtv.R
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NamePeopleViewModelTest {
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

    private val people = listOf(person("a"), person("b", "Mia"), person("h", hidden = true), person("c"), person("d"))

    private fun viewModel(gateway: FakePeopleGateway) = NamePeopleViewModel(gateway) { notified++ }

    private fun NamePeopleViewModel.queue() = (state.value as NamePeopleViewModel.State.Ready).queue

    private fun NamePeopleViewModel.currentId() = queue().current?.id

    private fun <T> TestScope.collect(flow: Flow<T>): List<T> {
        val collected = mutableListOf<T>()
        backgroundScope.launch { flow.toList(collected) }
        return collected
    }

    @Test
    fun itStartsWithTheUnnamedPeopleWhoAreNotHidden() {
        val viewModel = viewModel(FakePeopleGateway(people))

        assertEquals(listOf("a", "c", "d"), viewModel.queue().people.map { it.id })
        assertEquals("a", viewModel.currentId())
    }

    @Test
    fun aFailedLoadCanBeRetried() {
        val gateway = FakePeopleGateway(people).apply { failing() }
        val viewModel = viewModel(gateway)
        assertEquals(NamePeopleViewModel.State.Failed, viewModel.state.value)

        gateway.failing(null)
        viewModel.load()

        assertEquals("a", viewModel.currentId())
    }

    @Test
    fun aNameIsSavedAndTheNextPersonComesUp() {
        val gateway = FakePeopleGateway(people)
        val viewModel = viewModel(gateway)

        viewModel.next("  Noah ")

        assertEquals("rename a 'Noah'", gateway.calls.last())
        assertEquals("c", viewModel.currentId())
        assertEquals(mapOf("a" to "Noah"), viewModel.queue().names)
    }

    @Test
    fun theNameIsOnlyShownAsGivenOnceTheServerAcceptedIt() {
        val gateway = FakePeopleGateway(people)
        val viewModel = viewModel(gateway)
        gateway.gate = CompletableDeferred()

        viewModel.next("Noah")

        val saving = viewModel.state.value as NamePeopleViewModel.State.Ready
        assertTrue(saving.saving)
        assertEquals("a", saving.queue.current?.id)
        assertTrue(saving.queue.names.isEmpty())

        gateway.gate!!.complete(Unit)

        assertEquals("c", viewModel.currentId())
        assertEquals(false, (viewModel.state.value as NamePeopleViewModel.State.Ready).saving)
    }

    @Test
    fun aSecondNameWhileSavingIsIgnored() {
        val gateway = FakePeopleGateway(people)
        val viewModel = viewModel(gateway)
        gateway.gate = CompletableDeferred()

        viewModel.next("Noah")
        viewModel.next("Noel")
        viewModel.skip()
        viewModel.back()
        gateway.gate!!.complete(Unit)

        assertEquals(listOf("allPeople", "rename a 'Noah'"), gateway.calls)
        assertEquals("c", viewModel.currentId())
    }

    @Test
    fun aRefusedNameKeepsThePersonAndSaysSo() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(people)
        val viewModel = viewModel(gateway)
        val messages: List<UiText> = collect(viewModel.messages)
        gateway.failing()

        viewModel.next("Noah")

        assertEquals("a", viewModel.currentId())
        assertEquals(false, (viewModel.state.value as NamePeopleViewModel.State.Ready).saving)
        assertEquals(listOf(R.string.action_failed), messages.map { it.id })

        gateway.failing(null)
        viewModel.next("Noah")
        assertEquals("c", viewModel.currentId())
    }

    @Test
    fun anEmptyNameOnlyMovesOn() {
        val gateway = FakePeopleGateway(people)
        val viewModel = viewModel(gateway)

        viewModel.next("   ")

        assertEquals(listOf("allPeople"), gateway.calls)
        assertEquals("c", viewModel.currentId())
        assertTrue(viewModel.queue().names.isEmpty())
    }

    @Test
    fun skippingAndGoingBackStepThroughTheQueue() {
        val viewModel = viewModel(FakePeopleGateway(people))

        viewModel.skip()
        viewModel.skip()
        assertEquals("d", viewModel.currentId())
        viewModel.back()
        assertEquals("c", viewModel.currentId())
    }

    @Test
    fun goingBackAndConfirmingTheSameNameSavesNothingAgain() {
        val gateway = FakePeopleGateway(people)
        val viewModel = viewModel(gateway)
        viewModel.next("Noah")
        viewModel.back()
        assertEquals("Noah", viewModel.queue().nameOfCurrent())

        viewModel.next("Noah")
        assertEquals(listOf("allPeople", "rename a 'Noah'"), gateway.calls)
        assertEquals("c", viewModel.currentId())

        viewModel.back()
        viewModel.next("Noel")
        assertEquals("rename a 'Noel'", gateway.calls.last())
    }

    @Test
    fun theQueueIsFinishedAfterTheLastPerson() {
        val viewModel = viewModel(FakePeopleGateway(listOf(person("a"))))

        viewModel.next("Noah")

        assertTrue(viewModel.queue().isFinished)
        assertEquals(1, viewModel.queue().namedCount)
    }

    @Test
    fun otherScreensAreToldOnceWhenTheFlowEndsAndOnlyIfSomebodyWasNamed() {
        val gateway = FakePeopleGateway(people)
        val viewModel = viewModel(gateway)

        viewModel.skip()
        viewModel.finish()
        assertEquals(0, notified)

        viewModel.next("Noah")
        viewModel.next("Noel")
        assertEquals("not after every name", 0, notified)

        viewModel.finish()
        viewModel.finish()
        assertEquals(1, notified)
    }
}
