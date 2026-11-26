package app.immichtv.ui.sharing

import app.immichtv.core.data.PartnerItem
import app.immichtv.core.data.actions.SharedLinkItem
import app.immichtv.core.data.actions.SharedLinkType
import app.immichtv.core.data.actions.UserItem
import kotlinx.coroutines.CompletableDeferred
import java.time.LocalDateTime

internal fun aSharedLink(
    id: String,
    albumName: String? = null,
    expiresAt: LocalDateTime? = null,
    allowDownload: Boolean = true,
    showMetadata: Boolean = true,
    hasPassword: Boolean = false,
) = SharedLinkItem(
    id = id,
    key = "key-$id",
    slug = null,
    url = "https://photos.example.com/share/key-$id",
    type = if (albumName != null) SharedLinkType.ALBUM else SharedLinkType.INDIVIDUAL,
    albumName = albumName,
    assetCount = 3,
    description = null,
    expiresAt = expiresAt,
    allowDownload = allowDownload,
    showMetadata = showMetadata,
    hasPassword = hasPassword,
)

internal fun aPartner(id: String, name: String, inTimeline: Boolean = false) = PartnerItem(id, name, "$id@example.com", inTimeline)

internal fun aUser(id: String, name: String) = UserItem(id, name, "$id@example.com")

/**
 * A server with some shared links; changes behave like the real one. [failure] makes every request fail and
 * [gate] holds the changes back until it is completed.
 */
internal class FakeLinksBackend(var links: List<SharedLinkItem>) : SharedLinksBackend {
    var failure: Exception? = null
    var gate: CompletableDeferred<Unit>? = null
    var requests = 0
    val expiries = mutableListOf<Pair<String, LocalDateTime?>>()
    val deleted = mutableListOf<String>()

    override suspend fun sharedLinks(): List<SharedLinkItem> {
        failure?.let { throw it }
        return links
    }

    override suspend fun setAllowDownload(id: String, allow: Boolean) = change(id) { it.copy(allowDownload = allow) }

    // The server turns downloads off together with the metadata.
    override suspend fun setShowMetadata(id: String, show: Boolean) =
        change(id) { it.copy(showMetadata = show, allowDownload = it.allowDownload && show) }

    override suspend fun setExpiry(id: String, expiresAt: LocalDateTime?): SharedLinkItem {
        expiries += id to expiresAt
        return change(id) { it.copy(expiresAt = expiresAt) }
    }

    override suspend fun delete(id: String) {
        requests++
        gate?.await()
        failure?.let { throw it }
        deleted += id
        links = links.filterNot { it.id == id }
    }

    private suspend fun change(id: String, transform: (SharedLinkItem) -> SharedLinkItem): SharedLinkItem {
        requests++
        gate?.await()
        failure?.let { throw it }
        val updated = transform(links.first { it.id == id })
        links = links.map { if (it.id == id) updated else it }
        return updated
    }
}

/** A server with partners in both directions and some users to pick from; [failure] and [gate] work as in [FakeLinksBackend]. */
internal class FakePartnersBackend(
    var sharedWithMe: List<PartnerItem> = emptyList(),
    var sharedByMe: List<PartnerItem> = emptyList(),
    var users: List<UserItem> = emptyList(),
) : PartnersBackend {
    var failure: Exception? = null
    var gate: CompletableDeferred<Unit>? = null
    val timelineRequests = mutableListOf<Pair<String, Boolean>>()
    val added = mutableListOf<String>()
    val removed = mutableListOf<String>()

    override suspend fun sharedWithMe(): List<PartnerItem> {
        failure?.let { throw it }
        return sharedWithMe
    }

    override suspend fun sharedByMe(): List<PartnerItem> {
        failure?.let { throw it }
        return sharedByMe
    }

    override suspend fun users(): List<UserItem> {
        failure?.let { throw it }
        return users
    }

    override suspend fun setInTimeline(userId: String, inTimeline: Boolean) {
        timelineRequests += userId to inTimeline
        gate?.await()
        failure?.let { throw it }
    }

    override suspend fun add(userId: String) {
        failure?.let { throw it }
        added += userId
    }

    override suspend fun remove(userId: String) {
        failure?.let { throw it }
        removed += userId
    }
}
