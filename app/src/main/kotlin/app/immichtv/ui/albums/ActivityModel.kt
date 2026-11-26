package app.immichtv.ui.albums

import android.util.Log
import app.immichtv.core.data.actions.ActivityItem
import app.immichtv.core.data.actions.ActivityType
import app.immichtv.ui.common.Load
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDateTime

/**
 * The comments and likes of one target as the panel shows them: the whole album when [assetId] is null, otherwise one
 * photo of it. [items] are in the order the server sent them (oldest first).
 *
 * The likes of the album itself are those without a photo: the likes of its photos belong to the photos.
 */
class ActivityView(val items: List<ActivityItem>, val userId: String, val assetId: String?) {
    /** The comments, oldest first, so the newest is last; capped so a huge thread cannot fill the heap. */
    val comments: List<ActivityItem> = items.filter { it.type == ActivityType.COMMENT }.takeLast(MAX_COMMENTS)

    private val likes: List<ActivityItem> = items.filter { it.type == ActivityType.LIKE && (assetId != null || it.assetId == null) }

    val likeCount: Int get() = likes.size

    val likedByMe: Boolean get() = likes.any { it.userId == userId }

    /** Who liked it, with the signed-in user first as `null` (the screen says "You"). */
    val likers: List<String?> = likes.sortedBy { it.userId != userId }.map { if (it.userId == userId) null else it.userName }.distinct()

    fun withMyLike(liked: Boolean, now: LocalDateTime): ActivityView {
        val others = items.filterNot { it.type == ActivityType.LIKE && it.userId == userId && (assetId != null || it.assetId == null) }
        val mine = ActivityItem(PENDING_LIKE_ID, ActivityType.LIKE, null, "", userId, now, assetId)
        return ActivityView(if (liked) others + mine else others, userId, assetId)
    }

    fun without(activityId: String): ActivityView = ActivityView(items.filterNot { it.id == activityId }, userId, assetId)

    companion object {
        const val MAX_COMMENTS = 300
        private const val PENDING_LIKE_ID = "pending-like"
    }
}

/** What went wrong with the last attempt. */
enum class ActivityProblem { COMMENT_FAILED, LIKE_FAILED, DELETE_FAILED }

/**
 * The state behind a comments panel: loads the activity of an album or of one photo in it, posts comments, toggles the
 * signed-in user's like and deletes comments. Likes and deletions show at once and are rolled back when the server
 * refuses; a comment appears when the server has accepted it (and the list was read again).
 */
class ActivityModel(
    private val scope: CoroutineScope,
    private val gateway: ActivityGateway,
    val albumId: String,
    val assetId: String?,
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    data class State(
        val view: Load<ActivityView> = Load.Loading,
        /** The comment being typed; kept when posting fails so it can be sent again. */
        val draft: String = "",
        val posting: Boolean = false,
        val problem: ActivityProblem? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var likeInFlight = false

    init {
        load()
    }

    /** Loads (again) behind the spinner. */
    fun load() {
        _state.update { it.copy(view = Load.Loading, problem = null) }
        scope.launch {
            try {
                _state.update { it.copy(view = Load.Loaded(read())) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading the activity failed", e)
                _state.update { it.copy(view = Load.Failed) }
            }
        }
    }

    fun setDraft(text: String) = _state.update { it.copy(draft = text) }

    /** Posts the draft as a comment (blank text is ignored). */
    fun post() {
        val text = _state.value.draft.trim()
        if (text.isEmpty() || _state.value.posting) return
        _state.update { it.copy(posting = true, problem = null) }
        scope.launch {
            try {
                gateway.addComment(albumId, assetId, text)
                val fresh = readOrNull()
                _state.update { state ->
                    state.copy(
                        posting = false,
                        // Text typed while the comment was on its way stays.
                        draft = if (state.draft.trim() == text) "" else state.draft,
                        view = fresh?.let { Load.Loaded(it) } ?: state.view,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Posting the comment failed", e)
                _state.update { it.copy(posting = false, problem = ActivityProblem.COMMENT_FAILED) }
            }
        }
    }

    /** Likes the target, or takes the like back when it is already liked. */
    fun toggleLike() {
        val before = (_state.value.view as? Load.Loaded)?.value ?: return
        if (likeInFlight) return
        likeInFlight = true
        val liked = !before.likedByMe
        _state.update { it.copy(view = Load.Loaded(before.withMyLike(liked, LocalDateTime.now(clock))), problem = null) }
        scope.launch {
            try {
                gateway.setLike(albumId, assetId, liked)
                // The server's own entry replaces the placeholder (it has the real id).
                readOrNull()?.let { fresh -> _state.update { it.copy(view = Load.Loaded(fresh)) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Changing the like failed", e)
                val truth = readOrNull() ?: before
                _state.update { it.copy(view = Load.Loaded(truth), problem = ActivityProblem.LIKE_FAILED) }
            } finally {
                likeInFlight = false
            }
        }
    }

    /** Deletes a comment (users can delete their own; the album owner any). */
    fun delete(activityId: String) {
        val before = (_state.value.view as? Load.Loaded)?.value ?: return
        _state.update { it.copy(view = Load.Loaded(before.without(activityId)), problem = null) }
        scope.launch {
            try {
                gateway.deleteActivity(activityId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Deleting the comment failed", e)
                val truth = readOrNull() ?: before
                _state.update { it.copy(view = Load.Loaded(truth), problem = ActivityProblem.DELETE_FAILED) }
            }
        }
    }

    private suspend fun read(): ActivityView = ActivityView(gateway.activities(albumId, assetId), gateway.userId, assetId)

    private suspend fun readOrNull(): ActivityView? = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private companion object {
        const val TAG = "ActivityModel"
    }
}
