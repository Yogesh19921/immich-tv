package app.immichtv.ui.sharing

import app.immichtv.R
import app.immichtv.core.data.actions.SharedLinkItem
import app.immichtv.core.data.actions.SharedLinkType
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class SharedLinksViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    // 2026-11-25 12:00 UTC, which is the device time of the view model below.
    private val clock = Clock.fixed(Instant.parse("2026-11-25T12:00:00Z"), ZoneOffset.UTC)
    private val now = LocalDateTime.of(2026, 11, 25, 12, 0)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun link(
        id: String,
        albumName: String? = null,
        expiresAt: LocalDateTime? = null,
        allowDownload: Boolean = true,
        showMetadata: Boolean = true,
    ) = SharedLinkItem(
        id = id,
        key = "key-$id",
        slug = null,
        url = "https://photos.example.com/share/key-$id",
        type = if (albumName != null) SharedLinkType.ALBUM else SharedLinkType.INDIVIDUAL,
        albumName = albumName,
        assetCount = 3,
        description = null,
        expiresAt = expiresAt,
        allowDownload = allowDownload,
        showMetadata = showMetadata,
        hasPassword = false,
    )

    private class FakeBackend(var links: List<SharedLinkItem>) : SharedLinksBackend {
        var failure: Exception? = null
        var gate: CompletableDeferred<Unit>? = null
        var requests = 0
        val expiries = mutableListOf<Pair<String, LocalDateTime?>>()
        val deleted = mutableListOf<String>()

        override suspend fun sharedLinks(): List<SharedLinkItem> {
            failure?.let { throw it }
            return links
        }

        override suspend fun setAllowDownload(id: String, allow: Boolean) = change(id) { it.copy(allowDownload = allow) }

        // The server turns downloads off together with the metadata.
        override suspend fun setShowMetadata(id: String, show: Boolean) =
            change(id) { it.copy(showMetadata = show, allowDownload = it.allowDownload && show) }

        override suspend fun setExpiry(id: String, expiresAt: LocalDateTime?): SharedLinkItem {
            expiries += id to expiresAt
            return change(id) { it.copy(expiresAt = expiresAt) }
        }

        override suspend fun delete(id: String) {
            requests++
            gate?.await()
            failure?.let { throw it }
            deleted += id
            links = links.filterNot { it.id == id }
        }

        private suspend fun change(id: String, transform: (SharedLinkItem) -> SharedLinkItem): SharedLinkItem {
            requests++
            gate?.await()
            failure?.let { throw it }
            val updated = transform(links.first { it.id == id })
            links = links.map { if (it.id == id) updated else it }
            return updated
        }
    }

    private fun TestScope.viewModel(backend: FakeBackend) = SharedLinksViewModel(backend, clock).also { advanceUntilIdle() }

    private fun TestScope.collect(messages: Flow<UiText>): List<UiText> {
        val seen = mutableListOf<UiText>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { messages.toList(seen) }
        return seen
    }

    private fun SharedLinksViewModel.loaded(): List<SharedLinkItem> = (links.value as Load.Loaded).value

    @Test
    fun loadsTheLinksAndCanRetryAfterAFailure() = runTest(dispatcher) {
        val backend = FakeBackend(listOf(link("a", "Holiday"), link("b"))).apply { failure = IOException("offline") }
        val viewModel = viewModel(backend)
        assertEquals(Load.Failed, viewModel.links.value)

        backend.failure = null
        viewModel.reload()
        assertEquals(Load.Loading, viewModel.links.value)
        advanceUntilIdle()

        assertEquals(listOf("a", "b"), viewModel.loaded().map { it.id })
    }

    @Test
    fun theSwitchesShowWhatTheServerAnsweredNotWhatWasAskedFor() = runTest(dispatcher) {
        val viewModel = viewModel(FakeBackend(listOf(link("a", "Holiday"), link("b"))))

        viewModel.setShowMetadata(viewModel.loaded()[0], show = false)
        advanceUntilIdle()

        // Turning the metadata off took the downloads with it, and the other link was left alone.
        val a = viewModel.loaded()[0]
        assertFalse(a.showMetadata)
        assertFalse(a.allowDownload)
        assertTrue(viewModel.loaded()[1].allowDownload)

        viewModel.setAllowDownload(viewModel.loaded()[1], allow = false)
        advanceUntilIdle()
        assertFalse(viewModel.loaded()[1].allowDownload)
    }

    @Test
    fun anExpiryOptionCountsDaysFromNowAndNeverClearsTheDate() = runTest(dispatcher) {
        val backend = FakeBackend(listOf(link("a", expiresAt = now.plusDays(2))))
        val viewModel = viewModel(backend)

        viewModel.setExpiry(viewModel.loaded()[0], ExpiryOption.THIRTY_DAYS)
        advanceUntilIdle()
        viewModel.setExpiry(viewModel.loaded()[0], ExpiryOption.NEVER)
        advanceUntilIdle()

        assertEquals(listOf("a" to now.plusDays(30), "a" to null), backend.expiries)
        assertEquals(null, viewModel.loaded()[0].expiresAt)
    }

    @Test
    fun choosingAnExpiryReturnsToTheOptionsWithTheExpiryRowFocused() = runTest(dispatcher) {
        val viewModel = viewModel(FakeBackend(listOf(link("a"))))
        viewModel.open("a")
        viewModel.chooseExpiry("a")

        viewModel.setExpiry(viewModel.loaded()[0], ExpiryOption.SEVEN_DAYS)

        assertEquals(SharedLinkPanel.Options("a", LinkAction.EXPIRY), viewModel.panel.value)
    }

    @Test
    fun aLinkIsExpiredOnceItsDateHasPassed() = runTest(dispatcher) {
        val viewModel = viewModel(FakeBackend(emptyList()))

        assertTrue(viewModel.isExpired(link("a", expiresAt = now.minusMinutes(1))))
        assertFalse(viewModel.isExpired(link("a", expiresAt = now.plusMinutes(1))))
        assertFalse(viewModel.isExpired(link("a", expiresAt = null)))
    }

    @Test
    fun deletingRemovesTheLinkAndClosesItsPanel() = runTest(dispatcher) {
        val backend = FakeBackend(listOf(link("a"), link("b")))
        val viewModel = viewModel(backend)
        viewModel.askDelete("a")

        viewModel.delete(viewModel.loaded()[0])
        advanceUntilIdle()

        assertEquals(listOf("a"), backend.deleted)
        assertEquals(listOf("b"), viewModel.loaded().map { it.id })
        assertEquals(SharedLinkPanel.None, viewModel.panel.value)
    }

    @Test
    fun aRefusedDeleteKeepsTheLinkAndTellsTheUser() = runTest(dispatcher) {
        val backend = FakeBackend(listOf(link("a")))
        val viewModel = viewModel(backend)
        val messages = collect(viewModel.messages)
        viewModel.askDelete("a")
        backend.failure = IOException("boom")

        viewModel.delete(viewModel.loaded()[0])
        advanceUntilIdle()

        assertEquals(listOf("a"), viewModel.loaded().map { it.id })
        assertEquals(SharedLinkPanel.Options("a", LinkAction.DELETE), viewModel.panel.value)
        assertEquals(listOf(R.string.action_failed), messages.map { it.id })
    }

    @Test
    fun aRefusedChangeLeavesTheListAloneAndTellsTheUser() = runTest(dispatcher) {
        val backend = FakeBackend(listOf(link("a")))
        val viewModel = viewModel(backend)
        val messages = collect(viewModel.messages)
        backend.failure = IOException("boom")

        viewModel.setAllowDownload(viewModel.loaded()[0], allow = false)
        advanceUntilIdle()

        assertTrue(viewModel.loaded()[0].allowDownload)
        assertEquals(listOf(R.string.action_failed), messages.map { it.id })
        // And the next change works again.
        backend.failure = null
        viewModel.setAllowDownload(viewModel.loaded()[0], allow = false)
        advanceUntilIdle()
        assertFalse(viewModel.loaded()[0].allowDownload)
    }

    @Test
    fun aSecondChangeWhileOneIsRunningIsIgnored() = runTest(dispatcher) {
        val backend = FakeBackend(listOf(link("a"))).apply { gate = CompletableDeferred() }
        val viewModel = viewModel(backend)

        viewModel.setAllowDownload(viewModel.loaded()[0], allow = false)
        viewModel.setShowMetadata(viewModel.loaded()[0], show = false)
        viewModel.delete(viewModel.loaded()[0])
        advanceUntilIdle()
        assertEquals(1, backend.requests)

        backend.gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, backend.requests)
        assertFalse(viewModel.loaded()[0].allowDownload)
        assertTrue(viewModel.loaded()[0].showMetadata)
    }

    @Test
    fun backStepsFromASubPanelToTheOptionsAndThenToTheList() = runTest(dispatcher) {
        val viewModel = viewModel(FakeBackend(listOf(link("a"))))

        viewModel.open("a")
        assertEquals(SharedLinkPanel.Options("a"), viewModel.panel.value)

        viewModel.showQrCode("a")
        viewModel.back()
        assertEquals(SharedLinkPanel.Options("a", LinkAction.QR_CODE), viewModel.panel.value)

        viewModel.chooseExpiry("a")
        viewModel.back()
        assertEquals(SharedLinkPanel.Options("a", LinkAction.EXPIRY), viewModel.panel.value)

        viewModel.askDelete("a")
        viewModel.back()
        assertEquals(SharedLinkPanel.Options("a", LinkAction.DELETE), viewModel.panel.value)

        viewModel.back()
        assertEquals(SharedLinkPanel.None, viewModel.panel.value)
    }

    @Test
    fun expiryOptionsAddWholeDaysToTheMomentTheyAreChosen() {
        assertEquals(null, ExpiryOption.NEVER.expiresAt(LocalDateTime.of(2026, 11, 25, 12, 0)))
        assertEquals(LocalDateTime.of(2026, 11, 26, 12, 0), ExpiryOption.ONE_DAY.expiresAt(LocalDateTime.of(2026, 11, 25, 12, 0)))
        assertEquals(LocalDateTime.of(2027, 2, 23, 23, 30), ExpiryOption.NINETY_DAYS.expiresAt(LocalDateTime.of(2026, 11, 25, 23, 30)))
    }
}
