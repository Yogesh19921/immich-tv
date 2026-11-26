package app.immichtv.ui.people

import app.immichtv.R
import app.immichtv.core.data.PersonItem
import app.immichtv.ui.common.Load
import app.immichtv.ui.viewer.UiText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class PeopleViewModelTest {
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

    private fun viewModel(gateway: FakePeopleGateway, changes: Flow<Unit> = emptyFlow()) =
        PeopleViewModel(gateway, { notified++ }, changes)

    private fun PeopleViewModel.shown(): List<PersonItem> = (state.value.list as Load.Loaded).value

    private fun PeopleViewModel.ids() = shown().map { it.id }

    private fun <T> TestScope.collect(flow: Flow<T>): List<T> {
        val collected = mutableListOf<T>()
        backgroundScope.launch { flow.toList(collected) }
        return collected
    }

    private fun List<UiText>.ids() = map { it.id }

    @Test
    fun itLoadsEverybodyAndShowsThemInTheOrderOfTheTab() {
        val gateway = FakePeopleGateway(
            listOf(person("a"), person("b", "Mia"), person("c", "Noah", favorite = true), person("h", "Ava", hidden = true)),
        )

        val viewModel = viewModel(gateway)

        assertEquals(listOf("c", "b", "a"), viewModel.ids())
        assertEquals(1, viewModel.state.value.hiddenCount)
        assertEquals(1, viewModel.state.value.unnamedCount)
        assertFalse(viewModel.state.value.showHidden)
    }

    @Test
    fun showingHiddenPeopleNeedsNoNewRequest() {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia"), person("h", "Ava", hidden = true)))
        val viewModel = viewModel(gateway)

        viewModel.setShowHidden(true)

        assertEquals(listOf("a", "h"), viewModel.ids())
        assertTrue(viewModel.state.value.showHidden)
        assertEquals(listOf("allPeople"), gateway.calls)

        viewModel.setShowHidden(false)
        assertEquals(listOf("a"), viewModel.ids())
    }

    @Test
    fun aFailedLoadCanBeRetried() {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia"))).apply { failing() }
        val viewModel = viewModel(gateway)
        assertEquals(Load.Failed, viewModel.state.value.list)

        gateway.failing(null)
        viewModel.reload()

        assertEquals(listOf("a"), viewModel.ids())
    }

    @Test
    fun aQuietRefreshThatFailsKeepsWhatIsShown() {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia")))
        val viewModel = viewModel(gateway)

        gateway.failing()
        viewModel.refresh()

        assertEquals(listOf("a"), viewModel.ids())
    }

    @Test
    fun peopleChangedElsewhereReloadTheListWithoutASpinner() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia")))
        val changes = MutableSharedFlow<Unit>()
        val viewModel = viewModel(gateway, changes)
        val states = collect(viewModel.state)

        gateway.people = listOf(person("a", "Mia"), person("z", "Zed"))
        changes.emit(Unit)

        assertEquals(listOf("a", "z"), viewModel.ids())
        assertTrue("no spinner in between", states.none { it.list == Load.Loading })
    }

    @Test
    fun aRenameShowsAtOnceAndMovesThePersonAmongTheNamedOnes() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(listOf(person("u"), person("a", "Mia")))
        val viewModel = viewModel(gateway)
        val messages = collect(viewModel.editor.messages)
        assertEquals(listOf("a", "u"), viewModel.ids())
        gateway.gate = CompletableDeferred()

        viewModel.editor.rename(person("u"), "  Noah ")

        assertEquals(listOf("u", "a"), viewModel.ids())
        assertEquals("Noah", viewModel.shown().first().name)
        assertEquals(0, notified)

        gateway.gate!!.complete(Unit)

        assertEquals(listOf("allPeople", "rename u 'Noah'"), gateway.calls)
        assertEquals(1, notified)
        assertEquals(listOf(R.string.people_msg_name_saved), messages.ids())
    }

    @Test
    fun aRefusedRenameIsRolledBackWithAMessage() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(listOf(person("u"), person("a", "Mia")))
        val viewModel = viewModel(gateway)
        val messages = collect(viewModel.editor.messages)
        gateway.gate = CompletableDeferred()
        gateway.failing()

        viewModel.editor.rename(person("u"), "Noah")
        assertEquals("Noah", viewModel.shown().first { it.id == "u" }.name)
        gateway.gate!!.complete(Unit)

        assertEquals("", viewModel.shown().first { it.id == "u" }.name)
        assertEquals(listOf("a", "u"), viewModel.ids())
        assertEquals(listOf(R.string.action_failed), messages.ids())
        assertEquals(0, notified)
    }

    @Test
    fun anEmptyNameClearsTheName() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia")))
        val viewModel = viewModel(gateway)
        val messages = collect(viewModel.editor.messages)

        viewModel.editor.rename(person("a", "Mia"), "  ")

        assertEquals("", viewModel.shown().single().name)
        assertEquals("rename a ''", gateway.calls.last())
        assertEquals(listOf(R.string.people_msg_name_removed), messages.ids())
    }

    @Test
    fun editsThatChangeNothingSendNothing() {
        val mia = person("a", "Mia", favorite = true, birthDate = LocalDate.of(1990, 5, 17))
        val gateway = FakePeopleGateway(listOf(mia))
        val viewModel = viewModel(gateway)

        viewModel.editor.rename(mia, "Mia")
        viewModel.editor.setFavorite(mia, true)
        viewModel.editor.setHidden(mia, false)
        viewModel.editor.setBirthDate(mia, LocalDate.of(1990, 5, 17))

        assertEquals(listOf("allPeople"), gateway.calls)
        assertEquals(0, notified)
    }

    @Test
    fun aFavoriteMovesToTheFrontAndBackWhenRefused() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia"), person("b", "Noah")))
        val viewModel = viewModel(gateway)
        val messages = collect(viewModel.editor.messages)
        gateway.gate = CompletableDeferred()

        viewModel.editor.setFavorite(person("b", "Noah"), true)
        assertEquals(listOf("b", "a"), viewModel.ids())
        assertTrue(viewModel.shown().first().isFavorite)

        gateway.failing()
        gateway.gate!!.complete(Unit)

        assertEquals(listOf("a", "b"), viewModel.ids())
        assertFalse(viewModel.shown().any { it.isFavorite })
        assertEquals(listOf(R.string.action_failed), messages.ids())
    }

    @Test
    fun hidingAPersonRemovesThemFromTheTabUnlessHiddenPeopleAreShown() {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia"), person("b", "Noah")))
        val viewModel = viewModel(gateway)

        viewModel.editor.setHidden(person("a", "Mia"), true)

        assertEquals(listOf("b"), viewModel.ids())
        assertEquals(1, viewModel.state.value.hiddenCount)
        assertEquals("hidden a true", gateway.calls.last())

        viewModel.setShowHidden(true)
        assertEquals(listOf("b", "a"), viewModel.ids())
    }

    @Test
    fun aRefusedHideBringsThePersonBack() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia"), person("b", "Noah")))
        val viewModel = viewModel(gateway)
        gateway.gate = CompletableDeferred()
        gateway.failing()

        viewModel.editor.setHidden(person("a", "Mia"), true)
        assertEquals(listOf("b"), viewModel.ids())
        gateway.gate!!.complete(Unit)

        assertEquals(listOf("a", "b"), viewModel.ids())
    }

    @Test
    fun aBirthdayIsSetAndRemoved() {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia")))
        val viewModel = viewModel(gateway)
        val date = LocalDate.of(1990, 5, 17)

        viewModel.editor.setBirthDate(person("a", "Mia"), date)
        assertEquals(date, viewModel.shown().single().birthDate)
        assertEquals("birthDate a 1990-05-17", gateway.calls.last())

        viewModel.editor.setBirthDate(person("a", "Mia", birthDate = date), null)
        assertEquals(null, viewModel.shown().single().birthDate)
        assertEquals("birthDate a null", gateway.calls.last())
        assertEquals(2, notified)
    }

    @Test
    fun editsOfOnePersonAreSentOneAfterTheOther() {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia")))
        val viewModel = viewModel(gateway)
        gateway.gate = CompletableDeferred()

        viewModel.editor.rename(person("a", "Mia"), "Maya")
        viewModel.editor.setFavorite(person("a", "Mia"), true)
        assertEquals("the second waits for the first", listOf("allPeople", "rename a 'Maya'"), gateway.calls)

        gateway.gate!!.complete(Unit)

        assertEquals(listOf("allPeople", "rename a 'Maya'", "favorite a true"), gateway.calls)
    }

    @Test
    fun mergingRemovesTheSourceOnceTheServerAgreed() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia"), person("u"), person("b", "Noah")))
        val viewModel = viewModel(gateway)
        val messages = collect(viewModel.editor.messages)
        val merges = collect(viewModel.editor.merged)
        gateway.gate = CompletableDeferred()

        viewModel.editor.merge(person("u"), person("a", "Mia"))
        assertTrue(viewModel.editor.merging.value)
        assertEquals("waits for the server", listOf("a", "b", "u"), viewModel.ids())

        gateway.gate!!.complete(Unit)

        assertEquals(listOf("a", "b"), viewModel.ids())
        assertFalse(viewModel.editor.merging.value)
        assertEquals("merge u into a", gateway.calls.last())
        assertEquals(listOf(MergeResult(person("u"), person("a", "Mia"))), merges)
        assertEquals(listOf(R.string.people_msg_merged), messages.ids())
        assertEquals("Mia", messages.single().args.single())
        assertEquals(1, notified)
    }

    @Test
    fun mergingIntoAnUnnamedPersonSaysNoName() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(listOf(person("a"), person("u")))
        val viewModel = viewModel(gateway)
        val messages = collect(viewModel.editor.messages)

        viewModel.editor.merge(person("u"), person("a"))

        assertEquals(listOf(R.string.people_msg_merged_generic), messages.ids())
    }

    @Test
    fun aMergeTheServerRefusedChangesNothing() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia"), person("u"))).apply { mergeSucceeds = false }
        val viewModel = viewModel(gateway)
        val messages = collect(viewModel.editor.messages)
        val merges = collect(viewModel.editor.merged)

        viewModel.editor.merge(person("u"), person("a", "Mia"))

        assertEquals(listOf("a", "u"), viewModel.ids())
        assertTrue(merges.isEmpty())
        assertEquals(listOf(R.string.action_failed), messages.ids())
        assertFalse(viewModel.editor.merging.value)
        assertEquals(0, notified)
    }

    @Test
    fun aMergeThatFailsCanBeTriedAgain() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia"), person("u")))
        val viewModel = viewModel(gateway)
        val merges = collect(viewModel.editor.merged)
        gateway.failing(IOException("offline"))

        viewModel.editor.merge(person("u"), person("a", "Mia"))
        assertEquals(listOf("a", "u"), viewModel.ids())
        gateway.failing(null)
        viewModel.editor.merge(person("u"), person("a", "Mia"))

        assertEquals(listOf("a"), viewModel.ids())
        assertEquals(1, merges.size)
    }

    @Test
    fun aMergeIsNotStartedWhileAnotherRuns() {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia"), person("u"), person("v")))
        val viewModel = viewModel(gateway)
        gateway.gate = CompletableDeferred()

        viewModel.editor.merge(person("u"), person("a", "Mia"))
        viewModel.editor.merge(person("v"), person("a", "Mia"))
        gateway.gate!!.complete(Unit)

        assertEquals(listOf("allPeople", "merge u into a"), gateway.calls)
    }

    @Test
    fun aPersonCannotBeMergedIntoThemselves() {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia")))
        val viewModel = viewModel(gateway)

        viewModel.editor.merge(person("a", "Mia"), person("a", "Mia"))

        assertEquals(listOf("allPeople"), gateway.calls)
    }

    @Test
    fun theMergeTargetsAreEverybodyElseNamedPeopleFirst() {
        val gateway = FakePeopleGateway(
            listOf(person("u"), person("me", "Mia"), person("n", "noah"), person("h", "Hidden", hidden = true), person("z", "Ava")),
        )
        val viewModel = viewModel(gateway)

        viewModel.editor.loadMergeTargets("me")

        val targets = (viewModel.editor.mergeTargets.value as Load.Loaded).value
        assertEquals(listOf("z", "n", "u"), targets.map { it.id })
    }

    @Test
    fun theMergeTargetsReportAFailure() {
        val gateway = FakePeopleGateway(listOf(person("a", "Mia")))
        val viewModel = viewModel(gateway)

        gateway.failing()
        viewModel.editor.loadMergeTargets("a")

        assertEquals(Load.Failed, viewModel.editor.mergeTargets.value)
    }
}
