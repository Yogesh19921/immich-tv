package app.immichtv.ui.sharing

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.R
import app.immichtv.core.data.ImmichRepository
import app.immichtv.core.data.PartnerItem
import app.immichtv.core.data.actions.ImmichActions
import app.immichtv.core.data.actions.UserItem
import app.immichtv.ui.common.Load
import app.immichtv.ui.viewer.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the partners screen needs from the server; the repository and actions in the app, fakes in tests. */
interface PartnersBackend {
    /** The people who share their library with the user. */
    suspend fun sharedWithMe(): List<PartnerItem>

    /** The people the user shares their library with. */
    suspend fun sharedByMe(): List<PartnerItem>

    /** The users the server lets this account pick from. */
    suspend fun users(): List<UserItem>

    /** Shows or hides the photos [userId] shares with the user in the user's own timeline. */
    suspend fun setInTimeline(userId: String, inTimeline: Boolean)

    suspend fun add(userId: String)

    suspend fun remove(userId: String)
}

/** The partners backend of a signed-in session. */
class ServicesPartnersBackend(private val repository: ImmichRepository, private val actions: ImmichActions) : PartnersBackend {
    override suspend fun sharedWithMe(): List<PartnerItem> = repository.partners()

    override suspend fun sharedByMe(): List<PartnerItem> = repository.partnersSharedByMe()

    override suspend fun users(): List<UserItem> = actions.searchUsers()

    override suspend fun setInTimeline(userId: String, inTimeline: Boolean) = actions.setPartnerInTimeline(userId, inTimeline)

    override suspend fun add(userId: String) = actions.addPartner(userId)

    override suspend fun remove(userId: String) = actions.removePartner(userId)
}

/** Both directions of partner sharing, each sorted by name. */
data class PartnersData(val sharedWithMe: List<PartnerItem>, val sharedByMe: List<PartnerItem>)

/** The side panel open over the partners screen. */
sealed interface PartnersPanel {
    data object None : PartnersPanel

    /** Pick a user to share the library with; see [PartnersViewModel.candidates]. */
    data object Picker : PartnersPanel

    data class ConfirmRemove(val partner: PartnerItem) : PartnersPanel
}

/**
 * Partner sharing: who shares their library with the user (and whether it shows in the user's timeline) and who the user
 * shares with (add, remove). Changes show at once and are undone with a message when the server refuses them.
 *
 * @param myUserId the signed-in user, who is never offered as a partner.
 * @param onTimelineChanged called after the server accepted a "show in timeline" change, so the screens that list photos
 *   can refresh: partners' photos come and go with it.
 */
class PartnersViewModel(
    private val backend: PartnersBackend,
    private val myUserId: String,
    private val onTimelineChanged: () -> Unit,
) : ViewModel() {

    private val _state = MutableStateFlow<Load<PartnersData>>(Load.Loading)
    val state: StateFlow<Load<PartnersData>> = _state.asStateFlow()

    private val _panel = MutableStateFlow<PartnersPanel>(PartnersPanel.None)
    val panel: StateFlow<PartnersPanel> = _panel.asStateFlow()

    private val _candidates = MutableStateFlow<Load<List<UserItem>>>(Load.Loading)

    /** The users that can be added: everyone the server lists except the user and the people already shared with. */
    val candidates: StateFlow<Load<List<UserItem>>> = _candidates.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Short error messages to show as a toast. */
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    private var loadJob: Job? = null
    private var candidatesJob: Job? = null
    private val togglesInFlight = HashSet<String>()
    private var busy = false

    init {
        reload()
    }

    fun reload() {
        loadJob?.cancel()
        _state.value = Load.Loading
        loadJob = viewModelScope.launch {
            _state.value = try {
                coroutineScope {
                    val withMe = async { backend.sharedWithMe() }
                    val byMe = async { backend.sharedByMe() }
                    Load.Loaded(PartnersData(withMe.await().sortedByName(), byMe.await().sortedByName()))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading the partners failed", e)
                Load.Failed
            }
        }
    }

    // ---- People who share with the user ----------------------------------------------------

    fun setInTimeline(partner: PartnerItem, inTimeline: Boolean) {
        if (!togglesInFlight.add(partner.id)) return
        updateSharedWithMe(partner.id, inTimeline)
        viewModelScope.launch {
            try {
                backend.setInTimeline(partner.id, inTimeline)
                onTimelineChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Changing whether ${partner.id} shows in the timeline failed", e)
                updateSharedWithMe(partner.id, !inTimeline)
                _messages.tryEmit(UiText(R.string.action_failed))
            } finally {
                togglesInFlight.remove(partner.id)
            }
        }
    }

    private fun updateSharedWithMe(userId: String, inTimeline: Boolean) {
        _state.update { state ->
            if (state !is Load.Loaded) return@update state
            val data = state.value
            Load.Loaded(data.copy(sharedWithMe = data.sharedWithMe.map { if (it.id == userId) it.copy(inTimeline = inTimeline) else it }))
        }
    }

    // ---- People the user shares with -------------------------------------------------------

    fun openPicker() {
        _panel.value = PartnersPanel.Picker
        loadCandidates()
    }

    fun loadCandidates() {
        candidatesJob?.cancel()
        _candidates.value = Load.Loading
        candidatesJob = viewModelScope.launch {
            _candidates.value = try {
                val shared = (_state.value as? Load.Loaded)?.value?.sharedByMe.orEmpty().map { it.id }.toSet()
                val users = backend.users().filter { it.id != myUserId && it.id !in shared }
                Load.Loaded(users.sortedBy { it.name.lowercase() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading the users failed", e)
                Load.Failed
            }
        }
    }

    fun add(user: UserItem) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                backend.add(user.id)
                _state.update { state ->
                    if (state !is Load.Loaded) return@update state
                    val data = state.value
                    val added = PartnerItem(user.id, user.name, user.email, inTimeline = false)
                    Load.Loaded(data.copy(sharedByMe = (data.sharedByMe.filterNot { it.id == user.id } + added).sortedByName()))
                }
                _panel.value = PartnersPanel.None
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Sharing with ${user.id} failed", e)
                _messages.tryEmit(UiText(R.string.action_failed))
            } finally {
                busy = false
            }
        }
    }

    fun askRemove(partner: PartnerItem) {
        _panel.value = PartnersPanel.ConfirmRemove(partner)
    }

    fun remove(partner: PartnerItem) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                backend.remove(partner.id)
                _state.update { state ->
                    if (state !is Load.Loaded) return@update state
                    val data = state.value
                    Load.Loaded(data.copy(sharedByMe = data.sharedByMe.filterNot { it.id == partner.id }))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Stopping sharing with ${partner.id} failed", e)
                _messages.tryEmit(UiText(R.string.action_failed))
            } finally {
                _panel.value = PartnersPanel.None
                busy = false
            }
        }
    }

    fun closePanel() {
        _panel.value = PartnersPanel.None
    }

    private fun List<PartnerItem>.sortedByName(): List<PartnerItem> = sortedBy { it.name.lowercase() }

    private companion object {
        const val TAG = "PartnersViewModel"
    }
}
