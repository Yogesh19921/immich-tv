package app.immichtv.ui.albums

import android.util.Log
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.AlbumMember
import app.immichtv.core.data.actions.AlbumAssetOrder
import app.immichtv.core.data.actions.AlbumRole
import app.immichtv.core.data.actions.SharedLinkItem
import app.immichtv.core.data.actions.UserItem
import app.immichtv.ui.common.Load
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Duration
import java.time.LocalDateTime

/** The pages of the album options panel; [Menu] is the list of options. */
sealed interface AlbumOptionsPage {
    data object Menu : AlbumOptionsPage
    data object Rename : AlbumOptionsPage
    data object Description : AlbumOptionsPage

    /** Who the album is shared with: managed by the owner, read-only for everybody else. */
    data object People : AlbumOptionsPage

    /** One member: change the role or remove them. */
    data class Person(val userId: String) : AlbumOptionsPage

    /** Pick somebody to share the album with. */
    data object AddPeople : AlbumOptionsPage

    /** Choose how long the link works and what it allows. */
    data object LinkForm : AlbumOptionsPage
    data class LinkReady(val link: SharedLinkItem) : AlbumOptionsPage
    data object ConfirmDelete : AlbumOptionsPage
    data object ConfirmLeave : AlbumOptionsPage

    /** The comments and likes of the album. */
    data object Comments : AlbumOptionsPage
}

/** How long a new shared link works. */
enum class LinkExpiry(val duration: Duration?) {
    NEVER(null),
    HOUR(Duration.ofHours(1)),
    DAY(Duration.ofDays(1)),
    WEEK(Duration.ofDays(7)),
    MONTH(Duration.ofDays(30)),
    QUARTER(Duration.ofDays(90)),
    ;

    /** The next choice when cycling through them with one key; wraps around. */
    fun next(): LinkExpiry = entries[(ordinal + 1) % entries.size]
}

/** What the shared link form has chosen so far. A link that hides metadata cannot allow downloads either. */
data class LinkDraft(
    val expiry: LinkExpiry = LinkExpiry.NEVER,
    val allowDownload: Boolean = true,
    val showMetadata: Boolean = true,
)

/** Why the last change failed; the screen turns it into a message. */
enum class AlbumProblem { FAILED, DELETE_FAILED }

/**
 * Everything the album options panel does: the page the user is on (with a back stack), and every change to the
 * album (rename, description, photo order, comments on or off, sharing with people, shared links, delete, leave).
 *
 * A change shows busy, asks the server, tells the other screens albums changed ([AlbumGateway.notifyChanged]) and then
 * reads the album again, so [State.album] and the `onChanged` callback always carry what the server now says. If that
 * read fails the album is patched locally instead.
 *
 * @param start the page to open; Back from it leaves the panel.
 * @param onChanged called with every new version of the album.
 * @param onDeleted called after the album was deleted or the user left it: the album screen has to close.
 */
