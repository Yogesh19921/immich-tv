package app.immichtv.ui.people

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.core.data.PersonItem
import app.immichtv.ui.common.Load
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

/**
 * The People tab: loads everybody once (hidden people included, so switching "Show hidden people" is instant), keeps
 * them in the order of [visiblePeople], and applies the edits of its [editor] to the list straight away.
 *
 * @param notifyChanged called after a change the server accepted, so the home row refreshes
 * @param changes emits whenever people were changed elsewhere (the naming flow, a person's own screen); the list then
 *   reloads quietly, without a spinner
 */
class PeopleViewModel(
    private val gateway: PeopleGateway,
    notifyChanged: () -> Unit,
    changes: Flow<Unit> = emptyFlow(),
) : ViewModel() {

    /**
     * What the tab shows.
     *
     * @property list the people to show in order, hidden ones only while [showHidden]
     * @property hiddenCount how many people are hidden, whether they are shown or not
     * @property unnamedCount how many people the naming flow would ask about
     */
    data class State(
        val list: Load<List<PersonItem>> = Load.Loading,
        val showHidden: Boolean = false,
        val hiddenCount: Int = 0,
        val unnamedCount: Int = 0,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var everybody: List<PersonItem> = emptyList()
    private var loaded = false
    private var loadJob: Job? = null

    private val store = object : PersonStore {
        override fun find(id: String): PersonItem? = everybody.firstOrNull { it.id == id }

        override fun update(id: String, transform: (PersonItem) -> PersonItem) {
            everybody = everybody.map { if (it.id == id) transform(it) else it }
            publish()
        }

        override fun remove(id: String) {
            everybody = everybody.filter { it.id != id }
            publish()
        }
    }

    /** Applies the options of a person (rename, favorite, hide, birthday, merge) to this list. */
    val editor = PersonEditor(gateway, viewModelScope, store, notifyChanged)

    init {
        reload()
        viewModelScope.launch { changes.collect { refresh() } }
    }

    /** Loads the list again with a spinner (the Retry button). */
    fun reload() {
        _state.value = _state.value.copy(list = Load.Loading)
        load(quietly = false)
    }

    /** Loads the list again and swaps it in when it arrives; a failure keeps what is shown. */
    fun refresh() {
        load(quietly = true)
    }

    fun setShowHidden(show: Boolean) {
        if (_state.value.showHidden == show) return
        _state.value = _state.value.copy(showHidden = show)
        if (loaded) publish()
    }

    private fun load(quietly: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            try {
                everybody = gateway.allPeople()
                loaded = true
                publish()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading the people failed", e)
                if (!quietly || !loaded) _state.value = _state.value.copy(list = Load.Failed)
            }
        }
    }

    private fun publish() {
        val current = _state.value
        _state.value = current.copy(
            list = Load.Loaded(visiblePeople(everybody, current.showHidden)),
            hiddenCount = everybody.count { it.isHidden },
            unnamedCount = unnamedPeople(everybody).size,
        )
    }

    private companion object {
        const val TAG = "PeopleViewModel"
    }
}
