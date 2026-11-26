package app.immichtv.ui.albums

import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.AlbumMember
import app.immichtv.core.data.actions.ActivityItem
import app.immichtv.core.data.actions.ActivityType
import app.immichtv.core.data.actions.AlbumAssetOrder
import app.immichtv.core.data.actions.AlbumRole
import app.immichtv.core.data.actions.SharedLinkItem
import app.immichtv.core.data.actions.SharedLinkType
import app.immichtv.core.data.actions.UserItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime

const val ME = "me-id"
const val ALEX = "alex-id"
const val SAM = "sam-id"

/** Runs `Dispatchers.Main` (what `viewModelScope` uses) on a test dispatcher that executes coroutines eagerly. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(UnconfinedTestDispatcher())

    override fun finished(description: Description) = Dispatchers.resetMain()
}

fun anAlbum(
    id: String,
    name: String = id,
    owner: String? = ME,
    ownerName: String? = if (owner == ME) "Me" else "Somebody",
    count: Int = 0,
    start: LocalDate? = null,
    end: LocalDate? = null,
    created: LocalDateTime? = null,
    updated: LocalDateTime? = null,
    shared: Boolean = false,
    activity: Boolean = true,
    members: List<AlbumMember> = emptyList(),
    order: AlbumAssetOrder = AlbumAssetOrder.NEWEST_FIRST,
    description: String = "",
) = AlbumItem(
    id = id,
    name = name,
    description = description,
    assetCount = count,
    coverAssetId = null,
    shared = shared || members.isNotEmpty(),
    startDate = start,
    endDate = end,
    isActivityEnabled = activity,
    ownerId = owner,
    members = members,
    ownerName = ownerName,
    order = order,
    createdAt = created,
    updatedAt = updated,
)

fun member(id: String, name: String = id, role: AlbumRole = AlbumRole.VIEWER) = AlbumMember(id, name, "$name@example.com", role)

fun user(id: String, name: String = id) = UserItem(id, name, "$name@example.com")

fun comment(id: String, userId: String = ALEX, text: String = "text $id", assetId: String? = null, name: String = userId) =
    ActivityItem(id, ActivityType.COMMENT, text, name, userId, LocalDateTime.of(2026, 11, 25, 12, 0), assetId)

fun like(id: String, userId: String = ALEX, assetId: String? = null, name: String = userId) =
    ActivityItem(id, ActivityType.LIKE, null, name, userId, LocalDateTime.of(2026, 11, 25, 12, 0), assetId)

/**
 * A server in memory behind both gateways: changes are applied to [albums] and [activity], so reading again shows what a
 * real server would. [calls] records every call; [failing] makes the named calls throw; [gate] holds the next call back.
 */
class FakeGateway(override val userId: String = ME) : AlbumGateway, ActivityGateway {
    val albums = LinkedHashMap<String, AlbumItem>()
    val allUsers = mutableListOf(user(ME, "Me"), user(ALEX, "Alex"), user(SAM, "Sam"))
    val activity = mutableListOf<ActivityItem>()
    val calls = mutableListOf<String>()
    val failing = mutableSetOf<String>()
    var notified = 0
    private var nextActivityId = 1

    var link: SharedLinkItem = SharedLinkItem(
        id = "link-1", key = "key", slug = null, url = "http://server/share/key", type = SharedLinkType.ALBUM, albumName = null,
        assetCount = 0, description = null, expiresAt = null, allowDownload = true, showMetadata = true, hasPassword = false,
    )

    /** What the last [createLink] was asked for. */
    var lastLinkRequest: LinkRequest? = null

    data class LinkRequest(val albumId: String, val expiresAt: LocalDateTime?, val allowDownload: Boolean, val showMetadata: Boolean)

    /** When set, the next call waits for it. */
    var gate: CompletableDeferred<Unit>? = null

    val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    override val albumChanges: Flow<Unit> get() = changes

    private suspend fun enter(name: String, detail: String = "") {
        calls += if (detail.isEmpty()) name else "$name($detail)"
        gate?.let { held ->
            gate = null
            held.await()
        }
        if (name in failing) throw IOException("$name failed")
    }

