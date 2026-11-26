package app.immichtv.ui.people

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.R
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
 * The "Name people" flow: asks about the people who have no name yet, one at a time ([NamingQueue]), and saves each
 * name as it is entered. Nothing is shown as named before the server accepted the name.
 *
 * @param notifyChanged called once, when the flow is left, if somebody was named, so the home row and the People tab
 *   refresh a single time instead of after every name
 */
class NamePeopleViewModel(
    private val gateway: PeopleGateway,
    private val notifyChanged: () -> Unit,
) : ViewModel() {

    sealed interface State {
        data object Loading : State
        data object Failed : State

        /** [saving] is true while the name of the current person is being sent. */
        data class Ready(val queue: NamingQueue, val saving: Boolean = false) : State
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Short errors to show as a toast. */
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    private var changedSomething = false

    init {
        load()
    }

    fun load() {
        _state.value = State.Loading
        viewModelScope.launch {
            _state.value = try {
                State.Ready(NamingQueue.of(gateway.allPeople()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading the people to name failed", e)
                State.Failed
            }
        }
    }

    /** Saves [text] as the name of the current person and moves on; blank text only moves on. */
    fun next(text: String) {
        val ready = _state.value as? State.Ready ?: return
        val person = ready.queue.current ?: return
        if (ready.saving) return
        val name = text.trim()
        when {
            name.isEmpty() -> skip()
            name == ready.queue.names[person.id] -> _state.value = ready.copy(queue = ready.queue.named(name))
            else -> {
                _state.value = ready.copy(saving = true)
                viewModelScope.launch {
                    try {
                        gateway.rename(person.id, name)
                        changedSomething = true
                        _state.value = ready.copy(queue = ready.queue.named(name), saving = false)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Naming ${person.id} failed", e)
                        _state.value = ready.copy(saving = false)
                        _messages.tryEmit(UiText(R.string.action_failed))
                    }
                }
            }
        }
    }

    /** Moves on without naming the current person. */
    fun skip() {
        val ready = _state.value as? State.Ready ?: return
        if (!ready.saving) _state.value = ready.copy(queue = ready.queue.skipped())
    }

    /** Goes back to the person before. */
    fun back() {
        val ready = _state.value as? State.Ready ?: return
        if (!ready.saving) _state.value = ready.copy(queue = ready.queue.back())
    }

    /** Tells the other screens about the names given; the screen calls it when the flow is left. */
    fun finish() {
        if (!changedSomething) return
        changedSomething = false
        notifyChanged()
    }

    override fun onCleared() {
        finish()
    }

    private companion object {
        const val TAG = "NamePeopleViewModel"
    }
}
