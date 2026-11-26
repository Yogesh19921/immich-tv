package app.immichtv.ui.people

import android.util.Log
import app.immichtv.R
import app.immichtv.core.data.PersonItem
import app.immichtv.ui.common.Load
import app.immichtv.ui.viewer.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/** Where a person is shown on a screen, so that a [PersonEditor] can change what the user sees at once and undo it. */
interface PersonStore {
    fun find(id: String): PersonItem?

    /** Replaces the person [id] by what [transform] makes of them; does nothing when the screen does not show them. */
    fun update(id: String, transform: (PersonItem) -> PersonItem)

    /** Drops a person who no longer exists because they were merged into somebody else. */
    fun remove(id: String)
}

/** [source] was merged into [target]; only [target] exists any more. */
data class MergeResult(val source: PersonItem, val target: PersonItem)

/**
 * Everything the options of a person do (rename, favorite, hide, birthday, merge), shared by the screens that show
 * people. Edits show on screen at once through the [store] and are rolled back with a message when the server refuses
 * (like the viewer's actions); merging, which cannot be undone, waits for the server.
 *
 * Requests run one after another in [scope], which should outlive the panel that started them, so closing the
 * panel never leaves a half-applied change. The screen that owns the editor collects [messages] and [merged].
 *
 * @param notifyChanged called after every change the server accepted, so other screens (the home row) refresh
 */
class PersonEditor(
    private val gateway: PeopleGateway,
    private val scope: CoroutineScope,
    private val store: PersonStore,
    private val notifyChanged: () -> Unit,
) {
    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Short confirmations and errors to show as a toast. */
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    private val _merged = MutableSharedFlow<MergeResult>(extraBufferCapacity = 1)

    /** Emits when the server merged a person into another one. */
    val merged: SharedFlow<MergeResult> = _merged.asSharedFlow()

    private val _mergeTargets = MutableStateFlow<Load<List<PersonItem>>>(Load.Loading)

    /** The people somebody can be merged into: everybody but them and the hidden ones, named people first. */
    val mergeTargets: StateFlow<Load<List<PersonItem>>> = _mergeTargets.asStateFlow()

    private val _merging = MutableStateFlow(false)

    /** True while a merge request is running. */
    val merging: StateFlow<Boolean> = _merging.asStateFlow()

    private val requests = Mutex()

    /** Names [person]; an empty [name] makes them anonymous again. */
    fun rename(person: PersonItem, name: String) {
        val clean = name.trim()
        if (clean == person.name) return
        edit(
            person,
            change = { it.copy(name = clean) },
            undo = { it.copy(name = person.name) },
            success = UiText(if (clean.isEmpty()) R.string.people_msg_name_removed else R.string.people_msg_name_saved),
        ) { gateway.rename(person.id, clean) }
    }

    fun setFavorite(person: PersonItem, favorite: Boolean) {
        if (person.isFavorite == favorite) return
        edit(
            person,
            change = { it.copy(isFavorite = favorite) },
            undo = { it.copy(isFavorite = person.isFavorite) },
            success = UiText(if (favorite) R.string.immich_added_to_favorites else R.string.immich_removed_from_favorites),
        ) { gateway.setFavorite(person.id, favorite) }
    }

    fun setHidden(person: PersonItem, hidden: Boolean) {
        if (person.isHidden == hidden) return
        edit(
            person,
            change = { it.copy(isHidden = hidden) },
            undo = { it.copy(isHidden = person.isHidden) },
            success = UiText(if (hidden) R.string.people_msg_hidden else R.string.people_msg_shown),
        ) { gateway.setHidden(person.id, hidden) }
    }

    /** Sets the birth date; null removes it. */
    fun setBirthDate(person: PersonItem, date: LocalDate?) {
        if (person.birthDate == date) return
        edit(
            person,
            change = { it.copy(birthDate = date) },
            undo = { it.copy(birthDate = person.birthDate) },
            success = UiText(if (date == null) R.string.people_msg_birthday_removed else R.string.people_msg_birthday_saved),
        ) { gateway.setBirthDate(person.id, date) }
    }

    /** Loads the people [mergeTargets] lists for a merge of [personId]. */
    fun loadMergeTargets(personId: String) {
        _mergeTargets.value = Load.Loading
        scope.launch {
            _mergeTargets.value = try {
                Load.Loaded(pickerOrder(gateway.allPeople(), exclude = setOf(personId)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading the people to merge into failed", e)
                Load.Failed
            }
        }
    }

    /** Merges [source] into [target], who keeps their own name and picture. Reports through [merged] and [messages]. */
    fun merge(source: PersonItem, target: PersonItem) {
        if (source.id == target.id || !_merging.compareAndSet(expect = false, update = true)) return
        scope.launch {
            try {
                val done = requests.withLock { gateway.merge(target.id, source.id) }
                if (done) {
                    store.remove(source.id)
                    say(if (target.name.isBlank()) UiText(R.string.people_msg_merged_generic) else UiText(R.string.people_msg_merged, target.name))
                    notifyChanged()
                    _merged.tryEmit(MergeResult(source, target))
                } else {
                    say(UiText(R.string.action_failed))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Merging ${source.id} into ${target.id} failed", e)
                say(UiText(R.string.action_failed))
            } finally {
                _merging.value = false
            }
        }
    }

    private fun edit(
        person: PersonItem,
        change: (PersonItem) -> PersonItem,
        undo: (PersonItem) -> PersonItem,
        success: UiText,
        request: suspend () -> Unit,
    ) {
        store.update(person.id, change)
        scope.launch {
            try {
                requests.withLock { request() }
                say(success)
                notifyChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Changing ${person.id} failed", e)
                store.update(person.id, undo)
                say(UiText(R.string.action_failed))
            }
        }
    }

    private fun say(text: UiText) {
        _messages.tryEmit(text)
    }

    private companion object {
        const val TAG = "PersonEditor"
    }
}
