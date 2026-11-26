package app.immichtv.ui.people

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.core.data.PersonItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The person whose photos a screen shows: the person (for the header: face, name, birthday), how many photos they
 * are in, and the [editor] behind their options.
 */
class PersonDetailViewModel(
    private val personId: String,
    private val gateway: PeopleGateway,
    notifyChanged: () -> Unit,
) : ViewModel() {

    /**
     * @property person null until loaded, and when loading failed
     * @property photoCount null when the server could not tell
     */
    data class State(val person: PersonItem? = null, val photoCount: Int? = null, val failed: Boolean = false)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val store = object : PersonStore {
        override fun find(id: String): PersonItem? = _state.value.person?.takeIf { it.id == id }

        override fun update(id: String, transform: (PersonItem) -> PersonItem) {
            _state.update { current ->
                val person = current.person?.takeIf { it.id == id } ?: return@update current
                current.copy(person = transform(person))
            }
        }

        // A merged person is left by navigating away (see PersonEditor.merged); there is nothing to remove here.
        override fun remove(id: String) = Unit
    }

    val editor = PersonEditor(gateway, viewModelScope, store, notifyChanged)

    init {
        reload()
    }

    fun reload() {
        viewModelScope.launch {
            try {
                coroutineScope {
                    val person = async { gateway.person(personId) }
                    val count = async { orNull { gateway.photoCount(personId) } }
                    _state.value = State(person = person.await(), photoCount = count.await())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading person $personId failed", e)
                _state.update { it.copy(failed = true) }
            }
        }
    }

    private companion object {
        const val TAG = "PersonDetailViewModel"
    }
}
