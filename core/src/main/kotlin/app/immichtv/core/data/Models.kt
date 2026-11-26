package app.immichtv.core.data

import app.immichtv.core.data.actions.AlbumAssetOrder
import app.immichtv.core.data.actions.AlbumRole
import java.time.LocalDate
import java.time.LocalDateTime

data class AlbumItem(
    val id: String,
    val name: String,
    val description: String,
    val assetCount: Int,
    val coverAssetId: String?,
    val shared: Boolean,
    val startDate: LocalDate?,
    val endDate: LocalDate?,
    val isActivityEnabled: Boolean = false,
    val ownerId: String? = null,
    /** The people the album is shared with (not the owner), with what each may do. */
    val members: List<AlbumMember> = emptyList(),
    /** The owner's display name; null when the server did not list the owner. */
    val ownerName: String? = null,
    /** In which order the album lists its photos. */
    val order: AlbumAssetOrder = AlbumAssetOrder.NEWEST_FIRST,
    val createdAt: LocalDateTime? = null,
    /** When the album itself (name, photos, members, ...) last changed. */
    val updatedAt: LocalDateTime? = null,
) {
    /** True when [userId] may add photos to the album: the owner, or a member with the editor role. */
    fun canAddAssets(userId: String): Boolean =
        ownerId == userId || members.any { it.userId == userId && it.role == AlbumRole.EDITOR }
}

/** Someone an album is shared with. */
data class AlbumMember(val userId: String, val name: String, val email: String, val role: AlbumRole)

data class PersonItem(
    val id: String,
    /** Empty while the person has not been named. */
    val name: String,
    val isFavorite: Boolean = false,
    val isHidden: Boolean = false,
    val birthDate: LocalDate? = null,
)

data class PeoplePage(val people: List<PersonItem>, val hasNext: Boolean)

/** A "N years ago" story: [year] is the year the photos were taken. */
data class MemoryItem(
    val id: String,
    val year: Int,
    val memoryAt: LocalDate?,
    val assets: List<AssetItem>,
    val seen: Boolean,
)

/** One city of the Places screen with a representative photo. */
data class PlaceItem(val city: String, val country: String?, val cover: AssetItem)

data class ExploreData(val places: List<PlaceItem>, val recentlyAdded: List<AssetItem>)

data class MapMarker(val assetId: String, val latitude: Double, val longitude: Double, val city: String?, val country: String?)

data class TagItem(val id: String, val name: String, val value: String)

data class PartnerItem(val id: String, val name: String, val email: String, val inTimeline: Boolean)

/** Everything the viewer's info panel shows about one asset. */
data class AssetDetails(
    val id: String,
    val fileName: String,
    val mimeType: String?,
    val takenAt: LocalDateTime?,
    val description: String?,
    val width: Int?,
    val height: Int?,
    val fileSizeBytes: Long?,
    val make: String?,
    val model: String?,
    val lens: String?,
    val fNumber: Double?,
    val exposureTime: String?,
    val iso: Int?,
    val focalLength: Double?,
    val city: String?,
    val state: String?,
    val country: String?,
    val latitude: Double?,
    val longitude: Double?,
    val people: List<PersonItem>,
    val tags: List<TagItem>,
    val isFavorite: Boolean,
    val isArchived: Boolean,
    val isEdited: Boolean,
    val rating: Int?,
)

/** Which server features are switched on (drives which screens/filters the UI offers). */
data class ServerCapabilities(
    val smartSearch: Boolean = false,
    val ocr: Boolean = false,
    val map: Boolean = false,
    val trash: Boolean = true,
    val facialRecognition: Boolean = false,
    val realtimeTranscoding: Boolean = false,
    val version: String = "",
)
