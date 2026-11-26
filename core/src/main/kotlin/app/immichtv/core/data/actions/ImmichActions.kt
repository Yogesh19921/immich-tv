package app.immichtv.core.data.actions

import app.immichtv.core.api.generated.ActivityCreateDto
import app.immichtv.core.api.generated.ActivityResponseDto
import app.immichtv.core.api.generated.AddUsersDto
import app.immichtv.core.api.generated.AlbumResponseDto
import app.immichtv.core.api.generated.AlbumUserAddDto
import app.immichtv.core.api.generated.AlbumUserRole
import app.immichtv.core.api.generated.AssetBulkDeleteDto
import app.immichtv.core.api.generated.AssetBulkUpdateDto
import app.immichtv.core.api.generated.AssetFaceResponseDto
import app.immichtv.core.api.generated.AssetOrder
import app.immichtv.core.api.generated.AssetVisibility
import app.immichtv.core.api.generated.BulkIdErrorReason
import app.immichtv.core.api.generated.BulkIdResponseDto
import app.immichtv.core.api.generated.BulkIdsDto
import app.immichtv.core.api.generated.CreateAlbumDto
import app.immichtv.core.api.generated.FaceDto
import app.immichtv.core.api.generated.ImmichApi
import app.immichtv.core.api.generated.MemoryUpdateDto
import app.immichtv.core.api.generated.MergePersonDto
import app.immichtv.core.api.generated.PartnerCreateDto
import app.immichtv.core.api.generated.PartnerUpdateDto
import app.immichtv.core.api.generated.PersonCreateDto
import app.immichtv.core.api.generated.PersonUpdateDto
import app.immichtv.core.api.generated.PinCodeSetupDto
import app.immichtv.core.api.generated.ReactionLevel
import app.immichtv.core.api.generated.ReactionType
import app.immichtv.core.api.generated.SessionUnlockDto
import app.immichtv.core.api.generated.SharedLinkCreateDto
import app.immichtv.core.api.generated.SharedLinkEditDto
import app.immichtv.core.api.generated.SharedLinkResponseDto
import app.immichtv.core.api.generated.StackCreateDto
import app.immichtv.core.api.generated.TagCreateDto
import app.immichtv.core.api.generated.UpdateAlbumDto
import app.immichtv.core.api.generated.UpdateAlbumUserDto
import app.immichtv.core.api.generated.UpdateAssetDto
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.AlbumMember
import app.immichtv.core.data.ImmichDates
import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.TagItem
import app.immichtv.core.data.toPersonItem
import app.immichtv.core.net.apiCall
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import retrofit2.HttpException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import app.immichtv.core.api.generated.SharedLinkType as ApiSharedLinkType

/**
 * The write side of the app: everything that changes something on the server (favorites, archive, trash,
 * albums and their members, comments and likes, tags, stacks, shared links, partners, people, memories and the
 * locked folder), expressed in the app's own models.
 *
 * - Every function runs its request(s) through [apiCall], so failures surface as
 *   [app.immichtv.core.net.ApiError].
 * - Functions that take a list of ids do nothing, and send no request, when the list is empty. Duplicate ids are
 *   sent once.
 * - Instants (`createdAt`, `expiresAt`) are shown and entered in the time zone of [clock].
 * - The class holds no state besides a cached user id, so it is safe to use from any coroutine.
 *
 * @param api the generated client; authentication comes from its OkHttp client.
 * @param serverUrl the address the user entered, e.g. `https://photos.example.com`; shared-link URLs are built from it.
 * @param currentUserId the signed-in user's id; when omitted it is looked up the first time it is needed (unliking).
 * @param clock the source of "now" and of the time zone dates are converted to; tests pass a fixed one.
 */
