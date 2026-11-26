package app.immichtv.ui.people

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.R
import app.immichtv.core.data.PersonItem
import app.immichtv.ui.viewer.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * "Use as person photo" for one photo: finds the people the server recognised in it and makes the photo the picture of
 * one of them. With a single person, or when [preferredPersonId] (the person whose photos are being viewed) is in the
 * photo, nobody has to be chosen.
 *
 * @param notifyChanged called after the picture was changed, so the home row refreshes
 */
class PersonPhotoViewModel(
    private val assetId: String,
    private val preferredPersonId: String?,
    private val gateway: PeopleGateway,
    private val notifyChanged: () -> Unit,
) : ViewModel() {

    sealed interface State {
        data object Loading : State
        data object Failed : State

        /** The server found nobody in the photo. */
        data object NoPeople : State

        /** More than one person is in the photo: the user picks whose picture it becomes. */
        data class Choose(val people: List<PersonItem>) : State

        data class Saving(val person: PersonItem) : State

        /** [person]'s picture is now this photo's face. */
        data class Done(val person: PersonItem) : State
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Short errors to show as a toast. */
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    init {
        load()
    }

    fun load() {
        _state.value = State.Loading
        viewModelScope.launch {
            val people = try {
                gateway.facesOf(assetId)
                    .filter { it.personId != null }
                    .distinctBy { it.personId }
                    .map { PersonItem(id = it.personId!!, name = it.personName.orEmpty()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading the faces of $assetId failed", e)
                _state.value = State.Failed
                return@launch
            }
            val only = people.singleOrNull() ?: people.firstOrNull { it.id == preferredPersonId }
            when {
                people.isEmpty() -> _state.value = State.NoPeople
                only != null -> use(only, others = people)
                else -> _state.value = State.Choose(people)
            }
        }
    }

    /** Makes the photo the picture of [person]. */
    fun use(person: PersonItem) {
        val choose = _state.value as? State.Choose ?: return
        use(person, choose.people)
    }

    private fun use(person: PersonItem, others: List<PersonItem>) {
        _state.value = State.Saving(person)
        viewModelScope.launch {
            try {
                gateway.setFeaturePhoto(person.id, assetId)
                _state.value = State.Done(person)
                notifyChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Using $assetId as the picture of ${person.id} failed", e)
                _messages.tryEmit(UiText(R.string.action_failed))
                _state.value = State.Choose(others)
            }
        }
    }

    private companion object {
        const val TAG = "PersonPhotoViewModel"
    }
}
