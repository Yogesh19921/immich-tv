package app.immichtv.core.data

import app.immichtv.core.api.generated.AssetOrder
import app.immichtv.core.api.generated.AssetResponseDto
import app.immichtv.core.api.generated.AssetTypeEnum
import app.immichtv.core.api.generated.AssetVisibility
import app.immichtv.core.api.generated.ImmichApi
import app.immichtv.core.api.generated.MetadataSearchDto
import app.immichtv.core.api.generated.PartnerDirection
import app.immichtv.core.api.generated.SmartSearchDto
import app.immichtv.core.data.actions.toAlbumItem
import app.immichtv.core.net.apiCall
import kotlinx.coroutines.CoroutineScope
import java.time.Instant
import java.time.LocalDate

/** Read (and, later, write) operations on one Immich server, expressed in the app's own models. */
class ImmichRepository(private val api: ImmichApi) {

    // ---- Timeline and search sources -------------------------------------------------------

    fun timeline(key: String, filter: TimelineFilter, scope: CoroutineScope): TimelineSource =
        TimelineSource(key, ImmichTimelineBackend(api), filter, scope)

    /** Videos, newest first, as a paged list. */
    fun videos(key: String, scope: CoroutineScope): PagedAssetSource =
        metadataSearch(key, scope) { it.copy(type = AssetTypeEnum.VIDEO) }

    /** Assets in one city. */
    fun assetsInCity(key: String, city: String, scope: CoroutineScope): PagedAssetSource =
        metadataSearch(key, scope) { it.copy(city = city) }

    /** Everything (optionally only recently added), newest first by upload order. */
    fun metadataSearch(
        key: String,
        scope: CoroutineScope,
        pageSize: Int = PAGE_SIZE,
        customize: (MetadataSearchDto) -> MetadataSearchDto = { it },
    ): PagedAssetSource = PagedAssetSource(key, scope) { page ->
        val dto = customize(
            MetadataSearchDto(page = page, size = pageSize, order = AssetOrder.DESC, visibility = AssetVisibility.TIMELINE, withExif = true),
        )
        val result = apiCall { api.searchAssets(dto) }.assets
        AssetPage(result.items.map { it.toAssetItem() }, hasNext = result.nextPage != null)
    }

    /** Natural-language ("CLIP") search; requires the server's smart search feature. */
    fun smartSearch(key: String, query: String, scope: CoroutineScope, pageSize: Int = PAGE_SIZE): PagedAssetSource =
        PagedAssetSource(key, scope) { page ->
            val result = apiCall {
                api.searchSmart(SmartSearchDto(query = query, page = page, size = pageSize, visibility = AssetVisibility.TIMELINE, withExif = true))
            }.assets
            AssetPage(result.items.map { it.toAssetItem() }, hasNext = result.nextPage != null)
        }

    suspend fun randomAssets(count: Int = 100): List<AssetItem> = apiCall {
        api.searchRandom(app.immichtv.core.api.generated.RandomSearchDto(size = count, visibility = AssetVisibility.TIMELINE, withExif = true))
    }.map { it.toAssetItem() }

    // ---- Collections -----------------------------------------------------------------------

    suspend fun albums(): List<AlbumItem> = apiCall { api.getAllAlbums() }.map { it.toAlbumItem() }

    suspend fun album(id: String): AlbumItem = apiCall { api.getAlbumInfo(id) }.toAlbumItem()

    suspend fun people(page: Int = 1, size: Int = 200, withHidden: Boolean = false): PeoplePage {
        val result = apiCall { api.getAllPeople(page = page, size = size, withHidden = withHidden) }
        return PeoplePage(result.people.map { it.toPersonItem() }, hasNext = result.hasNextPage == true)
    }

    suspend fun person(id: String): PersonItem = apiCall { api.getPerson(id) }.toPersonItem()

    /**
     * Every person, reading page after page until the server has no more or [limit] people are loaded; hidden people
     * are included when [withHidden] is set. The server lists favorites first, then named people, then the rest by
     * number of photos; that order is kept.
     */
    suspend fun allPeople(withHidden: Boolean = true, pageSize: Int = PEOPLE_PAGE_SIZE, limit: Int = MAX_PEOPLE): List<PersonItem> {
        val all = ArrayList<PersonItem>()
        var page = 1
        while (all.size < limit) {
            val result = people(page = page, size = pageSize, withHidden = withHidden)
            all += result.people
            if (!result.hasNext || result.people.isEmpty()) break
            page++
        }
        return if (all.size > limit) all.subList(0, limit).toList() else all
    }

    /** How many photos and videos the person appears in. */
    suspend fun personPhotoCount(id: String): Int = apiCall { api.getPersonStatistics(id) }.assets

    suspend fun memories(): List<MemoryItem> = apiCall { api.searchMemories(forDate = Instant.now().toString()) }
        .map { m ->
            MemoryItem(
                id = m.id,
                year = m.data.year,
                memoryAt = ImmichDates.parseLenient(m.memoryAt)?.toLocalDate(),
                assets = m.assets.map { it.toAssetItem() },
                seen = m.seenAt != null,
            )
        }
        .filter { it.assets.isNotEmpty() }
        .sortedByDescending { it.year }

