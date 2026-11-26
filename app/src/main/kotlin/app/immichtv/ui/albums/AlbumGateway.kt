package app.immichtv.ui.albums

import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.actions.ActivityItem
import app.immichtv.core.data.actions.AlbumAssetOrder
import app.immichtv.core.data.actions.AlbumRole
import app.immichtv.core.data.actions.SharedLinkItem
import app.immichtv.core.data.actions.UserItem
import app.immichtv.di.SessionServices
import app.immichtv.di.SessionServices.DataKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import java.time.LocalDateTime

/**
 * What the album screens (list, create, options, sharing) ask of the server. [ServicesGateway] is the real
 * implementation; the view models only know this interface, so tests can drive them with fakes.
 */
interface AlbumGateway {
    /** The signed-in user. */
    val userId: String

    /** Emits whenever some screen changed albums (created, renamed, shared, deleted, ...). */
    val albumChanges: Flow<Unit>

    suspend fun albums(): List<AlbumItem>

    suspend fun album(id: String): AlbumItem

    suspend fun createAlbum(name: String, description: String?): AlbumItem

    suspend fun rename(id: String, name: String)

    /** An empty [text] clears the description. */
    suspend fun setDescription(id: String, text: String)

    suspend fun setOrder(id: String, order: AlbumAssetOrder)

    suspend fun setActivityEnabled(id: String, enabled: Boolean)

    suspend fun deleteAlbum(id: String)

    /** Everyone the server lets the user share with (including the user). */
    suspend fun users(): List<UserItem>

    suspend fun addMembers(id: String, userIds: List<String>, role: AlbumRole)

    /** Removes a member; `"me"` leaves an album that was shared with the user. */
    suspend fun removeMember(id: String, userId: String)

    suspend fun setMemberRole(id: String, userId: String, role: AlbumRole)

    suspend fun createLink(id: String, expiresAt: LocalDateTime?, allowDownload: Boolean, showMetadata: Boolean): SharedLinkItem

    /** Tells the other screens that albums changed so they refresh what they show. */
    fun notifyChanged()
}

/** The comments and likes calls of a shared album. */
interface ActivityGateway {
    val userId: String

    /** Oldest first; with an [assetId] only the activity on that photo, otherwise everything in the album. */
    suspend fun activities(albumId: String, assetId: String?): List<ActivityItem>

    suspend fun addComment(albumId: String, assetId: String?, text: String)

    suspend fun setLike(albumId: String, assetId: String?, liked: Boolean)

    suspend fun deleteActivity(id: String)
}

/** The gateways over the signed-in session. */
class ServicesGateway(private val services: SessionServices) : AlbumGateway, ActivityGateway {
    private val actions get() = services.actions

    override val userId: String get() = services.client.session.userId

    override val albumChanges: Flow<Unit> = services.changes.filter { it == DataKind.ALBUMS }.map { }

    override suspend fun albums(): List<AlbumItem> = services.repository.albums()

    override suspend fun album(id: String): AlbumItem = services.repository.album(id)

    override suspend fun createAlbum(name: String, description: String?): AlbumItem = actions.createAlbum(name, description)

    override suspend fun rename(id: String, name: String) = actions.renameAlbum(id, name)

    override suspend fun setDescription(id: String, text: String) = actions.setAlbumDescription(id, text)

    override suspend fun setOrder(id: String, order: AlbumAssetOrder) = actions.setAlbumOrder(id, order)

    override suspend fun setActivityEnabled(id: String, enabled: Boolean) = actions.setAlbumActivityEnabled(id, enabled)

    override suspend fun deleteAlbum(id: String) = actions.deleteAlbum(id)

    override suspend fun users(): List<UserItem> = actions.searchUsers()

    override suspend fun addMembers(id: String, userIds: List<String>, role: AlbumRole) = actions.addAlbumMembers(id, userIds, role)

    override suspend fun removeMember(id: String, userId: String) = actions.removeAlbumMember(id, userId)

    override suspend fun setMemberRole(id: String, userId: String, role: AlbumRole) = actions.setAlbumMemberRole(id, userId, role)

    override suspend fun createLink(id: String, expiresAt: LocalDateTime?, allowDownload: Boolean, showMetadata: Boolean): SharedLinkItem =
        actions.createSharedLink(albumId = id, expiresAt = expiresAt, allowDownload = allowDownload, showMetadata = showMetadata)

    override fun notifyChanged() = services.notifyChanged(DataKind.ALBUMS)

    override suspend fun activities(albumId: String, assetId: String?): List<ActivityItem> = actions.activities(albumId, assetId)

    override suspend fun addComment(albumId: String, assetId: String?, text: String) = actions.addComment(albumId, assetId, text)

    override suspend fun setLike(albumId: String, assetId: String?, liked: Boolean) = actions.setLike(albumId, assetId, liked)

    override suspend fun deleteActivity(id: String) = actions.deleteActivity(id)
}
