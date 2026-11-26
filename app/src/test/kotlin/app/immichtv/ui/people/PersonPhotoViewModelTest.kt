package app.immichtv.ui.people

import app.immichtv.R
import app.immichtv.core.data.actions.AssetFace
import app.immichtv.core.data.actions.BoundingBox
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
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PersonPhotoViewModelTest {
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

    private fun face(id: String, personId: String?, name: String? = null) =
        AssetFace(id, personId, name, BoundingBox(0, 0, 100, 100), imageWidth = 1000, imageHeight = 1000)

    private fun viewModel(gateway: FakePeopleGateway, preferred: String? = null) =
        PersonPhotoViewModel("asset-1", preferred, gateway) { notified++ }

    private fun <T> TestScope.collect(flow: Flow<T>): List<T> {
        val collected = mutableListOf<T>()
        backgroundScope.launch { flow.toList(collected) }
        return collected
    }

    @Test
    fun withOnePersonInThePhotoTheirPictureIsChangedWithoutAsking() {
        val gateway = FakePeopleGateway(faces = listOf(face("f1", "p1", "Mia"), face("f2", null)))

        val viewModel = viewModel(gateway)

        assertEquals(PersonPhotoViewModel.State.Done(person("p1", "Mia")), viewModel.state.value)
        assertEquals(listOf("faces asset-1", "featurePhoto p1 asset-1"), gateway.calls)
        assertEquals(1, notified)
    }

    @Test
    fun theSamePersonTwiceInThePhotoIsStillOnePerson() {
        val gateway = FakePeopleGateway(faces = listOf(face("f1", "p1", "Mia"), face("f2", "p1", "Mia")))

        assertEquals(PersonPhotoViewModel.State.Done(person("p1", "Mia")), viewModel(gateway).state.value)
    }

    @Test
    fun withSeveralPeopleTheUserChoosesWhosePictureItBecomes() {
        val gateway = FakePeopleGateway(faces = listOf(face("f1", "p1", "Mia"), face("f2", "p2"), face("f3", "p3", "Ava")))
        val viewModel = viewModel(gateway)

        val choose = viewModel.state.value as PersonPhotoViewModel.State.Choose
        assertEquals(listOf("p1", "p2", "p3"), choose.people.map { it.id })
        assertEquals(listOf("faces asset-1"), gateway.calls)

        viewModel.use(person("p3", "Ava"))

        assertEquals(PersonPhotoViewModel.State.Done(person("p3", "Ava")), viewModel.state.value)
        assertEquals("featurePhoto p3 asset-1", gateway.calls.last())
        assertEquals(1, notified)
    }

    @Test
    fun theSavedStateShowsWhileTheServerWorks() {
        val gateway = FakePeopleGateway(faces = listOf(face("f1", "p1", "Mia"), face("f2", "p2", "Noah")))
        val viewModel = viewModel(gateway)
        gateway.gate = CompletableDeferred()

        viewModel.use(person("p2", "Noah"))
        assertEquals(PersonPhotoViewModel.State.Saving(person("p2", "Noah")), viewModel.state.value)

        gateway.gate!!.complete(Unit)
        assertEquals(PersonPhotoViewModel.State.Done(person("p2", "Noah")), viewModel.state.value)
    }

    @Test
    fun theViewedPersonIsUsedWithoutAskingEvenWithOthersInThePhoto() {
        val gateway = FakePeopleGateway(faces = listOf(face("f1", "p1", "Mia"), face("f2", "p2", "Noah")))

        val viewModel = viewModel(gateway, preferred = "p2")

        assertEquals(PersonPhotoViewModel.State.Done(person("p2", "Noah")), viewModel.state.value)
    }

    @Test
    fun aViewedPersonWhoIsNotInThePhotoDoesNotSkipTheQuestion() {
        val gateway = FakePeopleGateway(faces = listOf(face("f1", "p1", "Mia"), face("f2", "p2", "Noah")))

        val viewModel = viewModel(gateway, preferred = "other")

        assertEquals(2, (viewModel.state.value as PersonPhotoViewModel.State.Choose).people.size)
    }

    @Test
    fun nobodyInThePhotoMeansNothingToDo() {
        val gateway = FakePeopleGateway(faces = listOf(face("f1", null), face("f2", null)))

        assertEquals(PersonPhotoViewModel.State.NoPeople, viewModel(gateway).state.value)
        assertEquals(listOf("faces asset-1"), gateway.calls)
    }

    @Test
    fun aRefusedChangeGoesBackToTheListWithAMessage() = runTest(dispatcher) {
        val gateway = FakePeopleGateway(faces = listOf(face("f1", "p1", "Mia"), face("f2", "p2", "Noah")))
            .apply { failing(prefix = "featurePhoto") }
        val viewModel = viewModel(gateway)
        val messages = collect(viewModel.messages)

        viewModel.use(person("p2", "Noah"))

        assertEquals(2, (viewModel.state.value as PersonPhotoViewModel.State.Choose).people.size)
        assertEquals(listOf(R.string.action_failed), messages.map { it.id })
        assertEquals(0, notified)

        gateway.failing(null)
        viewModel.use(person("p2", "Noah"))
        assertEquals(PersonPhotoViewModel.State.Done(person("p2", "Noah")), viewModel.state.value)
    }

    @Test
    fun aSinglePersonWhosePictureCannotBeChangedFallsBackToTheList() {
        val gateway = FakePeopleGateway(faces = listOf(face("f1", "p1", "Mia"))).apply { failing(prefix = "featurePhoto") }

        val viewModel = viewModel(gateway)

        assertEquals(PersonPhotoViewModel.State.Choose(listOf(person("p1", "Mia"))), viewModel.state.value)
    }

    @Test
    fun aPhotoWhoseFacesCannotBeLoadedCanBeTriedAgain() {
        val gateway = FakePeopleGateway(faces = listOf(face("f1", "p1", "Mia"))).apply { failing() }
        val viewModel = viewModel(gateway)
        assertEquals(PersonPhotoViewModel.State.Failed, viewModel.state.value)

        gateway.failing(null)
        viewModel.load()

        assertEquals(PersonPhotoViewModel.State.Done(person("p1", "Mia")), viewModel.state.value)
    }
}