class ImmichActions(
    private val api: ImmichApi,
    private val serverUrl: String,
    currentUserId: String? = null,
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    @Volatile
    private var knownUserId: String? = currentUserId

    // ---- Assets ----------------------------------------------------------------------------

    /** Marks the assets as favorites, or removes them from the favorites. */
    suspend fun setFavorite(ids: List<String>, favorite: Boolean) {
        bulkUpdate(ids) { AssetBulkUpdateDto(ids = it, isFavorite = favorite) }
    }

    /** Moves the assets into the archive (hidden from the timeline) or back to the timeline. */
    suspend fun setArchived(ids: List<String>, archived: Boolean) {
        bulkUpdate(ids) { AssetBulkUpdateDto(ids = it, visibility = if (archived) AssetVisibility.ARCHIVE else AssetVisibility.TIMELINE) }
    }

    /**
     * Moves the assets into the PIN-protected locked folder, or back to the timeline.
     *
     * The server removes assets from all albums when it locks them, and only lets a session whose PIN was entered
     * (see [unlockWithPin]) touch assets that are already locked: otherwise taking assets out fails with HTTP 400.
     */
    suspend fun setLockedFolder(ids: List<String>, locked: Boolean) {
        bulkUpdate(ids) { AssetBulkUpdateDto(ids = it, visibility = if (locked) AssetVisibility.LOCKED else AssetVisibility.TIMELINE) }
    }

    /** Sets the description of one asset; an empty [text] clears it. */
    suspend fun setDescription(id: String, text: String) {
        apiCall { api.updateAsset(id, UpdateAssetDto(description = text)) }
    }

    /** Moves the assets to the trash, from where [restoreFromTrash] can bring them back. */
    suspend fun trash(ids: List<String>) {
        deleteAssets(ids, force = false)
    }

    /** Deletes the assets for good, skipping the trash. This cannot be undone. */
    suspend fun deletePermanently(ids: List<String>) {
        deleteAssets(ids, force = true)
    }

    /** Brings the assets back from the trash. */
    suspend fun restoreFromTrash(ids: List<String>) {
        val clean = ids.distinct()
        if (clean.isEmpty()) return
        apiCall { api.restoreAssets(BulkIdsDto(ids = clean)) }
    }

    /** Permanently deletes everything in the trash. This cannot be undone. */
    suspend fun emptyTrash() {
        apiCall { api.emptyTrash() }
    }

    /** Brings everything in the trash back to the library, including assets that were never loaded; returns how many it restored. */
    suspend fun restoreAllFromTrash(): Int = apiCall { api.restoreTrash() }.count

    private suspend fun bulkUpdate(ids: List<String>, dto: (List<String>) -> AssetBulkUpdateDto) {
        val clean = ids.distinct()
        if (clean.isEmpty()) return
        apiCall { api.updateAssets(dto(clean)) }
    }

    private suspend fun deleteAssets(ids: List<String>, force: Boolean) {
        val clean = ids.distinct()
        if (clean.isEmpty()) return
        apiCall { api.deleteAssets(AssetBulkDeleteDto(ids = clean, force = force)) }
    }

    // ---- Albums ----------------------------------------------------------------------------

    /** Creates an album, optionally with [description] and some photos already in it. */
    suspend fun createAlbum(name: String, description: String? = null, assetIds: List<String> = emptyList()): AlbumItem {
        val dto = CreateAlbumDto(
            albumName = name,
            description = description?.takeIf { it.isNotBlank() },
            assetIds = assetIds.distinct().takeIf { it.isNotEmpty() },
        )
        return apiCall { api.createAlbum(dto) }.toAlbumItem()
    }

    /** Renames an album; [description] is left alone when null and cleared when empty. */
    suspend fun renameAlbum(id: String, name: String, description: String? = null) {
        apiCall { api.updateAlbumInfo(id, UpdateAlbumDto(albumName = name, description = description)) }
    }

    /** Deletes the album itself; the photos in it stay in the library. */
    suspend fun deleteAlbum(id: String) {
        apiCall { api.deleteAlbum(id) }
    }

    /** Adds photos to an album; photos that are already in it count as [BulkResult.duplicates]. */
    suspend fun addToAlbum(albumId: String, assetIds: List<String>): BulkResult =
        bulkRequest(assetIds) { api.addAssetsToAlbum(albumId, BulkIdsDto(ids = it)) }

    /** Removes photos from an album without deleting them. */
    suspend fun removeFromAlbum(albumId: String, assetIds: List<String>): BulkResult =
        bulkRequest(assetIds) { api.removeAssetFromAlbum(albumId, BulkIdsDto(ids = it)) }

    /** The albums that contain the asset. */
    suspend fun albumsContaining(assetId: String): List<AlbumItem> =
        apiCall { api.getAllAlbums(assetId = assetId) }.map { it.toAlbumItem() }

    /** Shares an album with users (people already in it are skipped). */
    suspend fun addAlbumMembers(albumId: String, userIds: List<String>, role: AlbumRole) {
        val clean = userIds.distinct()
        if (clean.isEmpty()) return
        val members = clean.map { AlbumUserAddDto(userId = it, role = role.toApi()) }
        apiCall { api.addUsersToAlbum(albumId, AddUsersDto(albumUsers = members)) }
    }

    /** Stops sharing an album with a user; pass `"me"` as [userId] to leave an album shared with you. */
    suspend fun removeAlbumMember(albumId: String, userId: String) {
        apiCall { api.removeUserFromAlbum(albumId, userId) }
    }

    /** Lets a member of an album edit it or only view it. The owner's role cannot be changed. */
    suspend fun setAlbumMemberRole(albumId: String, userId: String, role: AlbumRole) {
        apiCall { api.updateAlbumUser(albumId, userId, UpdateAlbumUserDto(role = role.toApi())) }
    }

    /** Switches comments and likes on an album on or off. */
    suspend fun setAlbumActivityEnabled(albumId: String, enabled: Boolean) {
        apiCall { api.updateAlbumInfo(albumId, UpdateAlbumDto(isActivityEnabled = enabled)) }
    }

    /** Changes only the description of an album; an empty [text] clears it. */
    suspend fun setAlbumDescription(albumId: String, text: String) {
        apiCall { api.updateAlbumInfo(albumId, UpdateAlbumDto(description = text)) }
    }

    /** Chooses whether the album lists its newest or its oldest photos first. */
    suspend fun setAlbumOrder(albumId: String, order: AlbumAssetOrder) {
        val apiOrder = if (order == AlbumAssetOrder.OLDEST_FIRST) AssetOrder.ASC else AssetOrder.DESC
        apiCall { api.updateAlbumInfo(albumId, UpdateAlbumDto(order = apiOrder)) }
    }

    /** Makes [assetId] the photo that represents the album in lists; the server answers HTTP 400 when it is not in the album. */
    suspend fun setAlbumCover(albumId: String, assetId: String) {
        apiCall { api.updateAlbumInfo(albumId, UpdateAlbumDto(albumThumbnailAssetId = assetId)) }
    }

    /**
     * The users to pick from when sharing. This includes the signed-in user, and only that user unless the account
     * is an admin or the server allows listing users (its `publicUsers` setting).
     */
    suspend fun searchUsers(): List<UserItem> =
        apiCall { api.searchUsers() }.map { UserItem(id = it.id, name = it.name, email = it.email) }

    // ---- Comments and likes ----------------------------------------------------------------

    /**
     * Comments and likes of a shared album, oldest first. With an [assetId] only those on that photo, otherwise
     * everything in the album (including the activity on its photos).
     */
    suspend fun activities(albumId: String, assetId: String? = null): List<ActivityItem> =
        apiCall { api.getActivities(albumId = albumId, assetId = assetId) }.mapNotNull { it.toActivityItem() }

    /**
     * Posts a comment on the album, or on one of its photos when [assetId] is given. Blank text is ignored; the
     * server rejects the request (HTTP 400) when activity is switched off for the album.
     */
    suspend fun addComment(albumId: String, assetId: String?, text: String) {
        val comment = text.trim()
        if (comment.isEmpty()) return
        apiCall {
            api.createActivity(ActivityCreateDto(albumId = albumId, assetId = assetId, type = ReactionType.COMMENT, comment = comment))
        }
    }

    /**
     * Likes or unlikes the album, or one of its photos when [assetId] is given, as the signed-in user. Liking twice
     * is harmless; unliking removes the user's like(s) and needs the user's id (looked up once if the constructor
     * did not get it).
     */
    suspend fun setLike(albumId: String, assetId: String?, liked: Boolean) {
        if (liked) {
            apiCall { api.createActivity(ActivityCreateDto(albumId = albumId, assetId = assetId, type = ReactionType.LIKE)) }
        } else {
            apiCall {
                val mine = api.getActivities(
                    albumId = albumId,
                    assetId = assetId,
                    // Without an asset id the server would also return the likes of every photo in the album.
                    level = if (assetId == null) ReactionLevel.ALBUM else null,
                    type = ReactionType.LIKE,
                    userId = myUserId(),
                )
                for (like in mine) api.deleteActivity(like.id)
            }
        }
    }

    /** Deletes a comment or like; users can only delete their own (the album owner can delete any). */
    suspend fun deleteActivity(id: String) {
        apiCall { api.deleteActivity(id) }
    }

    // ---- Tags ------------------------------------------------------------------------------

    /** Creates a tag at the top level; the server answers HTTP 400 when it already exists. */
    suspend fun createTag(name: String): TagItem {
        val tag = apiCall { api.createTag(TagCreateDto(name = name)) }
        return TagItem(id = tag.id, name = tag.name, value = tag.value)
    }

    /** Puts the tag on the assets. */
    suspend fun tagAssets(tagId: String, ids: List<String>): BulkResult =
        bulkRequest(ids) { api.tagAssets(tagId, BulkIdsDto(ids = it)) }

    /** Takes the tag off the assets. */
    suspend fun untagAssets(tagId: String, ids: List<String>): BulkResult =
        bulkRequest(ids) { api.untagAssets(tagId, BulkIdsDto(ids = it)) }

    // ---- Stacks ----------------------------------------------------------------------------

    /** Groups the assets into a stack; the first one becomes the cover. A stack needs at least two assets. */
    suspend fun createStack(assetIds: List<String>) {
        val clean = assetIds.distinct()
        if (clean.isEmpty()) return
        apiCall { api.createStack(StackCreateDto(assetIds = clean)) }
    }

    /** Dissolves a stack; its assets stay in the library. */
    suspend fun unstack(stackId: String) {
        apiCall { api.deleteStack(stackId) }
    }

    // ---- Shared links ----------------------------------------------------------------------

    /** The signed-in user's shared links, optionally only those of one album. */
    suspend fun sharedLinks(albumId: String? = null): List<SharedLinkItem> =
        apiCall { api.getAllSharedLinks(albumId = albumId) }.map { it.toSharedLinkItem() }

    /**
     * Creates a link to an album ([albumId]) or, without one, to the given [assetIds].
     *
     * Uploads through the link are off unless [allowUpload] is set: the server would otherwise switch them on. When
     * [showMetadata] is false the server also turns downloads off, whatever [allowDownload] says. [expiresAt] is in the
     * device's time zone; null means the link never expires. A [password] makes visitors enter it.
     */
    suspend fun createSharedLink(
        albumId: String? = null,
        assetIds: List<String> = emptyList(),
        description: String? = null,
        expiresAt: LocalDateTime? = null,
        allowDownload: Boolean = true,
        showMetadata: Boolean = true,
        password: String? = null,
        allowUpload: Boolean = false,
    ): SharedLinkItem {
        val dto = SharedLinkCreateDto(
            type = if (albumId != null) ApiSharedLinkType.ALBUM else ApiSharedLinkType.INDIVIDUAL,
            albumId = albumId,
            assetIds = if (albumId == null) assetIds.distinct() else null,
            description = description?.takeIf { it.isNotBlank() },
            expiresAt = expiresAt?.toUtcIso(),
            allowDownload = allowDownload,
            allowUpload = allowUpload,
            showMetadata = showMetadata,
            password = password?.takeIf { it.isNotEmpty() },
        )
        return apiCall { api.createSharedLink(dto) }.toSharedLinkItem()
    }

    /**
     * Changes a shared link; arguments left at their default are not touched.
     *
     * - [description]: an empty string clears it.
     * - [expiresAt] sets a new expiry; [neverExpires] removes it ([expiresAt] wins if both are given).
     * - [password] sets a new password; [removePassword] removes it ([password] wins if both are given).
     *
     * The server forgets a link's custom slug unless every update sends it again, so the current link is fetched
     * first and its slug is sent back along with the change.
     */
    suspend fun updateSharedLink(
        id: String,
        description: String? = null,
        expiresAt: LocalDateTime? = null,
        neverExpires: Boolean = false,
        allowDownload: Boolean? = null,
        showMetadata: Boolean? = null,
        password: String? = null,
        removePassword: Boolean = false,
        allowUpload: Boolean? = null,
    ): SharedLinkItem = apiCall {
        val current = api.getSharedLinkById(id)
        val dto = SharedLinkEditDto(
            description = description,
            expiresAt = when {
                expiresAt != null -> JsonPrimitive(expiresAt.toUtcIso())
                neverExpires -> JsonNull
                else -> null
            },
            allowDownload = allowDownload,
            allowUpload = allowUpload,
            showMetadata = showMetadata,
            password = when {
                password != null -> JsonPrimitive(password)
                removePassword -> JsonNull
                else -> null
            },
            slug = current.slug,
        )
        api.updateSharedLink(id, dto).toSharedLinkItem()
    }

    /** Deletes the link; what it shared stays where it is. */
    suspend fun deleteSharedLink(id: String) {
        apiCall { api.removeSharedLink(id) }
    }

    // ---- Partners --------------------------------------------------------------------------

    /** Shares the signed-in user's whole library with another user (HTTP 400 if it already is). */
    suspend fun addPartner(userId: String) {
        apiCall { api.createPartner(PartnerCreateDto(sharedWithId = userId)) }
    }

    /** Stops sharing the signed-in user's library with [userId]. */
    suspend fun removePartner(userId: String) {
        apiCall { api.removePartner(userId) }
    }

    /** Shows or hides the photos a partner shares *with the signed-in user* in the user's own timeline. */
    suspend fun setPartnerInTimeline(userId: String, inTimeline: Boolean) {
        apiCall { api.updatePartner(userId, PartnerUpdateDto(inTimeline = inTimeline)) }
    }

    // ---- People ----------------------------------------------------------------------------

    /** Names a person; an empty [name] makes them anonymous again. */
    suspend fun renamePerson(id: String, name: String) {
        updatePerson(id, PersonUpdateDto(name = name))
    }

    /** Hides a person from the people list, or shows them again. */
    suspend fun setPersonHidden(id: String, hidden: Boolean) {
        updatePerson(id, PersonUpdateDto(isHidden = hidden))
    }

    /** Pins a person to the top of the people list, or unpins them. */
    suspend fun setPersonFavorite(id: String, favorite: Boolean) {
        updatePerson(id, PersonUpdateDto(isFavorite = favorite))
    }

    /** Sets a person's birth date, or clears it when [birthDate] is null. */
    suspend fun setPersonBirthDate(id: String, birthDate: LocalDate?) {
        updatePerson(id, PersonUpdateDto(birthDate = birthDate?.let { JsonPrimitive(it.toString()) } ?: JsonNull))
    }

    /**
     * Merges the people in [sourceIds] into [targetId], which keeps its identity (and its name and birth date if it
     * has them). The result counts the merged *sources*.
     *
     * Servers before v3.2.1 only have the older per-person merge route; it is used when the new one answers 404.
     */
    suspend fun mergePeople(targetId: String, sourceIds: List<String>): BulkResult {
        val sources = sourceIds.filter { it != targetId }.distinct()
        if (sources.isEmpty()) return BulkResult.NONE
        val results = apiCall {
            try {
                api.mergePeople(MergePersonDto(ids = listOf(targetId) + sources))
            } catch (e: HttpException) {
                if (e.code() != 404) throw e
                api.mergePersonLegacy(targetId, MergePersonDto(ids = sources))
            }
        }
        return results.filter { it.id != targetId }.toBulkResult()
    }

    /** The faces the server found in a photo. */
    suspend fun facesOfAsset(assetId: String): List<AssetFace> =
        apiCall { api.getFaces(assetId) }.map { it.toAssetFace() }

    /** Assigns a face to another person (the server has no call to leave a face unassigned). */
    suspend fun reassignFace(faceId: String, personId: String) {
        apiCall { api.reassignFacesById(personId, FaceDto(id = faceId)) }
    }

    /**
     * Creates a person, who can then be given faces with [reassignFace]. A person without any face is removed by the
     * server's cleanup job, so assign one soon after.
     */
    suspend fun createPerson(name: String): PersonItem =
        apiCall { api.createPerson(PersonCreateDto(name = name.trim())) }.toPersonItem()

    /**
     * Uses the person's face in the photo [assetId] as their picture. The server refuses (HTTP 400, an
     * [app.immichtv.core.net.ApiError.Unknown]) when the photo has no face of that person, and regenerates the
     * picture in the background, so the new one shows up a moment later.
     */
    suspend fun setPersonFeaturePhoto(personId: String, assetId: String) {
        updatePerson(personId, PersonUpdateDto(featureFaceAssetId = assetId))
    }

    private suspend fun updatePerson(id: String, dto: PersonUpdateDto) {
        apiCall { api.updatePerson(id, dto) }
    }

    // ---- Memories --------------------------------------------------------------------------

    /** Records that the memory was watched, so it is not shown as new again. */
    suspend fun markMemorySeen(id: String) {
        val seenAt = clock.instant().truncatedTo(ChronoUnit.MILLIS).toString()
        apiCall { api.updateMemory(id, MemoryUpdateDto(seenAt = seenAt)) }
    }

    /** Deletes a memory; the photos in it stay in the library. */
    suspend fun deleteMemory(id: String) {
        apiCall { api.deleteMemory(id) }
    }

    // ---- Locked folder ---------------------------------------------------------------------

    /** Whether the user has a PIN and whether this session currently has the locked folder open. */
    suspend fun authStatus(): AuthState {
        val status = apiCall { api.getAuthStatus() }
        return AuthState(hasPin = status.pinCode, isElevated = status.isElevated)
    }

    /**
     * Opens the locked folder for this session (the server keeps it open for 15 minutes of use).
     *
     * @return false when the server refused the PIN (HTTP 400: wrong PIN, or the user has no PIN); other failures throw.
     */
    suspend fun unlockWithPin(pin: String): Boolean = apiCall {
        try {
            api.unlockAuthSession(SessionUnlockDto(pinCode = pin))
            true
        } catch (e: HttpException) {
            if (e.code() == 400) false else throw e
        }
    }

    /** Closes the locked folder again. */
    suspend fun lock() {
        apiCall { api.lockAuthSession() }
    }

    /**
     * Gives the user a PIN code for the locked folder (4 to 6 digits; the apps use 6). The server answers HTTP 400 when
     * the user already has one. Setting a PIN does not open the locked folder: follow with [unlockWithPin].
     */
    suspend fun setupPinCode(pin: String) {
        apiCall { api.setupPinCode(PinCodeSetupDto(pinCode = pin)) }
    }

    // ---- Helpers ---------------------------------------------------------------------------

    private suspend fun bulkRequest(ids: List<String>, request: suspend (List<String>) -> List<BulkIdResponseDto>): BulkResult {
        val clean = ids.distinct()
        if (clean.isEmpty()) return BulkResult.NONE
        return apiCall { request(clean) }.toBulkResult()
    }

    private suspend fun myUserId(): String = knownUserId ?: api.getMyUser().id.also { knownUserId = it }

    private val zone: ZoneId get() = clock.zone

    private fun LocalDateTime.toUtcIso(): String = atZone(zone).toInstant().truncatedTo(ChronoUnit.SECONDS).toString()

    /** Converts a server timestamp to the device's time zone; a timestamp without an offset is taken to be UTC. */
    private fun String?.toDeviceTime(): LocalDateTime? {
        if (isNullOrBlank()) return null
        val instant = runCatching { OffsetDateTime.parse(this).toInstant() }.getOrNull()
            ?: runCatching { Instant.parse(this) }.getOrNull()
            ?: runCatching { LocalDateTime.parse(this).toInstant(ZoneOffset.UTC) }.getOrNull()
            ?: return null
        return LocalDateTime.ofInstant(instant, zone)
    }

    private fun ActivityResponseDto.toActivityItem(): ActivityItem? {
        val kind = when (type) {
            ReactionType.COMMENT -> ActivityType.COMMENT
            ReactionType.LIKE -> ActivityType.LIKE
            else -> return null
        }
        return ActivityItem(
            id = id,
            type = kind,
            comment = if (kind == ActivityType.COMMENT) comment else null,
            userName = user.name,
            userId = user.id,
            createdAt = createdAt.toDeviceTime(),
            assetId = assetId,
        )
    }

    private fun SharedLinkResponseDto.toSharedLinkItem(): SharedLinkItem {
        val address = if (!slug.isNullOrBlank()) "/s/$slug" else "/share/$key"
        return SharedLinkItem(
            id = id,
            key = key,
            slug = slug,
            url = serverUrl.trimEnd('/') + address,
            type = if (type == ApiSharedLinkType.ALBUM) SharedLinkType.ALBUM else SharedLinkType.INDIVIDUAL,
            albumName = album?.albumName,
            assetCount = album?.assetCount ?: assets.size,
            description = description,
            expiresAt = expiresAt.toDeviceTime(),
            allowDownload = allowDownload,
            showMetadata = showMetadata,
            hasPassword = !password.isNullOrEmpty(),
            allowUpload = allowUpload,
        )
    }
}