    suspend fun explore(): ExploreData {
        val cities = apiCall { api.getAssetsByCity() }
        val places = cities.mapNotNull { dto ->
            val exif = dto.exifInfo ?: return@mapNotNull null
            val city = exif.city ?: return@mapNotNull null
            PlaceItem(city = city, country = exif.country, cover = dto.toAssetItem())
        }.sortedBy { it.city.lowercase() }
        val recent = metadataSearchOnce(size = RECENT_COUNT) { it.copy(orderBy = null) }
        return ExploreData(places, recent)
    }

    suspend fun places(): List<PlaceItem> = explore().places

    suspend fun mapMarkers(): List<MapMarker> = apiCall { api.getMapMarkers() }
        .map { MapMarker(it.id, it.lat, it.lon, it.city, it.country) }

    suspend fun tags(): List<TagItem> = apiCall { api.getAllTags() }.map { TagItem(it.id, it.name, it.value) }

    suspend fun partners(): List<PartnerItem> = apiCall { api.getPartners(PartnerDirection.SHARED_WITH) }
        .map { PartnerItem(it.id, it.name, it.email, it.inTimeline == true) }

    /**
     * The users the signed-in user shares the whole library with (where [partners] lists those who share theirs with
     * the user). The server's `inTimeline` belongs to the other user here, so it is not meaningful for these items.
     */
    suspend fun partnersSharedByMe(): List<PartnerItem> = apiCall { api.getPartners(PartnerDirection.SHARED_BY) }
        .map { PartnerItem(it.id, it.name, it.email, it.inTimeline == true) }

    suspend fun folderPaths(): List<String> = apiCall { api.getUniqueOriginalPaths() }

    suspend fun assetsInFolder(path: String): List<AssetItem> = apiCall { api.getAssetsByOriginalPath(path) }.map { it.toAssetItem() }

    suspend fun recentlyAdded(count: Int = RECENT_COUNT): List<AssetItem> = metadataSearchOnce(size = count) { it }

    suspend fun favorites(count: Int = RECENT_COUNT): List<AssetItem> = metadataSearchOnce(size = count) { it.copy(isFavorite = true) }

    private suspend fun metadataSearchOnce(size: Int, customize: (MetadataSearchDto) -> MetadataSearchDto): List<AssetItem> {
        val dto = customize(
            MetadataSearchDto(page = 1, size = size, order = AssetOrder.DESC, visibility = AssetVisibility.TIMELINE, withExif = true),
        )
        return apiCall { api.searchAssets(dto) }.assets.items.map { it.toAssetItem() }
    }

    // ---- Server ----------------------------------------------------------------------------

    suspend fun capabilities(): ServerCapabilities {
        val features = apiCall { api.getServerFeatures() }
        val version = runCatching { api.getServerVersion().let { "${it.major}.${it.minor}.${it.patch}" } }.getOrDefault("")
        return ServerCapabilities(
            smartSearch = features.smartSearch,
            ocr = features.ocr,
            map = features.map,
            trash = features.trash,
            facialRecognition = features.facialRecognition,
            realtimeTranscoding = features.realtimeTranscoding,
            version = version,
        )
    }

    /** Days the server keeps trashed assets before it deletes them for good (the server's `trashDays` setting). */
    suspend fun trashDays(): Int = apiCall { api.getServerConfig() }.trashDays

    // ---- Asset details and edits -----------------------------------------------------------

    suspend fun details(id: String): AssetDetails = apiCall { api.getAssetInfo(id) }.toDetails()

    /** The photos of a stack, primary photo first. */
    suspend fun stackAssets(stackId: String): List<AssetItem> {
        val stack = apiCall { api.getStack(stackId) }
        return stack.assets.map { it.toAssetItem() }.sortedByDescending { it.id == stack.primaryAssetId }
    }
    private fun AssetResponseDto.toDetails(): AssetDetails {
        val exif = exifInfo
        return AssetDetails(
            id = id,
            fileName = originalFileName,
            mimeType = originalMimeType,
            takenAt = ImmichDates.parseLenient(localDateTime),
            description = exif?.description?.takeIf { it.isNotBlank() },
            width = width ?: exif?.exifImageWidth,
            height = height ?: exif?.exifImageHeight,
            fileSizeBytes = exif?.fileSizeInByte,
            make = exif?.make,
            model = exif?.model,
            lens = exif?.lensModel,
            fNumber = exif?.fNumber,
            exposureTime = exif?.exposureTime,
            iso = exif?.iso,
            focalLength = exif?.focalLength,
            city = exif?.city,
            state = exif?.state,
            country = exif?.country,
            latitude = exif?.latitude,
            longitude = exif?.longitude,
            people = people.orEmpty().map { it.toPersonItem() },
            tags = tags.orEmpty().map { TagItem(it.id, it.name, it.value) },
            isFavorite = isFavorite,
            isArchived = isArchived,
            isEdited = isEdited,
            rating = exif?.rating,
        )
    }

    companion object {
        const val PAGE_SIZE = 100
        private const val RECENT_COUNT = 40
        private const val PEOPLE_PAGE_SIZE = 500
        private const val MAX_PEOPLE = 5_000

        fun today(): LocalDate = LocalDate.now()
    }
}
