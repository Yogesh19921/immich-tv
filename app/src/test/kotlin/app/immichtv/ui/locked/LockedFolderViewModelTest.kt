package app.immichtv.ui.locked

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import app.immichtv.core.data.AssetItem
import app.immichtv.core.data.AssetListSnapshot
import app.immichtv.core.data.AssetSource
import app.immichtv.core.data.actions.AuthState
import app.immichtv.di.AssetSourceRegistry
import app.immichtv.ui.viewer.ViewerContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/**
 * An open folder keeps a watcher waiting for the server's session window, which would keep the test clock running for
 * ever when `runTest` finishes: every test goes through [lockedTest], which clears the view models at its end, and moves
 * the clock itself with `advanceTimeBy` and `runCurrent` (never `advanceUntilIdle`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LockedFolderViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val registry = AssetSourceRegistry()
    private val source = FakeSource(ViewerContext.LOCKED_KEY)
    private val stores = mutableListOf<ViewModelStore>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeSource(override val key: String) : AssetSource {
        var refreshes = 0

        override val snapshot: StateFlow<AssetListSnapshot> = MutableStateFlow(
            object : AssetListSnapshot {
                override val total = 3
                override val loading = false
                override val error: String? = null
                override fun itemAt(index: Int): AssetItem? = null
            },
        )

        override fun ensure(from: Int, to: Int) = Unit

        override suspend fun refresh() {
            refreshes++
        }

        override fun patch(ids: Set<String>, transform: (AssetItem) -> AssetItem) = Unit

        override fun remove(ids: Set<String>) = Unit
    }

    /** A server with one user: PIN, whether this session is open, and a record of what it was asked. */
    private class FakeBackend(var hasPin: Boolean = true, var elevated: Boolean = false, var pin: String = "123456") : LockedFolderBackend {
        var statusFailure: Exception? = null
        var unlockFailure: Exception? = null
        var setupFailure: Exception? = null
        var statusCalls = 0
        val unlockAttempts = mutableListOf<String>()
        val pinsSetUp = mutableListOf<String>()
        var locks = 0

        override suspend fun authStatus(): AuthState {
            statusCalls++
            statusFailure?.let { throw it }
            return AuthState(hasPin = hasPin, isElevated = elevated)
        }

        override suspend fun unlockWithPin(pin: String): Boolean {
            unlockAttempts += pin
            unlockFailure?.let { throw it }
            elevated = hasPin && pin == this.pin
            return elevated
        }

        override suspend fun setupPinCode(pin: String) {
            pinsSetUp += pin
            setupFailure?.let { throw it }
            hasPin = true
            this.pin = pin
        }

        override suspend fun lock() {
            locks++
            elevated = false
        }
    }

    private fun lockedTest(body: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            body()
        } finally {
            stores.forEach { it.clear() }
            stores.clear()
        }
    }

    /** A view model as the screen has it: in a store that the test (or [lockedTest]) clears when the screen is left. */
    private fun TestScope.viewModel(backend: FakeBackend): LockedFolderViewModel {
        val store = ViewModelStore().also { stores += it }
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                LockedFolderViewModel(backend, registry, { source }, CoroutineScope(SupervisorJob() + dispatcher)) as T
        }
        return ViewModelProvider(store, factory)[LockedFolderViewModel::class.java].also { runCurrent() }
    }

    private fun LockedFolderViewModel.type(digits: String) = digits.forEach { onDigit(it) }

    private val LockedFolderViewModel.pad get() = state.value as LockedFolderState.Pad

    @Test
    fun anAlreadyOpenFolderShowsItsPhotosAndRegistersThemForTheViewer() = lockedTest {
        val viewModel = viewModel(FakeBackend(elevated = true))

        assertEquals(LockedFolderState.Unlocked(source), viewModel.state.value)
        assertSame(source, registry.get(ViewerContext.LOCKED_KEY))
        assertEquals(1, source.refreshes)
    }

    @Test
    fun aClosedFolderAsksForThePin() = lockedTest {
        val viewModel = viewModel(FakeBackend())

        assertEquals(LockedFolderState.Pad(PadMode.UNLOCK), viewModel.state.value)
        assertEquals(null, registry.get(ViewerContext.LOCKED_KEY))
    }

    @Test
    fun withoutAPinTheUserChoosesOne() = lockedTest {
        val viewModel = viewModel(FakeBackend(hasPin = false))

        assertEquals(LockedFolderState.Pad(PadMode.CREATE), viewModel.state.value)
    }

    @Test
    fun aServerThatCannotBeAskedShowsAnErrorThatRetryClears() = lockedTest {
        val backend = FakeBackend().apply { statusFailure = IOException("offline") }
        val viewModel = viewModel(backend)
        assertEquals(LockedFolderState.Failed, viewModel.state.value)

        backend.statusFailure = null
        viewModel.load()
        assertEquals(LockedFolderState.Loading, viewModel.state.value)
        runCurrent()

        assertEquals(LockedFolderState.Pad(PadMode.UNLOCK), viewModel.state.value)
    }

    @Test
    fun sixTypedDigitsUnlockWithoutPressingAnything() = lockedTest {
        val backend = FakeBackend()
        val viewModel = viewModel(backend)

        viewModel.type("12345")
        assertEquals(emptyList<String>(), backend.unlockAttempts)
        viewModel.type("6")
        assertTrue(viewModel.pad.busy)
        runCurrent()

        assertEquals(listOf("123456"), backend.unlockAttempts)
        assertEquals(LockedFolderState.Unlocked(source), viewModel.state.value)
    }

    @Test
    fun aWrongPinClearsTheEntryAndSaysSo() = lockedTest {
        val viewModel = viewModel(FakeBackend())

        viewModel.type("000000")
        runCurrent()

        assertEquals(LockedFolderState.Pad(PadMode.UNLOCK, PinEntry(), PadError.WRONG_PIN, busy = false), viewModel.state.value)
        viewModel.type("1")
        assertEquals(null, viewModel.pad.error)
        assertEquals("1", viewModel.pad.entry.digits)
    }

    @Test
    fun digitsAreIgnoredWhileThePinIsBeingChecked() = lockedTest {
        val backend = FakeBackend()
        val viewModel = viewModel(backend)

        viewModel.type("123456")
        viewModel.type("7")
        viewModel.onBackspace()
        runCurrent()

        assertEquals(listOf("123456"), backend.unlockAttempts)
    }

    @Test
    fun theCheckKeyTriesAShorterPinButNotAFragment() = lockedTest {
        val backend = FakeBackend(pin = "4321")
        val viewModel = viewModel(backend)

        viewModel.type("432")
        viewModel.onConfirm()
        runCurrent()
        assertEquals(emptyList<String>(), backend.unlockAttempts)

        viewModel.type("1")
        viewModel.onConfirm()
        runCurrent()

        assertEquals(listOf("4321"), backend.unlockAttempts)
        assertEquals(LockedFolderState.Unlocked(source), viewModel.state.value)
    }

    @Test
    fun aConnectionProblemKeepsTheDigitsForAnotherTry() = lockedTest {
        val backend = FakeBackend().apply { unlockFailure = IOException("offline") }
        val viewModel = viewModel(backend)

        viewModel.type("123456")
        runCurrent()
        assertEquals(PadError.CONNECTION, viewModel.pad.error)
        assertEquals("123456", viewModel.pad.entry.digits)

        backend.unlockFailure = null
        viewModel.onConfirm()
        runCurrent()

        assertEquals(listOf("123456", "123456"), backend.unlockAttempts)
        assertEquals(LockedFolderState.Unlocked(source), viewModel.state.value)
    }

    @Test
    fun backspaceRemovesTheLastDigitAndTheErrorWithIt() = lockedTest {
        val viewModel = viewModel(FakeBackend())
        viewModel.type("000000")
        runCurrent()
        viewModel.type("12")

        viewModel.onBackspace()

        assertEquals("1", viewModel.pad.entry.digits)
    }

    @Test
    fun choosingAPinTakesTheSameSixDigitsTwiceAndOpensTheFolder() = lockedTest {
        val backend = FakeBackend(hasPin = false)
        val viewModel = viewModel(backend)

        viewModel.type("246810")
        assertEquals(LockedFolderState.Pad(PadMode.CONFIRM), viewModel.state.value)
        assertEquals(emptyList<String>(), backend.pinsSetUp)
        viewModel.type("246810")
        runCurrent()

        assertEquals(listOf("246810"), backend.pinsSetUp)
        // The server does not open the folder for a new PIN, so the app unlocks with it.
        assertEquals(listOf("246810"), backend.unlockAttempts)
        assertEquals(LockedFolderState.Unlocked(source), viewModel.state.value)
    }

    @Test
    fun aNewPinIsNotTriedBeforeItHasSixDigits() = lockedTest {
        val viewModel = viewModel(FakeBackend(hasPin = false))

        viewModel.type("2468")
        viewModel.onConfirm()

        assertEquals(PadMode.CREATE, viewModel.pad.mode)
        assertEquals("2468", viewModel.pad.entry.digits)
    }

    @Test
    fun aDifferentSecondEntryStartsOverWithoutCallingTheServer() = lockedTest {
        val backend = FakeBackend(hasPin = false)
        val viewModel = viewModel(backend)

        viewModel.type("246810")
        viewModel.type("246811")
        runCurrent()

        assertEquals(LockedFolderState.Pad(PadMode.CREATE, PinEntry(), PadError.MISMATCH), viewModel.state.value)
        assertEquals(emptyList<String>(), backend.pinsSetUp)
        // And the first entry is forgotten: the same digits again are a first entry, not a confirmation.
        viewModel.type("246811")
        assertEquals(PadMode.CONFIRM, viewModel.pad.mode)
    }

    @Test
    fun backspaceOnAnEmptyConfirmationGoesBackToTheFirstEntry() = lockedTest {
        val viewModel = viewModel(FakeBackend(hasPin = false))
        viewModel.type("246810")

        viewModel.onBackspace()

        assertEquals(LockedFolderState.Pad(PadMode.CREATE), viewModel.state.value)
        viewModel.type("135790")
        viewModel.type("246810")
        assertEquals(PadError.MISMATCH, viewModel.pad.error)
    }

    @Test
    fun aRefusedNewPinReturnsToTheFirstEntryWithAnError() = lockedTest {
        val backend = FakeBackend(hasPin = false).apply { setupFailure = IOException("boom") }
        val viewModel = viewModel(backend)

        viewModel.type("246810")
        viewModel.type("246810")
        runCurrent()

        assertEquals(LockedFolderState.Pad(PadMode.CREATE, PinEntry(), PadError.SETUP_FAILED), viewModel.state.value)
        assertEquals(emptyList<String>(), backend.unlockAttempts)
    }

    @Test
    fun lockClosesTheFolderOnTheServerAndHidesItsPhotosFromTheViewer() = lockedTest {
        val backend = FakeBackend(elevated = true)
        val viewModel = viewModel(backend)

        viewModel.lock()
        runCurrent()

        assertEquals(LockedFolderState.Pad(PadMode.UNLOCK), viewModel.state.value)
        assertEquals(1, backend.locks)
        val shown = registry.get(ViewerContext.LOCKED_KEY)!!
        assertNotSame(source, shown)
        assertEquals(0, shown.snapshot.value.total)
    }

    @Test
    fun leavingTheScreenClosesTheFolder() = lockedTest {
        val backend = FakeBackend(elevated = true)
        viewModel(backend)
        assertSame(source, registry.get(ViewerContext.LOCKED_KEY))

        stores.single().clear()
        runCurrent()

        assertEquals(1, backend.locks)
        assertEquals(0, registry.get(ViewerContext.LOCKED_KEY)!!.snapshot.value.total)
    }

    @Test
    fun leavingTheScreenFromThePinPadSendsNothing() = lockedTest {
        val backend = FakeBackend()
        viewModel(backend)

        stores.single().clear()
        runCurrent()

        assertEquals(0, backend.locks)
    }

    @Test
    fun theServersSessionWindowEndingReturnsToThePinPad() = lockedTest {
        val backend = FakeBackend(elevated = true)
        val viewModel = viewModel(backend)

        backend.elevated = false
        advanceTimeBy(15 * 60_000L)
        runCurrent()
        assertEquals(LockedFolderState.Unlocked(source), viewModel.state.value)
        advanceTimeBy(6_000L)
        runCurrent()

        assertEquals(LockedFolderState.Pad(PadMode.UNLOCK), viewModel.state.value)
        assertEquals(0, registry.get(ViewerContext.LOCKED_KEY)!!.snapshot.value.total)
    }

    @Test
    fun anOpenFolderIsCheckedRarelySoTheCheckDoesNotKeepTheSessionAlive() = lockedTest {
        val backend = FakeBackend(elevated = true)
        viewModel(backend)
        assertEquals(1, backend.statusCalls)

        advanceTimeBy(15 * 60_000L)
        runCurrent()
        assertEquals(1, backend.statusCalls)

        // Still open after the first window (the user kept using it): the next look is five minutes later.
        advanceTimeBy(6_000L)
        runCurrent()
        assertEquals(2, backend.statusCalls)
        advanceTimeBy(5 * 60_000L + 5_000L)
        runCurrent()
        assertEquals(3, backend.statusCalls)
    }

    @Test
    fun aFailedCheckKeepsTheFolderOpenAndIsRepeated() = lockedTest {
        val backend = FakeBackend(elevated = true)
        val viewModel = viewModel(backend)
        backend.statusFailure = IOException("offline")

        advanceTimeBy(15 * 60_000L + 6_000L)
        runCurrent()
        assertEquals(LockedFolderState.Unlocked(source), viewModel.state.value)

        backend.statusFailure = null
        backend.elevated = false
        advanceTimeBy(5 * 60_000L + 5_000L)
        runCurrent()

        assertEquals(LockedFolderState.Pad(PadMode.UNLOCK), viewModel.state.value)
    }

    @Test
    fun comingBackToAnExpiredFolderShowsThePinPad() = lockedTest {
        val backend = FakeBackend(elevated = true)
        val viewModel = viewModel(backend)

        viewModel.recheck()
        runCurrent()
        assertEquals(LockedFolderState.Unlocked(source), viewModel.state.value)

        backend.elevated = false
        viewModel.recheck()
        runCurrent()

        assertEquals(LockedFolderState.Pad(PadMode.UNLOCK), viewModel.state.value)
    }

    private class FakeActivity : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).also { it.currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    @Test
    fun theFolderClosesWhenTheActivityStopsButNotWhenItIsOnlyPaused() = lockedTest {
        val backend = FakeBackend(elevated = true)
        val viewModel = viewModel(backend)
        val activity = FakeActivity()
        viewModel.lockWhenStopped(activity.lifecycle)

        activity.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        runCurrent()
        assertEquals(LockedFolderState.Unlocked(source), viewModel.state.value)

        activity.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        runCurrent()

        assertEquals(LockedFolderState.Pad(PadMode.UNLOCK), viewModel.state.value)
        assertEquals(1, backend.locks)
        assertEquals(0, registry.get(ViewerContext.LOCKED_KEY)!!.snapshot.value.total)
    }

    @Test
    fun theActivityIsWatchedOnceAndNoLongerWhenTheScreenIsLeft() = lockedTest {
        val backend = FakeBackend(elevated = true)
        val viewModel = viewModel(backend)
        val activity = FakeActivity()

        viewModel.lockWhenStopped(activity.lifecycle)
        viewModel.lockWhenStopped(activity.lifecycle)
        assertEquals(1, activity.registry.observerCount)

        stores.single().clear()
        assertEquals(0, activity.registry.observerCount)
    }

    @Test
    fun rechecksOnlyMatterWhileTheFolderIsOpen() = lockedTest {
        val backend = FakeBackend()
        val viewModel = viewModel(backend)
        val before = backend.statusCalls

        viewModel.recheck()
        runCurrent()

        assertEquals(before, backend.statusCalls)
    }

    @Test
    fun retryReloadsThePhotosOrFallsBackToThePinPadWhenTheFolderClosed() = lockedTest {
        val backend = FakeBackend(elevated = true)
        val viewModel = viewModel(backend)

        viewModel.retry()
        runCurrent()
        assertEquals(2, source.refreshes)

        backend.elevated = false
        viewModel.retry()
        runCurrent()

        assertEquals(LockedFolderState.Pad(PadMode.UNLOCK), viewModel.state.value)
        assertEquals(2, source.refreshes)
    }
}