private fun AlbumRole.toApi(): AlbumUserRole = when (this) {
    AlbumRole.EDITOR -> AlbumUserRole.EDITOR
    AlbumRole.VIEWER -> AlbumUserRole.VIEWER
}

private fun List<BulkIdResponseDto>.toBulkResult(): BulkResult {
    var succeeded = 0
    var duplicates = 0
    var failed = 0
    for (result in this) {
        when {
            result.success -> succeeded++
            result.error == BulkIdErrorReason.DUPLICATE -> duplicates++
            else -> failed++
        }
    }
    return BulkResult(succeeded = succeeded, duplicates = duplicates, failed = failed)
}

private fun AssetFaceResponseDto.toAssetFace() = AssetFace(
    id = id,
    personId = person?.id,
    personName = person?.name?.takeIf { it.isNotBlank() },
    boundingBox = BoundingBox(x1 = boundingBoxX1, y1 = boundingBoxY1, x2 = boundingBoxX2, y2 = boundingBoxY2),
    imageWidth = imageWidth,
    imageHeight = imageHeight,
)

/** The mapping every album list in the app goes through (repository reads and action results alike). */
internal fun AlbumResponseDto.toAlbumItem(): AlbumItem {
    val owner = albumUsers.firstOrNull { it.role == AlbumUserRole.OWNER }?.user
    val members = albumUsers.mapNotNull { entry ->
        val role = when (entry.role) {
            AlbumUserRole.EDITOR -> AlbumRole.EDITOR
            AlbumUserRole.VIEWER -> AlbumRole.VIEWER
            else -> return@mapNotNull null
        }
        AlbumMember(entry.user.id, entry.user.name, entry.user.email, role)
    }
    return AlbumItem(
        id = id,
        name = albumName,
        description = description,
        assetCount = assetCount,
        coverAssetId = albumThumbnailAssetId,
        shared = shared,
        startDate = ImmichDates.parseLenient(startDate)?.toLocalDate(),
        endDate = ImmichDates.parseLenient(endDate)?.toLocalDate(),
        isActivityEnabled = isActivityEnabled,
        ownerId = owner?.id,
        members = members,
        ownerName = owner?.name,
        order = if (order == AssetOrder.ASC) AlbumAssetOrder.OLDEST_FIRST else AlbumAssetOrder.NEWEST_FIRST,
        createdAt = ImmichDates.parseLenient(createdAt),
        updatedAt = ImmichDates.parseLenient(updatedAt),
    )
}
