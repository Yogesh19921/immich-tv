package app.immichtv.ui.sharing

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.R
import app.immichtv.core.data.actions.ImmichActions
import app.immichtv.core.data.actions.SharedLinkItem
import app.immichtv.ui.common.Load
import app.immichtv.ui.viewer.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDateTime

/** What the shared links screen needs from the server; [ImmichActions] in the app, fakes in tests. */
interface SharedLinksBackend {
    suspend fun sharedLinks(): List<SharedLinkItem>

    /** Each change returns the link as the server now has it, which can differ from what was asked for. */
    suspend fun setAllowDownload(id: String, allow: Boolean): SharedLinkItem

    suspend fun setShowMetadata(id: String, show: Boolean): SharedLinkItem

    /** Makes the link expire at [expiresAt]; null lets it live forever. */
    suspend fun setExpiry(id: String, expiresAt: LocalDateTime?): SharedLinkItem

    suspend fun delete(id: String)
}

/** The shared links backend of a signed-in session. */
class ActionsSharedLinksBackend(private val actions: ImmichActions) : SharedLinksBackend {
    override suspend fun sharedLinks(): List<SharedLinkItem> = actions.sharedLinks()

    override suspend fun setAllowDownload(id: String, allow: Boolean): SharedLinkItem =
        actions.updateSharedLink(id, allowDownload = allow)

    override suspend fun setShowMetadata(id: String, show: Boolean): SharedLinkItem =
        actions.updateSharedLink(id, showMetadata = show)

    override suspend fun setExpiry(id: String, expiresAt: LocalDateTime?): SharedLinkItem =
        if (expiresAt == null) actions.updateSharedLink(id, neverExpires = true) else actions.updateSharedLink(id, expiresAt = expiresAt)

    override suspend fun delete(id: String) = actions.deleteSharedLink(id)
}

/** How long a link keeps working after the moment it is set. */
enum class ExpiryOption(val days: Int?) {
    NEVER(null),
    ONE_DAY(1),
    SEVEN_DAYS(7),
    THIRTY_DAYS(30),
    NINETY_DAYS(90),
    ;

    /** When a link set to this option stops working, counted from [now]; null if it never does. */
    fun expiresAt(now: LocalDateTime): LocalDateTime? = days?.let { now.plusDays(it.toLong()) }
}

/** The rows of a link's options panel; the one that opened a sub-panel is focused again when that closes. */
enum class LinkAction { QR_CODE, ALLOW_DOWNLOAD, SHOW_METADATA, EXPIRY, DELETE }

/** The side panel open over the list. Panels refer to their link by id, so a link that disappears closes its panel. */
sealed interface SharedLinkPanel {
    /** The link the panel is about; null while no panel is open. */
    val linkId: String?

    data object None : SharedLinkPanel {
        override val linkId: String? get() = null
    }

    /** The options of one link; [focus] is the row to put focus on. */
    data class Options(override val linkId: String, val focus: LinkAction = LinkAction.QR_CODE) : SharedLinkPanel

    data class QrCode(override val linkId: String) : SharedLinkPanel
    data class Expiry(override val linkId: String) : SharedLinkPanel
    data class ConfirmDelete(override val linkId: String) : SharedLinkPanel
}

/**
 * The user's shared links and what can be done to one: its QR code, download and metadata switches, expiry and deletion.
 * Changes are applied from the server's answer, so the list always shows what the server has. Only one change runs at a
 * time; taps that arrive meanwhile are ignored.
 */
class SharedLinksViewModel(
    private val backend: SharedLinksBackend,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {

    private val _links = MutableStateFlow<Load<List<SharedLinkItem>>>(Load.Loading)
    val links: StateFlow<Load<List<SharedLinkItem>>> = _links.asStateFlow()

    private val _panel = MutableStateFlow<SharedLinkPanel>(SharedLinkPanel.None)
    val panel: StateFlow<SharedLinkPanel> = _panel.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Short error messages to show as a toast. */
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    private var busy = false
    private var loadJob: Job? = null

    init {
        reload()
    }

    fun reload() {
        loadJob?.cancel()
        _links.value = Load.Loading
        loadJob = viewModelScope.launch {
            _links.value = try {
                Load.Loaded(backend.sharedLinks())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading the shared links failed", e)
                Load.Failed
            }
        }
    }

    /** True once the link's expiry date has passed. */
    fun isExpired(link: SharedLinkItem): Boolean = link.expiresAt?.isBefore(LocalDateTime.now(clock)) == true

    /** The moment [option] would make a link expire if it were chosen now. */
    fun expiryFor(option: ExpiryOption): LocalDateTime? = option.expiresAt(LocalDateTime.now(clock))

    // ---- Panels ----------------------------------------------------------------------------

    fun open(linkId: String) {
        _panel.value = SharedLinkPanel.Options(linkId)
    }

    fun showQrCode(linkId: String) {
        _panel.value = SharedLinkPanel.QrCode(linkId)
    }

    fun chooseExpiry(linkId: String) {
        _panel.value = SharedLinkPanel.Expiry(linkId)
    }

    fun askDelete(linkId: String) {
        _panel.value = SharedLinkPanel.ConfirmDelete(linkId)
    }

    /** One step back: from a sub-panel to the link's options, from the options to the list. */
    fun back() {
        _panel.value = when (val panel = _panel.value) {
            SharedLinkPanel.None, is SharedLinkPanel.Options -> SharedLinkPanel.None
            is SharedLinkPanel.QrCode -> SharedLinkPanel.Options(panel.linkId, LinkAction.QR_CODE)
            is SharedLinkPanel.Expiry -> SharedLinkPanel.Options(panel.linkId, LinkAction.EXPIRY)
            is SharedLinkPanel.ConfirmDelete -> SharedLinkPanel.Options(panel.linkId, LinkAction.DELETE)
        }
    }

    // ---- Changes ---------------------------------------------------------------------------

    fun setAllowDownload(link: SharedLinkItem, allow: Boolean) {
        change { backend.setAllowDownload(link.id, allow) }
    }

    fun setShowMetadata(link: SharedLinkItem, show: Boolean) {
        change { backend.setShowMetadata(link.id, show) }
    }

    fun setExpiry(link: SharedLinkItem, option: ExpiryOption) {
        _panel.value = SharedLinkPanel.Options(link.id, LinkAction.EXPIRY)
        change { backend.setExpiry(link.id, expiryFor(option)) }
    }

    fun delete(link: SharedLinkItem) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                backend.delete(link.id)
                _links.update { state -> if (state is Load.Loaded) Load.Loaded(state.value.filterNot { it.id == link.id }) else state }
                _panel.value = SharedLinkPanel.None
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Deleting shared link ${link.id} failed", e)
                _panel.value = SharedLinkPanel.Options(link.id, LinkAction.DELETE)
                _messages.tryEmit(UiText(R.string.action_failed))
            } finally {
                busy = false
            }
        }
    }

    private fun change(request: suspend () -> SharedLinkItem) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                val updated = request()
                _links.update { state ->
                    if (state is Load.Loaded) Load.Loaded(state.value.map { if (it.id == updated.id) updated else it }) else state
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Changing a shared link failed", e)
                _messages.tryEmit(UiText(R.string.action_failed))
            } finally {
                busy = false
            }
        }
    }

    private companion object {
        const val TAG = "SharedLinksViewModel"
    }
}
