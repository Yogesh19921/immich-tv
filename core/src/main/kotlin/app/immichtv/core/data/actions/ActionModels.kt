package app.immichtv.core.data.actions

import java.time.LocalDateTime

/** A user of the server, as offered in the album share picker. */
data class UserItem(val id: String, val name: String, val email: String)

/** What a member of a shared album may do; the owner's role cannot be assigned. */
enum class AlbumRole {
    /** Can add and remove photos. */
    EDITOR,

    /** Can only look at the album. */
    VIEWER,
}

/** In which order an album lists its photos. */
enum class AlbumAssetOrder { NEWEST_FIRST, OLDEST_FIRST }

/** What someone did on a shared album or on one of its photos. */
enum class ActivityType { COMMENT, LIKE }

/** One comment or like on a shared album or on a photo in it. */
data class ActivityItem(
    val id: String,
    val type: ActivityType,
    /** The text of a [ActivityType.COMMENT]; null for likes. */
    val comment: String?,
    val userName: String,
    val userId: String,
    /** When it was posted, in the device's time zone. */
    val createdAt: LocalDateTime?,
    /** The photo it refers to; null for activity on the album itself. */
    val assetId: String? = null,
)

/** Whether a shared link covers a whole album or hand-picked photos. */
enum class SharedLinkType { ALBUM, INDIVIDUAL }

/** A public link to an album or to a set of photos. */
data class SharedLinkItem(
    val id: String,
    /** The secret that makes up the link; anyone who knows it can view what it shares. */
    val key: String,
    /** The custom name some links have instead of [key] in their address. */
    val slug: String?,
    /** The address to show or encode in a QR code. */
    val url: String,
    val type: SharedLinkType,
    /** Name of the shared album; null for individual photos. */
    val albumName: String?,
    val assetCount: Int,
    val description: String?,
    /** When the link stops working, in the device's time zone; null if it never expires. */
    val expiresAt: LocalDateTime?,
    val allowDownload: Boolean,
    val showMetadata: Boolean,
    val hasPassword: Boolean,
    val allowUpload: Boolean = false,
)

/** A rectangle in pixels of the image it belongs to: (x1, y1) is the top-left, (x2, y2) the bottom-right corner. */
data class BoundingBox(val x1: Int, val y1: Int, val x2: Int, val y2: Int)

/** A face the server found in a photo, with the person it was matched to (if any). */
data class AssetFace(
    val id: String,
    val personId: String?,
    /** Null when the face is unassigned or the person has no name yet. */
    val personName: String?,
    val boundingBox: BoundingBox,
    /** Size of the image [boundingBox] refers to. */
    val imageWidth: Int,
    val imageHeight: Int,
)

/** Whether the locked folder (protected by a PIN) is set up and currently open for this session. */
data class AuthState(val hasPin: Boolean, val isElevated: Boolean)

/**
 * What a bulk request did to each item. The server answers such requests with HTTP 200 even when some
 * items were refused, so callers that care should look at [failed].
 */
data class BulkResult(
    val succeeded: Int,
    /** Items that were already in the requested state (for example already in the album). */
    val duplicates: Int = 0,
    /** Items the server refused: not found, no permission or invalid. */
    val failed: Int = 0,
) {
    val allSucceeded: Boolean get() = failed == 0

    companion object {
        /** The result of a request that was skipped because there was nothing to do. */
        val NONE = BulkResult(succeeded = 0)
    }
}