class AlbumOptionsModel(
    private val scope: CoroutineScope,
    private val gateway: AlbumGateway,
    album: AlbumItem,
    start: AlbumOptionsPage = AlbumOptionsPage.Menu,
    private val onChanged: (AlbumItem) -> Unit = {},
    private val onDeleted: () -> Unit = {},
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    /** A page with the key of the row that opened the page on top of it, so Back can put focus there again. */
    data class Step(val page: AlbumOptionsPage, val focusKey: String? = null)

    data class State(
        val album: AlbumItem,
        val steps: List<Step>,
        val busy: Boolean = false,
        val problem: AlbumProblem? = null,
        /** The people the album could be shared with next. */
        val candidates: Load<List<UserItem>> = Load.Loading,
        val newMemberRole: AlbumRole = AlbumRole.VIEWER,
        val link: LinkDraft = LinkDraft(),
    ) {
        val page: AlbumOptionsPage get() = steps.last().page

        /** The key of the row to focus when the current page is shown again after Back; null for the first row. */
        val restoreFocusKey: String? get() = steps.last().focusKey
    }

    private val _state = MutableStateFlow(State(album, listOf(Step(start))))
    val state: StateFlow<State> = _state.asStateFlow()

    private var users: List<UserItem>? = null

    /** Whether the signed-in user owns the album and may therefore change and share it. */
    val isOwner: Boolean get() = _state.value.album.ownerId == gateway.userId

    // ---- Navigation ------------------------------------------------------------------------

    /** Opens [page] on top of the current one; [fromKey] identifies the row that was activated. */
    fun open(page: AlbumOptionsPage, fromKey: String? = null) {
        _state.update { it.copy(steps = it.steps.dropLast(1) + it.steps.last().copy(focusKey = fromKey) + Step(page), problem = null) }
    }

    /** Goes back one page; false when already on the first page (the caller closes the panel). */
    fun back(): Boolean {
        if (_state.value.steps.size <= 1) return false
        if (_state.value.busy && _state.value.page.isConfirmation()) return true
        _state.update { it.copy(steps = it.steps.dropLast(1), problem = null) }
        return true
    }

    private fun AlbumOptionsPage.isConfirmation() = this == AlbumOptionsPage.ConfirmDelete || this == AlbumOptionsPage.ConfirmLeave

    private fun replacePage(page: AlbumOptionsPage) {
        _state.update { it.copy(steps = it.steps.dropLast(1) + Step(page)) }
    }

    // ---- Changes to the album --------------------------------------------------------------

    /** Renames the album; a blank name is refused. */
    fun rename(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val album = _state.value.album
        if (clean == album.name) {
            back()
            return
        }
        change(patch = { it.copy(name = clean) }, then = { back() }) { gateway.rename(album.id, clean) }
    }

    /** Sets the description; blank text clears it. */
    fun setDescription(text: String) {
        val album = _state.value.album
        val clean = text.trim()
        if (clean == album.description) {
            back()
            return
        }
        change(patch = { it.copy(description = clean) }, then = { back() }) { gateway.setDescription(album.id, clean) }
    }

    fun setOrder(order: AlbumAssetOrder) {
        val album = _state.value.album
        if (album.order == order) return
        change(patch = { it.copy(order = order) }) { gateway.setOrder(album.id, order) }
    }

    fun toggleOrder() = setOrder(
        if (_state.value.album.order == AlbumAssetOrder.NEWEST_FIRST) AlbumAssetOrder.OLDEST_FIRST else AlbumAssetOrder.NEWEST_FIRST,
    )

    fun toggleActivity() {
        val album = _state.value.album
        val enabled = !album.isActivityEnabled
        change(patch = { it.copy(isActivityEnabled = enabled) }) { gateway.setActivityEnabled(album.id, enabled) }
    }

    // ---- People ----------------------------------------------------------------------------

    /** Loads the people the album can be shared with: everyone except the owner and those who already have access. */
    fun loadCandidates() {
        val known = users
        if (known != null) {
            publishCandidates(known)
            return
        }
        _state.update { it.copy(candidates = Load.Loading) }
        scope.launch {
            try {
                val all = gateway.users()
                users = all
                publishCandidates(all)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading the users failed", e)
                _state.update { it.copy(candidates = Load.Failed) }
            }
        }
    }

    private fun publishCandidates(all: List<UserItem>) {
        _state.update { state ->
            val album = state.album
            val taken = album.members.map { it.userId }.toSet() + setOfNotNull(album.ownerId, gateway.userId)
            state.copy(candidates = Load.Loaded(all.filter { it.id !in taken }.sortedBy { it.name.lowercase() }))
        }
    }

    /** The role people get when they are added; the picker lets the user switch it. */
    fun toggleNewMemberRole() {
        _state.update { it.copy(newMemberRole = if (it.newMemberRole == AlbumRole.VIEWER) AlbumRole.EDITOR else AlbumRole.VIEWER) }
    }

    /** Shares the album with [user] as [State.newMemberRole] and returns to the list of people. */
    fun addMember(user: UserItem) {
        val state = _state.value
        val role = state.newMemberRole
        val member = AlbumMember(user.id, user.name, user.email, role)
        change(patch = { it.copy(shared = true, members = it.members + member) }, then = { back() }) {
            gateway.addMembers(state.album.id, listOf(user.id), role)
        }
    }

    fun removeMember(userId: String) {
        val albumId = _state.value.album.id
        change(patch = { it.copy(members = it.members.filter { m -> m.userId != userId }) }, then = { back() }) {
            gateway.removeMember(albumId, userId)
        }
    }

    fun setMemberRole(userId: String, role: AlbumRole) {
        val albumId = _state.value.album.id
        change(patch = { it.copy(members = it.members.map { m -> if (m.userId == userId) m.copy(role = role) else m }) }, then = { back() }) {
            gateway.setMemberRole(albumId, userId, role)
        }
    }

    // ---- Shared link -----------------------------------------------------------------------

    fun cycleExpiry() = _state.update { it.copy(link = it.link.copy(expiry = it.link.expiry.next())) }

    fun toggleAllowDownload() = _state.update {
        val link = it.link
        // Downloads need metadata: asking for downloads switches metadata on, as the server would otherwise refuse them.
        it.copy(link = if (link.allowDownload) link.copy(allowDownload = false) else link.copy(allowDownload = true, showMetadata = true))
    }

    fun toggleShowMetadata() = _state.update {
        val link = it.link
        it.copy(link = if (link.showMetadata) link.copy(showMetadata = false, allowDownload = false) else link.copy(showMetadata = true))
    }

    /** Creates the link with the current [State.link] choices and shows it. */
    fun createLink() {
        val state = _state.value
        val draft = state.link
        val expiresAt = draft.expiry.duration?.let { LocalDateTime.now(clock).plus(it) }
        change(patch = { it }, then = { link -> replacePage(AlbumOptionsPage.LinkReady(link)) }) {
            gateway.createLink(state.album.id, expiresAt, draft.allowDownload, draft.showMetadata)
        }
    }

    // ---- Leaving ---------------------------------------------------------------------------

    /** Deletes the album itself (the photos stay in the library). */
    fun delete() {
        val albumId = _state.value.album.id
        leaveAlbumScreen(AlbumProblem.DELETE_FAILED) { gateway.deleteAlbum(albumId) }
    }

    /** Stops being a member of an album somebody else shared. */
    fun leave() {
        val albumId = _state.value.album.id
        leaveAlbumScreen(AlbumProblem.FAILED) { gateway.removeMember(albumId, "me") }
    }

    private fun leaveAlbumScreen(problem: AlbumProblem, block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, problem = null) }
        scope.launch {
            try {
                // Not cancelled when the panel goes away: once asked, the album is gone and its screen must close.
                withContext(NonCancellable) {
                    block()
                    gateway.notifyChanged()
                    // Stays busy: the album is gone and its screen is closing.
                    onDeleted()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Leaving the album failed", e)
                _state.update { it.copy(busy = false, problem = problem) }
            }
        }
    }

    /**
     * Runs one change: [block] asks the server, then the album is read again (or patched with [patch] when that read
     * fails) and [then] gets the result of [block]. The change is carried through even if the panel is closed meanwhile,
     * so the screen behind it still hears about the new album.
     */
    private fun <T> change(patch: (AlbumItem) -> AlbumItem, then: (T) -> Unit = {}, block: suspend () -> T) {
        if (_state.value.busy) return
        val before = _state.value.album
        _state.update { it.copy(busy = true, problem = null) }
        scope.launch {
            try {
                withContext(NonCancellable) {
                    val result = block()
                    gateway.notifyChanged()
                    val fresh = reread(before.id) ?: patch(before)
                    _state.update { it.copy(album = fresh, busy = false) }
                    onChanged(fresh)
                    then(result)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Changing the album failed", e)
                _state.update { it.copy(busy = false, problem = AlbumProblem.FAILED) }
            }
        }
    }

    private suspend fun reread(id: String): AlbumItem? = try {
        gateway.album(id)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private companion object {
        const val TAG = "AlbumOptionsModel"
    }
}
