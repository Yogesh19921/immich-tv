package app.immichtv.core.media

/** Image sizes the Immich server can render for an asset. */
enum class ImageSize(val query: String) {
    /** ~250 px WebP, for grids. */
    THUMBNAIL("thumbnail"),

    /** ~1440 px JPEG, for full-screen viewing on a 1080p screen. */
    PREVIEW("preview"),

    /** Full-resolution rendition (may redirect to the original). */
    FULLSIZE("fullsize"),
}

/**
 * Builds media URLs for one server. [apiBaseUrl] ends with `/` (e.g. `https://host/api/`).
 * `edited=true` makes the server return the non-destructively edited rendition when one exists.
 */
class MediaUrls(private val apiBaseUrl: String) {

    fun thumbnail(assetId: String, size: ImageSize = ImageSize.THUMBNAIL): String =
        "${apiBaseUrl}assets/$assetId/thumbnail?size=${size.query}&edited=true"

    fun original(assetId: String): String = "${apiBaseUrl}assets/$assetId/original?edited=true"

    /** Direct (progressive, range-capable) video stream. */
    fun videoPlayback(assetId: String): String = "${apiBaseUrl}assets/$assetId/video/playback"

    /** Adaptive HLS main playlist (server must have real-time transcoding enabled). */
    fun hlsPlaylist(assetId: String): String = "${apiBaseUrl}assets/$assetId/video/stream/main.m3u8"

    fun personThumbnail(personId: String): String = "${apiBaseUrl}people/$personId/thumbnail"

    fun profileImage(userId: String): String = "${apiBaseUrl}users/$userId/profile-image"
}
