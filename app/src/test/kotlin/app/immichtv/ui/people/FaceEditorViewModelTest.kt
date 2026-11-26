package app.immichtv.ui.people

import app.immichtv.R
import app.immichtv.core.data.actions.AssetFace
import app.immichtv.core.data.actions.BoundingBox
import app.immichtv.ui.common.Load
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

@OptIn(ExperimentalCoroutinesApi::class)
class FaceEditorViewModelTest {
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

    private fun face(id: String, x: Int, personId: String? = null, name: String? = null) =
        AssetFace(id, personId, name, BoundingBox(x, 100, x + 100, 200), imageWidth = 3000, imageHeight = 2000)

    private val faces = listOf(face("right", 2000, "p2", "Noah"), face("left", 100, "p1", "Mia"), face("middle", 1000))
    private val people = listOf(person("p1", "Mia"), person("p2", "Noah"), person("u"), person("h", "Hidden", hidden = true), person("p3", "Ava"))

    private fun viewModel(gateway: FakePeopleGateway) = FaceEditorViewModel("asset-1", gateway) { notified++ }

    private fun FaceEditorViewModel.faceList() = (state.value.faces as Load.Loaded).value

    private fun <T> TestScope.collect(flow: Flow<T>): List<T> {
        val collected = mutableListOf<T>()
        backgroundScope.launch { flow.toList(collected) }
        return collected
    }

    private fun List<UiText>.ids() = map { it.id }

    @Test
    fun theFacesOfThePhotoAreLoadedInReadingOrder() {
        val gateway = FakePeopleGateway(people, faces)

        val viewModel = viewModel(gateway)

        assertEquals(listOf("faces asset-1"), gateway.calls)
        assertEquals(listOf("left", "middle", "right"), viewModel.faceList().map { it.id })
        assertEquals("left", viewModel.state.value.face?.id)
    }

    @Test
    fun aPhotoWithoutFacesHasNothingToSelectOrOpen() {
        val viewModel = viewModel(FakePeopleGateway(people, emptyList()))

        viewModel.select(1)
        viewModel.openActions()

        assertNull(viewModel.state.value.face)
        assertEquals(FaceEditorViewModel.Panel.NONE, viewModel.state.value.panel)
    }

    @Test
    fun aFailedLoadCanBeRetried() {
        val gateway = FakePeopleGateway(people, faces).apply { failing() }
        val viewModel = viewModel(gateway)
        assertEquals(Load.Failed, viewModel.state.value.faces)

        gateway.failing(null)
        viewModel.load()

        assertEquals(3, viewModel.faceList().size)
    }

    @Test
    fun selectingCyclesThroughTheFacesAndWrapsAround() {
        val viewModel = viewModel(FakePeopleGateway(people, faces))

        viewModel.select(1)
        assertEquals("middle", viewModel.state.value.face?.id)
        viewModel.select(1)
        viewModel.select(1)
        assertEquals("left", viewModel.state.value.face?.id)
        viewModel.select(-1)
        assertEquals("right", viewModel.state.value.face?.id)
    }

    @Test
    fun theButtonsOpenPanelsAndBackStepsOutOfThem() {
        val viewModel = viewModel(FakePeopleGateway(people, faces))

        assertFalse("nothing to go back from", viewModel.back())

        viewModel.openActions()
        assertEquals(FaceEditorViewModel.Panel.ACTIONS, viewModel.state.value.panel)
        viewModel.showPicker()
        assertEquals(FaceEditorViewModel.Panel.PICK, viewModel.state.value.panel)
        assertTrue(viewModel.back())
        assertEquals(FaceEditorViewModel.Panel.ACTIONS, viewModel.state.value.panel)
        viewModel.showNewPerson()
        assertEquals(FaceEditorViewModel.Panel.NEW_PERSON, viewModel.state.value.panel)
        assertTrue(viewModel.back())
        assertTrue(viewModel.back())
        assertEquals(FaceEditorViewModel.Panel.NONE, viewModel.state.value.panel)
        assertFalse(viewModel.back())
    }

    @Test
    fun thePickerListsNamedPeopleAlphabeticallyWithoutHiddenOnes() {
        val gateway = FakePeopleGateway(people, faces)
        val viewModel = viewModel(gateway)

        viewModel.openActions()
        viewModel.showPicker()

        val listed = (viewModel.people.value as Load.Loaded).value
        assertEquals(listOf("p3", "p1", "p2", "u"), listed.map { it.id })
        viewModel.back()
        viewModel.showPicker()
        assertEquals("the people are only loaded once", 1, gateway.calls.count { it == "allPeople" })
    }

