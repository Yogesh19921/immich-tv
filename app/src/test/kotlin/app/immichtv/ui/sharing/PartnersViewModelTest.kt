package app.immichtv.ui.sharing

import app.immichtv.R
import app.immichtv.core.data.PartnerItem
import app.immichtv.core.data.actions.UserItem
import app.immichtv.ui.common.Load
import app.immichtv.ui.viewer.UiText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class PartnersViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private var timelineChanges = 0

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun partner(id: String, name: String, inTimeline: Boolean = false) = PartnerItem(id, name, "$id@example.com", inTimeline)

    private fun user(id: String, name: String) = UserItem(id, name, "$id@example.com")

    private class FakeBackend(
        var sharedWithMe: List<PartnerItem> = emptyList(),
        var sharedByMe: List<PartnerItem> = emptyList(),
        var users: List<UserItem> = emptyList(),
    ) : PartnersBackend {
        var failure: Exception? = null
        var gate: CompletableDeferred<Unit>? = null
        val timelineRequests = mutableListOf<Pair<String, Boolean>>()
        val added = mutableListOf<String>()
        val removed = mutableListOf<String>()

        override suspend fun sharedWithMe(): List<PartnerItem> {
            failure?.let { throw it }
            return sharedWithMe
        }

        override suspend fun sharedByMe(): List<PartnerItem> {
            failure?.let { throw it }
            return sharedByMe
        }

        override suspend fun users(): List<UserItem> {
            failure?.let { throw it }
            return users
        }

        override suspend fun setInTimeline(userId: String, inTimeline: Boolean) {
            timelineRequests += userId to inTimeline
            gate?.await()
            failure?.let { throw it }
        }

        override suspend fun add(userId: String) {
            failure?.let { throw it }
            added += userId
        }

        override suspend fun remove(userId: String) {
            failure?.let { throw it }
            removed += userId
        }
    }

    private fun TestScope.viewModel(backend: FakeBackend) =
        PartnersViewModel(backend, myUserId = "me", onTimelineChanged = { timelineChanges++ }).also { advanceUntilIdle() }

    private fun TestScope.collect(messages: Flow<UiText>): List<UiText> {
        val seen = mutableListOf<UiText>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { messages.toList(seen) }
        return seen
    }

    private fun PartnersViewModel.data(): PartnersData = (state.value as Load.Loaded).value

    @Test
    fun loadsBothDirectionsSortedByName() = runTest(dispatcher) {
        val viewModel = viewModel(
            FakeBackend(
                sharedWithMe = listOf(partner("z", "Zoe"), partner("a", "alex")),
                sharedByMe = listOf(partner("s", "Sam"), partner("b", "Bea")),
            ),
        )

        assertEquals(listOf("alex", "Zoe"), viewModel.data().sharedWithMe.map { it.name })
        assertEquals(listOf("Bea", "Sam"), viewModel.data().sharedByMe.map { it.name })
    }

    @Test
    fun aFailedLoadCanBeRetried() = runTest(dispatcher) {
        val backend = FakeBackend(sharedWithMe = listOf(partner("a", "Alex"))).apply { failure = IOException("offline") }
        val viewModel = viewModel(backend)
        assertEquals(Load.Failed, viewModel.state.value)

        backend.failure = null
        viewModel.reload()
        advanceUntilIdle()

        assertEquals(listOf("Alex"), viewModel.data().sharedWithMe.map { it.name })
    }

    @Test
    fun showInTimelineChangesAtOnceAndTheTimelineRefreshesWhenTheServerAgrees() = runTest(dispatcher) {
        val backend = FakeBackend(sharedWithMe = listOf(partner("a", "Alex"), partner("b", "Bea"))).apply { gate = CompletableDeferred() }
        val viewModel = viewModel(backend)

        viewModel.setInTimeline(viewModel.data().sharedWithMe[0], inTimeline = true)
        advanceUntilIdle()

        // Shown before the server answered; nothing is refreshed yet.
        assertEquals(listOf(true, false), viewModel.data().sharedWithMe.map { it.inTimeline })
        assertEquals(0, timelineChanges)

        backend.gate!!.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("a" to true), backend.timelineRequests)
        assertEquals(1, timelineChanges)
    }

    @Test
    fun aRefusedTimelineChangeIsUndoneWithAMessage() = runTest(dispatcher) {
        val backend = FakeBackend(sharedWithMe = listOf(partner("a", "Alex", inTimeline = true)))
        val viewModel = viewModel(backend)
        val messages = collect(viewModel.messages)
        backend.gate = CompletableDeferred()

        viewModel.setInTimeline(viewModel.data().sharedWithMe[0], inTimeline = false)
        advanceUntilIdle()
        assertEquals(false, viewModel.data().sharedWithMe[0].inTimeline)
        backend.failure = IOException("boom")
        backend.gate!!.complete(Unit)
        advanceUntilIdle()

        assertEquals(true, viewModel.data().sharedWithMe[0].inTimeline)
        assertEquals(listOf(R.string.action_failed), messages.map { it.id })
        assertEquals(0, timelineChanges)
    }

    @Test
    fun aSecondToggleOfThePartnerWhoseChangeIsStillRunningIsIgnored() = runTest(dispatcher) {
        val backend = FakeBackend(sharedWithMe = listOf(partner("a", "Alex"), partner("b", "Bea"))).apply { gate = CompletableDeferred() }
        val viewModel = viewModel(backend)

        viewModel.setInTimeline(viewModel.data().sharedWithMe[0], inTimeline = true)
        viewModel.setInTimeline(viewModel.data().sharedWithMe[0], inTimeline = false)
        viewModel.setInTimeline(viewModel.data().sharedWithMe[1], inTimeline = true)
        advanceUntilIdle()

        assertEquals(listOf("a" to true, "b" to true), backend.timelineRequests)
    }

    @Test
    fun thePickerOffersEveryoneExceptMeAndThePeopleIAlreadyShareWith() = runTest(dispatcher) {
        val backend = FakeBackend(
            sharedWithMe = listOf(partner("a", "Alex")),
            sharedByMe = listOf(partner("b", "Bea")),
            users = listOf(user("me", "Jane"), user("c", "carl"), user("b", "Bea"), user("a", "Alex"), user("d", "Dora")),
        )
        val viewModel = viewModel(backend)

        viewModel.openPicker()
        advanceUntilIdle()

        assertEquals(PartnersPanel.Picker, viewModel.panel.value)
        // Alex shares with me but I do not share with him, so he can be added.
        assertEquals(listOf("Alex", "carl", "Dora"), (viewModel.candidates.value as Load.Loaded).value.map { it.name })
    }

    @Test
    fun aFailedUserListCanBeRetried() = runTest(dispatcher) {
        val backend = FakeBackend(users = listOf(user("c", "Carl")))
        val viewModel = viewModel(backend)
        backend.failure = IOException("offline")

        viewModel.openPicker()
        advanceUntilIdle()
        assertEquals(Load.Failed, viewModel.candidates.value)

        backend.failure = null
        viewModel.loadCandidates()
        advanceUntilIdle()
        assertEquals(listOf("Carl"), (viewModel.candidates.value as Load.Loaded).value.map { it.name })
    }

    @Test
    fun addingAPartnerListsThemInOrderAndClosesThePicker() = runTest(dispatcher) {
        val backend = FakeBackend(sharedByMe = listOf(partner("s", "Sam")), users = listOf(user("b", "Bea")))
        val viewModel = viewModel(backend)
        viewModel.openPicker()
        advanceUntilIdle()

        viewModel.add(user("b", "Bea"))
        advanceUntilIdle()

        assertEquals(listOf("b"), backend.added)
        assertEquals(listOf("Bea", "Sam"), viewModel.data().sharedByMe.map { it.name })
        assertEquals(PartnersPanel.None, viewModel.panel.value)
    }

    @Test
    fun aRefusedAddKeepsThePickerOpenAndTellsTheUser() = runTest(dispatcher) {
        val backend = FakeBackend(users = listOf(user("b", "Bea")))
        val viewModel = viewModel(backend)
        val messages = collect(viewModel.messages)
        viewModel.openPicker()
        advanceUntilIdle()
        backend.failure = IOException("boom")

        viewModel.add(user("b", "Bea"))
        advanceUntilIdle()

        assertEquals(PartnersPanel.Picker, viewModel.panel.value)
        assertEquals(emptyList<PartnerItem>(), viewModel.data().sharedByMe)
        assertEquals(listOf(R.string.action_failed), messages.map { it.id })
    }

    @Test
    fun removingAPartnerAsksFirstThenStopsSharing() = runTest(dispatcher) {
        val backend = FakeBackend(sharedByMe = listOf(partner("b", "Bea"), partner("s", "Sam")))
        val viewModel = viewModel(backend)

        viewModel.askRemove(viewModel.data().sharedByMe[0])
        assertEquals(PartnersPanel.ConfirmRemove(partner("b", "Bea")), viewModel.panel.value)
        assertEquals(emptyList<String>(), backend.removed)

        viewModel.remove(partner("b", "Bea"))
        advanceUntilIdle()

        assertEquals(listOf("b"), backend.removed)
        assertEquals(listOf("Sam"), viewModel.data().sharedByMe.map { it.name })
        assertEquals(PartnersPanel.None, viewModel.panel.value)
    }

    @Test
    fun aRefusedRemoveKeepsThePartnerAndTellsTheUser() = runTest(dispatcher) {
        val backend = FakeBackend(sharedByMe = listOf(partner("b", "Bea")))
        val viewModel = viewModel(backend)
        val messages = collect(viewModel.messages)
        backend.failure = IOException("boom")

        viewModel.askRemove(partner("b", "Bea"))
        viewModel.remove(partner("b", "Bea"))
        advanceUntilIdle()

        assertEquals(listOf("Bea"), viewModel.data().sharedByMe.map { it.name })
        assertEquals(PartnersPanel.None, viewModel.panel.value)
        assertEquals(listOf(R.string.action_failed), messages.map { it.id })
    }
}