    private fun update(id: String, change: (AlbumItem) -> AlbumItem) {
        albums[id] = change(albums.getValue(id))
    }

    override suspend fun albums(): List<AlbumItem> {
        enter("albums")
        return albums.values.toList()
    }

    override suspend fun album(id: String): AlbumItem {
        enter("album", id)
        return albums.getValue(id)
    }

    override suspend fun createAlbum(name: String, description: String?): AlbumItem {
        enter("createAlbum", "$name|$description")
        val created = anAlbum("new-${albums.size}", name = name, description = description.orEmpty())
        albums[created.id] = created
        return created
    }

    override suspend fun rename(id: String, name: String) {
        enter("rename", "$id|$name")
        update(id) { it.copy(name = name) }
    }

    override suspend fun setDescription(id: String, text: String) {
        enter("setDescription", "$id|$text")
        update(id) { it.copy(description = text) }
    }

    override suspend fun setOrder(id: String, order: AlbumAssetOrder) {
        enter("setOrder", "$id|$order")
        update(id) { it.copy(order = order) }
    }

    override suspend fun setActivityEnabled(id: String, enabled: Boolean) {
        enter("setActivityEnabled", "$id|$enabled")
        update(id) { it.copy(isActivityEnabled = enabled) }
    }

    override suspend fun deleteAlbum(id: String) {
        enter("deleteAlbum", id)
        albums.remove(id)
    }

    override suspend fun users(): List<UserItem> {
        enter("users")
        return allUsers.toList()
    }

    override suspend fun addMembers(id: String, userIds: List<String>, role: AlbumRole) {
        enter("addMembers", "$id|${userIds.joinToString()}|$role")
        update(id) { album ->
            val added = userIds.map { uid -> allUsers.first { it.id == uid }.let { AlbumMember(it.id, it.name, it.email, role) } }
            album.copy(shared = true, members = album.members + added)
        }
    }

    override suspend fun removeMember(id: String, userId: String) {
        enter("removeMember", "$id|$userId")
        if (userId == "me") {
            albums.remove(id)
        } else {
            update(id) { album -> album.copy(members = album.members.filter { it.userId != userId }) }
        }
    }

    override suspend fun setMemberRole(id: String, userId: String, role: AlbumRole) {
        enter("setMemberRole", "$id|$userId|$role")
        update(id) { album -> album.copy(members = album.members.map { if (it.userId == userId) it.copy(role = role) else it }) }
    }

    override suspend fun createLink(id: String, expiresAt: LocalDateTime?, allowDownload: Boolean, showMetadata: Boolean): SharedLinkItem {
        enter("createLink", id)
        lastLinkRequest = LinkRequest(id, expiresAt, allowDownload, showMetadata)
        update(id) { it.copy(shared = true) }
        return link.copy(expiresAt = expiresAt, allowDownload = allowDownload, showMetadata = showMetadata)
    }

    override fun notifyChanged() {
        notified++
    }

    // ---- Activity --------------------------------------------------------------------------

    override suspend fun activities(albumId: String, assetId: String?): List<ActivityItem> {
        enter("activities", "$albumId|$assetId")
        return activity.filter { assetId == null || it.assetId == assetId }
    }

    override suspend fun addComment(albumId: String, assetId: String?, text: String) {
        enter("addComment", "$albumId|$assetId|$text")
        activity += comment("n${nextActivityId++}", userId = userId, text = text, assetId = assetId)
    }

    override suspend fun setLike(albumId: String, assetId: String?, liked: Boolean) {
        enter("setLike", "$albumId|$assetId|$liked")
        activity.removeAll { it.type == ActivityType.LIKE && it.userId == userId && it.assetId == assetId }
        if (liked) activity += like("n${nextActivityId++}", userId = userId, assetId = assetId)
    }

    override suspend fun deleteActivity(id: String) {
        enter("deleteActivity", id)
        activity.removeAll { it.id == id }
    }
}
