package app.immichtv.ui.trash

import app.immichtv.R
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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class TrashViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val events = mutableListOf<String>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private inner class FakeBackend(var days: Int = 30) : TrashBackend {
        var failure: Exception? = null
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun trashDays(): Int {
            failure?.let { throw it }
            return days
        }

        override suspend fun restoreAll(): Int {
            events += "restoreAll"
            gate?.await()
            failure?.let { throw it }
            return 5
        }

        override suspend fun emptyTrash() {
            events += "emptyTrash"
            gate?.await()
            failure?.let { throw it }
        }
    }

    private fun TestScope.viewModel(backend: FakeBackend) = TrashViewModel(
        backend,
        onTrashChanged = { events += "trashChanged" },
        onRestored = { events += "restored" },
    ).also { advanceUntilIdle() }

    private fun TestScope.collect(messages: Flow<UiText>): List<UiText> {
        val seen = mutableListOf<UiText>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { messages.toList(seen) }
        return seen
    }

    @Test
    fun theServersRetentionIsRead() = runTest(dispatcher) {
        assertEquals(7, viewModel(FakeBackend(days = 7)).trashDays.value)
    }

    @Test
    fun anUnreadableRetentionLeavesTheNoteOut() = runTest(dispatcher) {
        val backend = FakeBackend().apply { failure = IOException("offline") }

        assertNull(viewModel(backend).trashDays.value)
    }

    @Test
    fun restoringEverythingWaitsForTheConfirmationThenRefreshesTheTrashAndTheLibrary() = runTest(dispatcher) {
        val viewModel = viewModel(FakeBackend())
        val messages = collect(viewModel.messages)

        viewModel.ask(TrashRequest.RESTORE_ALL)
        advanceUntilIdle()
        assertEquals(TrashRequest.RESTORE_ALL, viewModel.pending.value)
        assertEquals(emptyList<String>(), events)

        viewModel.confirm()
        advanceUntilIdle()

        assertNull(viewModel.pending.value)
        assertEquals(listOf("restoreAll", "restored", "trashChanged"), events)
        assertEquals(listOf(R.string.viewer_restored), messages.map { it.id })
    }

    @Test
    fun emptyingTheBinRefreshesOnlyTheTrash() = runTest(dispatcher) {
        val viewModel = viewModel(FakeBackend())
        val messages = collect(viewModel.messages)

        viewModel.ask(TrashRequest.EMPTY)
        viewModel.confirm()
        advanceUntilIdle()

        assertEquals(listOf("emptyTrash", "trashChanged"), events)
        assertEquals(listOf(R.string.viewer_deleted), messages.map { it.id })
    }

    @Test
    fun cancellingDoesNothing() = runTest(dispatcher) {
        val viewModel = viewModel(FakeBackend())
        viewModel.ask(TrashRequest.EMPTY)

        viewModel.dismiss()
        viewModel.confirm()
        advanceUntilIdle()

        assertNull(viewModel.pending.value)
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun aRefusedRequestSaysSoAndRefreshesNothing() = runTest(dispatcher) {
        val backend = FakeBackend()
        val viewModel = viewModel(backend)
        val messages = collect(viewModel.messages)
        backend.failure = IOException("boom")

        viewModel.ask(TrashRequest.RESTORE_ALL)
        viewModel.confirm()
        advanceUntilIdle()
        viewModel.ask(TrashRequest.EMPTY)
        viewModel.confirm()
        advanceUntilIdle()

        assertEquals(listOf("restoreAll", "emptyTrash"), events)
        assertEquals(
            listOf(R.string.immich_errors_unable_to_restore_assets, R.string.immich_errors_unable_to_empty_trash),
            messages.map { it.id },
        )
    }

    @Test
    fun nothingNewIsAskedOrConfirmedWhileARequestRuns() = runTest(dispatcher) {
        val backend = FakeBackend().apply { gate = CompletableDeferred() }
        val viewModel = viewModel(backend)

        viewModel.ask(TrashRequest.EMPTY)
        viewModel.confirm()
        advanceUntilIdle()
        viewModel.ask(TrashRequest.RESTORE_ALL)
        viewModel.confirm()
        advanceUntilIdle()
        assertNull(viewModel.pending.value)
        assertEquals(listOf("emptyTrash"), events)

        backend.gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("emptyTrash", "trashChanged"), events)

        // Idle again: the next request goes through.
        viewModel.ask(TrashRequest.RESTORE_ALL)
        assertEquals(TrashRequest.RESTORE_ALL, viewModel.pending.value)
    }
}