    @Test
    fun aFaceGoesToAnotherPersonAtOnceAndAMessageConfirmsIt() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(people, faces)
        val viewModel = viewModel(gateway)
        val messages = collect(viewModel.messages)
        viewModel.openActions()
        gateway.gate = CompletableDeferred()

        viewModel.assign(person("p2", "Noah"))

        assertEquals("p2", viewModel.state.value.face?.personId)
        assertEquals("Noah", viewModel.state.value.face?.personName)
        assertEquals(FaceEditorViewModel.Panel.NONE, viewModel.state.value.panel)
        assertEquals(0, notified)

        gateway.gate!!.complete(Unit)

        assertEquals("reassign left to p2", gateway.calls.last())
        assertEquals(listOf(R.string.people_msg_face_assigned), messages.ids())
        assertEquals("Noah", messages.single().args.single())
        assertEquals(1, notified)
    }

    @Test
    fun aFaceGivenToAnUnnamedPersonHasNoNameYet() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(people, faces)
        val viewModel = viewModel(gateway)
        val messages = collect(viewModel.messages)

        viewModel.assign(person("u"))

        assertEquals("u", viewModel.state.value.face?.personId)
        assertNull(viewModel.state.value.face?.personName)
        assertEquals(listOf(R.string.people_msg_face_assigned_generic), messages.ids())
    }

    @Test
    fun aRefusedAssignmentIsUndoneWithAMessage() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(people, faces)
        val viewModel = viewModel(gateway)
        val messages = collect(viewModel.messages)
        gateway.gate = CompletableDeferred()
        gateway.failing()

        viewModel.assign(person("p2", "Noah"))
        assertEquals("p2", viewModel.state.value.face?.personId)
        gateway.gate!!.complete(Unit)

        assertEquals("p1", viewModel.state.value.face?.personId)
        assertEquals("Mia", viewModel.state.value.face?.personName)
        assertEquals(listOf(R.string.action_failed), messages.ids())
        assertEquals(0, notified)
    }

    @Test
    fun assigningAFaceToItsOwnPersonDoesNothing() {
        val gateway = FakePeopleGateway(people, faces)
        val viewModel = viewModel(gateway)

        viewModel.assign(person("p1", "Mia"))

        assertEquals(listOf("faces asset-1"), gateway.calls)
    }

    @Test
    fun theSelectionStaysOnTheSameFaceWhileItIsAssigned() {
        val viewModel = viewModel(FakePeopleGateway(people, faces))
        viewModel.select(1)

        viewModel.assign(person("p3", "Ava"))

        assertEquals("middle", viewModel.state.value.face?.id)
        assertEquals(listOf("left", "middle", "right"), viewModel.faceList().map { it.id })
        assertEquals("p3", viewModel.faceList()[1].personId)
    }

    @Test
    fun aNewPersonIsCreatedAndGetsTheFace() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(people, faces)
        val viewModel = viewModel(gateway)
        val messages = collect(viewModel.messages)
        viewModel.select(1)
        viewModel.openActions()
        viewModel.showNewPerson()
        gateway.gate = CompletableDeferred()

        viewModel.createPerson("  Zoe ")

        assertTrue(viewModel.state.value.busy)
        assertTrue("back is ignored while it works", viewModel.back())
        assertEquals(FaceEditorViewModel.Panel.NEW_PERSON, viewModel.state.value.panel)

        gateway.gate!!.complete(Unit)

        assertEquals(listOf("faces asset-1", "createPerson 'Zoe'", "reassign middle to new-1"), gateway.calls)
        assertFalse(viewModel.state.value.busy)
        assertEquals(FaceEditorViewModel.Panel.NONE, viewModel.state.value.panel)
        assertEquals("new-1", viewModel.state.value.face?.personId)
        assertEquals("Zoe", viewModel.state.value.face?.personName)
        assertEquals(listOf(R.string.people_msg_face_created), messages.ids())
        assertEquals(1, notified)
    }

    @Test
    fun aNewPersonThatCannotBeCreatedLeavesTheFaceAndThePanel() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(people, faces)
        val viewModel = viewModel(gateway)
        val messages = collect(viewModel.messages)
        viewModel.openActions()
        viewModel.showNewPerson()
        gateway.failing()

        viewModel.createPerson("Zoe")

        assertFalse(viewModel.state.value.busy)
        assertEquals(FaceEditorViewModel.Panel.NEW_PERSON, viewModel.state.value.panel)
        assertEquals("p1", viewModel.state.value.face?.personId)
        assertEquals(listOf(R.string.action_failed), messages.ids())
        assertEquals(0, notified)
    }

    @Test
    fun aNewPersonNeedsAName() {
        val gateway = FakePeopleGateway(people, faces)
        val viewModel = viewModel(gateway)

        viewModel.createPerson("   ")

        assertEquals(listOf("faces asset-1"), gateway.calls)
    }
}
