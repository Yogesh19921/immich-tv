package app.immichtv.ui.people

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.R
import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.actions.AssetFace
import app.immichtv.ui.common.Load
import app.immichtv.ui.viewer.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The faces of one photo and who they are: the faces the server found (in reading order, see
 * [FaceGeometry.inReadingOrder]), which one is selected, and the panels to give the selected face to an existing person
 * or to a new one. Assigning shows at once and is rolled back with a message if the server refuses.
 *
 * @param notifyChanged called after a change the server accepted, so the home row refreshes
 */
class FaceEditorViewModel(
    private val assetId: String,
    private val gateway: PeopleGateway,
    private val notifyChanged: () -> Unit,
) : ViewModel() {

    /** The panel open over the photo for the selected face. */
    enum class Panel { NONE, ACTIONS, PICK, NEW_PERSON }

    /**
     * @property faces the faces in reading order
     * @property selected the index of the selected face in [faces]
     * @property busy true while a new person is being created for the selected face
     */
    data class State(
        val faces: Load<List<AssetFace>> = Load.Loading,
        val selected: Int = 0,
        val panel: Panel = Panel.NONE,
        val busy: Boolean = false,
    ) {
        val face: AssetFace? get() = (faces as? Load.Loaded)?.value?.getOrNull(selected)
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _people = MutableStateFlow<Load<List<PersonItem>>>(Load.Loading)

    /** The people a face can be given to (not hidden ones), named people first. */
    val people: StateFlow<Load<List<PersonItem>>> = _people.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Short confirmations and errors to show as a toast. */
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(faces = Load.Loading, selected = 0, panel = Panel.NONE) }
        viewModelScope.launch {
            val faces = try {
                Load.Loaded(FaceGeometry.inReadingOrder(gateway.facesOf(assetId)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading the faces of $assetId failed", e)
                Load.Failed
            }
            _state.update { it.copy(faces = faces) }
        }
    }

    /** Selects the face [delta] places further (negative: before), wrapping around. */
    fun select(delta: Int) {
        _state.update { current ->
            val count = (current.faces as? Load.Loaded)?.value?.size ?: 0
            current.copy(selected = FaceGeometry.cycle(current.selected, delta, count))
        }
    }

    /** Opens the panel for the selected face. */
    fun openActions() {
        _state.update { if (it.face != null && it.panel == Panel.NONE) it.copy(panel = Panel.ACTIONS) else it }
    }

    fun showPicker() {
        _state.update { it.copy(panel = Panel.PICK) }
        if (_people.value !is Load.Loaded) loadPeople()
    }

    fun showNewPerson() {
        _state.update { it.copy(panel = Panel.NEW_PERSON) }
    }

    /** Back inside the panels: a sub-panel returns to the actions, the actions close. False when no panel is open. */
    fun back(): Boolean {
        val current = _state.value
        if (current.busy) return true
        val previous = when (current.panel) {
            Panel.NONE -> return false
            Panel.ACTIONS -> Panel.NONE
            Panel.PICK, Panel.NEW_PERSON -> Panel.ACTIONS
        }
        _state.value = current.copy(panel = previous)
        return true
    }

    fun loadPeople() {
        _people.value = Load.Loading
        viewModelScope.launch {
            _people.value = try {
                Load.Loaded(pickerOrder(gateway.allPeople()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading the people failed", e)
                Load.Failed
            }
        }
    }

    /** Gives the selected face to [person]. */
    fun assign(person: PersonItem) {
        val face = _state.value.face ?: return
        if (_state.value.busy || person.id == face.personId) return
        replace(face.copy(personId = person.id, personName = person.name.takeIf { it.isNotBlank() }))
        _state.update { it.copy(panel = Panel.NONE) }
        viewModelScope.launch {
            try {
                gateway.reassignFace(face.id, person.id)
                say(assignedMessage(person))
                notifyChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Assigning face ${face.id} failed", e)
                replace(face)
                say(UiText(R.string.action_failed))
            }
        }
    }

    /** Creates a person called [name] and gives the selected face to them. */
    fun createPerson(name: String) {
        val face = _state.value.face ?: return
        val clean = name.trim()
        if (clean.isEmpty() || _state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val person = gateway.createPerson(clean)
                gateway.reassignFace(face.id, person.id)
                replace(face.copy(personId = person.id, personName = person.name.takeIf { it.isNotBlank() }))
                _state.update { it.copy(busy = false, panel = Panel.NONE) }
                say(UiText(R.string.people_msg_face_created, person.name.ifBlank { clean }))
                notifyChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Creating a person for face ${face.id} failed", e)
                _state.update { it.copy(busy = false) }
                say(UiText(R.string.action_failed))
            }
        }
    }

    private fun assignedMessage(person: PersonItem): UiText =
        if (person.name.isBlank()) UiText(R.string.people_msg_face_assigned_generic) else UiText(R.string.people_msg_face_assigned, person.name)

    /** Swaps [face] into the list in place of the face with the same id. */
    private fun replace(face: AssetFace) {
        _state.update { current ->
            val faces = (current.faces as? Load.Loaded)?.value ?: return@update current
            current.copy(faces = Load.Loaded(faces.map { if (it.id == face.id) face else it }))
        }
    }

    private fun say(text: UiText) {
        _messages.tryEmit(text)
    }

    private companion object {
        const val TAG = "FaceEditorViewModel"
    }
}
