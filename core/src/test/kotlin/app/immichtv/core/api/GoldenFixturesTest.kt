package app.immichtv.core.api

import app.immichtv.core.api.generated.AlbumResponseDto
import app.immichtv.core.api.generated.AlbumUserRole
import app.immichtv.core.api.generated.AssetOrder
import app.immichtv.core.api.generated.AssetResponseDto
import app.immichtv.core.api.generated.AssetTypeEnum
import app.immichtv.core.api.generated.AssetVisibility
import app.immichtv.core.api.generated.LoginResponseDto
import app.immichtv.core.api.generated.MapMarkerResponseDto
import app.immichtv.core.api.generated.MemoryResponseDto
import app.immichtv.core.api.generated.MemoryType
import app.immichtv.core.api.generated.PartnerResponseDto
import app.immichtv.core.api.generated.PeopleResponseDto
import app.immichtv.core.api.generated.PeopleUserResponseDto
import app.immichtv.core.api.generated.PersonOtherResponseDto
import app.immichtv.core.api.generated.PersonResponseDto
import app.immichtv.core.api.generated.PersonUpdateStrategy
import app.immichtv.core.api.generated.PublicConfigDto
import app.immichtv.core.api.generated.SearchExploreResponseDto
import app.immichtv.core.api.generated.SearchResponseDto
import app.immichtv.core.api.generated.ServerConfigDto
import app.immichtv.core.api.generated.ServerFeaturesDto
import app.immichtv.core.api.generated.ServerVersionResponseDto
import app.immichtv.core.api.generated.SharedLinkResponseDto
import app.immichtv.core.api.generated.SharedLinkType
import app.immichtv.core.api.generated.StackResponseDto
import app.immichtv.core.api.generated.TagResponseDto
import app.immichtv.core.api.generated.TimeBucketAssetResponseDto
import app.immichtv.core.api.generated.TimeBucketsResponseDto
import app.immichtv.core.api.generated.UserAdminResponseDto
import app.immichtv.core.api.generated.UserAvatarColor
import app.immichtv.core.api.generated.UserConfigDto
import app.immichtv.core.api.generated.UserPreferencesResponseDto
import app.immichtv.core.api.generated.UserStatus
import app.immichtv.core.api.generated.VideoCodec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deserializes JSON captured from the public Immich demo server (v3.4.2) into the generated DTOs and
 * asserts the fields the UI relies on. Fixtures are trimmed to a few items; see fixtures/README.md.
 */
class GoldenFixturesTest {
    private val demoUserId = "6bbe2767-7851-461a-aa2d-afbd3460aa85"

    // ---- server, config, auth -------------------------------------------------------------------

    @Test
    fun login() {
        val login = Fixtures.decode<LoginResponseDto>("auth-login")
        assertEquals("dummy-access-token", login.accessToken)
        assertEquals(demoUserId, login.userId)
        assertEquals("demo@immich.app", login.userEmail)
        assertEquals("Jane Doe", login.name)
        assertTrue(login.isAdmin)
        assertTrue(login.isOnboarded)
        assertTrue(login.shouldChangePassword)
        assertEquals("", login.profileImagePath)
    }

    @Test
    fun serverVersion() {
        val version = Fixtures.decode<ServerVersionResponseDto>("server-version")
        assertEquals(ServerVersionResponseDto(major = 3, minor = 4, patch = 2, prerelease = null, featureLevel = 2), version)
    }

    @Test
    fun serverFeatures() {
        val features = Fixtures.decode<ServerFeaturesDto>("server-features")
        assertTrue(features.smartSearch)
        assertTrue(features.facialRecognition)
        assertTrue(features.map)
        assertTrue(features.trash)
        assertTrue(features.ocr)
        assertTrue(features.passwordLogin)
        assertFalse(features.oauth)
        assertFalse(features.realtimeTranscoding)
        assertFalse(features.email)
    }

    @Test
    fun serverConfigDeprecatedButStillServed() {
        val config = Fixtures.decode<ServerConfigDto>("server-config")
        assertEquals(30, config.trashDays)
        assertEquals(7, config.userDeleteDelay)
        assertEquals(3, config.minFaces)
        assertTrue(config.isInitialized)
        assertTrue(config.publicUsers)
        assertEquals("https://tiles.immich.cloud/v1/style/light.json", config.mapLightStyleUrl)
        assertEquals("https://tiles.immich.cloud/v1/style/dark.json", config.mapDarkStyleUrl)
        assertEquals("", config.oauthAccountManagementUrl)
        assertTrue(config.loginPageMessage.contains("demo instance"))
    }

    @Test
    fun publicConfig() {
        val config = Fixtures.decode<PublicConfigDto>("public-config")
        val map = config.map!!
        assertTrue(map.enabled)
        assertEquals("https://tiles.immich.cloud/v1/style/light.json", map.lightStyle)
        assertEquals("https://tiles.immich.cloud/v1/style/dark.json", map.darkStyle)
        assertTrue(config.passwordLogin.enabled)
        assertFalse(config.oauth.enabled)
        assertFalse(config.passkey!!.enabled)
        assertFalse(config.ffmpeg!!.realtime.enabled)
        assertTrue(config.server.loginPageMessage.contains("demo instance"))
    }

    @Test
    fun userConfigHasIntegerEnumListAndLenientEnumList() {
        val config = Fixtures.decode<UserConfigDto>("user-config")
        assertEquals(listOf(480, 720, 1080), config.ffmpeg.realtime.resolutions)
        assertEquals(listOf(VideoCodec.H264, VideoCodec.HEVC), config.ffmpeg.realtime.videoCodecs)
        assertEquals(250, config.image.thumbnail.size)
        assertEquals(1440, config.image.preview.size)
        assertTrue(config.machineLearning.facialRecognition.enabled)
        assertEquals(30, config.trash.days)
    }

    // ---- current user ----------------------------------------------------------------------------

    @Test
    fun myUserHasLongQuotaUsage() {
        val user = Fixtures.decode<UserAdminResponseDto>("user-me")
        assertEquals(demoUserId, user.id)
        assertEquals("e99f9955-bd51-491b-b15c-27d574301354", user.clusterGroupId)
        assertEquals("demo@immich.app", user.email)
        assertEquals("Jane Doe", user.name)
        assertEquals(UserAvatarColor.YELLOW, user.avatarColor)
        assertEquals(UserStatus.ACTIVE, user.status)
        assertTrue(user.isAdmin)
        assertEquals("admin", user.storageLabel)
        assertNull(user.quotaSizeInBytes)
        assertEquals(20_846_462_480L, user.quotaUsageInBytes)
        assertNull(user.deletedAt)
        assertNull(user.license)
    }

    @Test
    fun myPreferencesHaveLongArchiveSize() {
        val prefs = Fixtures.decode<UserPreferencesResponseDto>("user-preferences")
        assertEquals(4_294_967_296L, prefs.download.archiveSize)
        assertEquals(AssetOrder.DESC, prefs.albums.defaultAssetOrder)
        assertTrue(prefs.memories.enabled)
        assertEquals(5, prefs.memories.duration)
        assertEquals(PersonUpdateStrategy.EVERYONE, prefs.people.updateStrategy)
        assertEquals(3, prefs.people.minimumFaces)
        assertFalse(prefs.folders.enabled)
    }

    // ---- timeline ----------------------------------------------------------------------------------

    @Test
    fun timelineBuckets() {
        val buckets = Fixtures.decode<List<TimeBucketsResponseDto>>("timeline-buckets")
        assertEquals(6, buckets.size)
        assertEquals(TimeBucketsResponseDto(timeBucket = "2025-04-01", count = 4), buckets.first())
        assertEquals(117, buckets[3].count)
        assertEquals("2024-11-01", buckets.last().timeBucket)
    }

    @Test
    fun timelineBucketIsColumnarAndParallel() {
        val bucket = Fixtures.decode<TimeBucketAssetResponseDto>("timeline-bucket")
        val city = bucket.city!!
        val country = bucket.country!!
        val latitude = bucket.latitude!!
        val longitude = bucket.longitude!!
        val stack = bucket.stack!!
        val n = 8
        listOf(
            bucket.id.size, bucket.duration.size, bucket.visibility.size, bucket.isFavorite.size,
            bucket.isImage.size, bucket.isTrashed.size, bucket.livePhotoVideoId.size, bucket.fileCreatedAt.size,
            bucket.localOffsetHours.size, bucket.createdAt.size, bucket.ownerId.size, bucket.projectionType.size,
            bucket.ratio.size, bucket.thumbhash.size, city.size, country.size, latitude.size, longitude.size,
            stack.size,
        ).forEach { assertEquals(n, it) }

        assertEquals("1c27e4ea-29d7-451e-b777-3191930cda3b", bucket.id.first())
        assertEquals(List(n) { AssetVisibility.TIMELINE }, bucket.visibility)
        assertEquals(listOf(true, true, true, true, true, false, false, false), bucket.isFavorite)
        assertTrue(bucket.isImage.all { it })
        assertTrue(bucket.duration.all { it == null })
        assertEquals(1.778, bucket.ratio.first(), 1e-9)
        assertEquals(listOf(0.0, 0.0, 10.0, 0.0, 1.0, -6.0, 2.0, 1.0), bucket.localOffsetHours)
        assertEquals("2025-03-23T12:20:05", bucket.fileCreatedAt.first())
        assertEquals("iSgCBIBT1VSPlVqIp5lSnyj1eQ==", bucket.thumbhash.first())
        assertEquals("Kuranda", city[2])
        assertNull(city[0])
        assertEquals("Australia", country[2])
        assertEquals(-16.819372, latitude[2]!!, 1e-9)
        assertEquals(145.633184, longitude[2]!!, 1e-9)
        assertTrue(stack.all { it == null })
    }

    @Test
    fun timelineBucketWithoutCoordinatesAndWithStack() {
        val bucket = Fixtures.decode<TimeBucketAssetResponseDto>("timeline-bucket-plain")
        assertEquals(4, bucket.id.size)
        assertNull(bucket.latitude)
        assertNull(bucket.longitude)
        assertEquals(listOf(null, "Monterosso al Mare", "Ramacca", "Ogre"), bucket.city)
        assertEquals(listOf(null, listOf("9c106ab1-b763-4471-8689-bde8b604ee5f", "3"), null, null), bucket.stack)
        assertEquals(listOf(1.244, 0.667, 0.68, 0.667), bucket.ratio)
    }

    // ---- search ------------------------------------------------------------------------------------

    @Test
    fun searchMetadata() {
        val result = Fixtures.decode<SearchResponseDto>("search-metadata")
        assertEquals(3, result.assets.total)
        assertEquals(3, result.assets.count)
        assertEquals("2", result.assets.nextPage)
        assertNull(result.assets.nextCursor)
        assertTrue(result.assets.facets.isEmpty())
        assertEquals(0, result.albums.total)
        val first = result.assets.items.first()
        val exif = first.exifInfo!!
        assertEquals("6418c37d-35b0-4011-882d-36946bc00eb7", first.id)
        assertEquals(AssetTypeEnum.IMAGE, first.type)
        assertEquals(AssetVisibility.TIMELINE, first.visibility)
        assertEquals("image/jpeg", first.originalMimeType)
        assertEquals("Canon", exif.make)
        assertEquals(1_779_462L, exif.fileSizeInByte)
        assertEquals(4537, first.width)
        assertEquals(3648, first.height)
        assertEquals("JggiBoCHeIePeIiFd3h3iIeIAAAAAAA=", first.thumbhash)
        assertEquals("2025-04-30T00:13:05.000Z", first.fileCreatedAt)
        assertNull(first.duration)
        assertNull(first.livePhotoVideoId)
        assertNull(first.stack)
    }

    @Test
    fun searchMetadataVideos() {
        val items = Fixtures.decode<SearchResponseDto>("search-metadata-video").assets.items
        assertEquals(2, items.size)
        assertTrue(items.all { it.type == AssetTypeEnum.VIDEO })
        assertEquals(917, items[0].duration)
        assertEquals(1290, items[1].duration)
        assertEquals("video/mp4", items[0].originalMimeType)
        assertEquals(1920, items[0].width)
    }

    @Test
    fun searchSmart() {
        val result = Fixtures.decode<SearchResponseDto>("search-smart")
        assertEquals(3, result.assets.items.size)
        assertEquals("690098d9-a6ce-449d-bbf2-62dd0575a007", result.assets.items.first().id)
        assertEquals(77_806L, result.assets.items.first().exifInfo!!.fileSizeInByte)
        assertEquals("2", result.assets.nextPage)
    }

    @Test
    fun searchRandomIsAPlainAssetList() {
        val assets = Fixtures.decode<List<AssetResponseDto>>("search-random")
        assertEquals(3, assets.size)
        assertTrue(assets.all { it.type == AssetTypeEnum.IMAGE })
        assertEquals("39c695ad-acf4-4c2b-942d-e7f28a497c94", assets.first().id)
    }

    @Test
    fun searchExplore() {
        val explore = Fixtures.decode<List<SearchExploreResponseDto>>("search-explore")
        assertEquals(listOf("exifInfo.city", "createdAt"), explore.map { it.fieldName })
        assertEquals("Bergamo", explore[0].items[0].value)
        assertEquals("dcd4a654-e91f-4211-a1ba-009655da4d58", explore[0].items[0].data.id)
        assertEquals("2026-01-20T15:24:40.701Z", explore[1].items[0].value)
    }

    @Test
    fun searchCitiesReturnsAssetsWithExif() {
        val assets = Fixtures.decode<List<AssetResponseDto>>("search-cities")
        assertEquals(listOf("Aalsmeerderbrug", "Amsterdam", "Annweiler am Trifels"), assets.map { it.exifInfo!!.city })
        assertEquals(52.3034777777778, assets[0].exifInfo!!.latitude!!, 1e-12)
        assertEquals(4.76209722222222, assets[0].exifInfo!!.longitude!!, 1e-12)
        assertEquals("The Netherlands", assets[0].exifInfo!!.country)
        assertEquals("image/heic", assets[0].originalMimeType)
    }

    @Test
    fun mapMarkers() {
        val markers = Fixtures.decode<List<MapMarkerResponseDto>>("map-markers")
        assertEquals(5, markers.size)
        assertEquals(
            MapMarkerResponseDto(
                id = "11b84a96-f89e-4059-988f-67cb50a807dd", lat = 44.146094, lon = 9.643879,
                city = "Monterosso al Mare", state = "Liguria", country = "Italy",
            ),
            markers.first(),
        )
    }

    // ---- albums, people, memories --------------------------------------------------------------------

    @Test
    fun albumsList() {
        val albums = Fixtures.decode<List<AlbumResponseDto>>("albums")
        assertEquals(listOf("Holiday", "Birthday", "City"), albums.map { it.albumName })
        val holiday = albums.first()
        assertEquals("f0b9c2d8-e4cc-4bdb-9c36-cda764479bd0", holiday.id)
        assertEquals(497, holiday.assetCount)
        assertEquals("f10fd233-75f1-40e0-b72a-772d30a80f79", holiday.albumThumbnailAssetId)
        assertEquals(AssetOrder.DESC, holiday.order)
        assertEquals("2002-01-20T00:00:00.000Z", holiday.startDate)
        assertEquals("2025-04-06T00:00:00.000Z", holiday.endDate)
        assertFalse(holiday.shared)
        assertFalse(holiday.hasSharedLink)
        assertTrue(holiday.isActivityEnabled)
        assertEquals(1, holiday.albumUsers.size)
        assertEquals(AlbumUserRole.OWNER, holiday.albumUsers.single().role)
        assertEquals("Jane Doe", holiday.albumUsers.single().user.name)

        val shared = albums.last()
        assertTrue(shared.shared)
        assertEquals(
            listOf(AlbumUserRole.OWNER, AlbumUserRole.EDITOR, AlbumUserRole.EDITOR, AlbumUserRole.EDITOR),
            shared.albumUsers.map { it.role },
        )
    }

    @Test
    fun albumInfoHasNoAssetsInV3() {
        val album = Fixtures.decode<AlbumResponseDto>("album-info")
        assertEquals("4cc68481-2b52-4458-9aee-d217dce30e21", album.id)
        assertEquals("2012'11 - November's Pictures", album.albumName)
        assertEquals("Pictures and videos for the month of November", album.description)
        assertEquals(5, album.assetCount)
        assertEquals("87201cca-52d3-49c8-abd9-bebe5a5ec9f2", album.albumThumbnailAssetId)
        assertNull(album.contributorCounts)
        assertEquals("2026-11-25T23:01:05.205Z", album.lastModifiedAssetTimestamp)
    }

    @Test
    fun peopleList() {
        val people = Fixtures.decode<PeopleResponseDto>("people")
        assertEquals(668, people.total)
        assertEquals(0, people.hidden)
        assertEquals(true, people.hasNextPage)
        assertEquals(listOf("The 11x Developer", "The Rabbit", "The Gate Keeper"), people.people.map { it.name })
        val first = people.people.first()
        assertEquals("a109aeb4-8dc0-4366-9276-a5c5a9303560", first.id)
        assertNull(first.birthDate)
        assertFalse(first.isHidden)
        assertEquals(false, first.isFavorite)
        assertTrue(first.thumbnailPath.endsWith("a109aeb4-8dc0-4366-9276-a5c5a9303560.jpeg"))
        assertEquals(emptyList<PersonOtherResponseDto>(), first.otherPeople)
        assertEquals(emptyList<PeopleUserResponseDto>(), first.sharedBy)
    }

    @Test
    fun onePerson() {
        val person = Fixtures.decode<PersonResponseDto>("person")
        assertEquals("a109aeb4-8dc0-4366-9276-a5c5a9303560", person.id)
        assertEquals("The 11x Developer", person.name)
        assertEquals("2026-11-25T23:01:06.848Z", person.updatedAt)
    }

    @Test
    fun memories() {
        val memories = Fixtures.decode<List<MemoryResponseDto>>("memories")
        assertEquals(2, memories.size)
        val first = memories.first()
        assertEquals("1c070531-a0e5-4ede-bd80-e95e7df1b668", first.id)
        assertEquals(MemoryType.ON_THIS_DAY, first.type)
        assertEquals(2021, first.data.year)
        assertNull(first.data.personId)
        assertEquals("2021-11-29T00:00:00.000Z", first.memoryAt)
        assertEquals("2026-11-29T00:00:00.000Z", first.showAt)
        assertEquals("2026-11-29T23:59:59.999Z", first.hideAt)
        assertFalse(first.isSaved)
        assertNull(first.seenAt)
        assertEquals(
            listOf("04faee0a-146e-4c3f-9966-805c075d8ede", "e5e0841c-d6e1-476d-97ee-130dd17df2a6"),
            first.assets.map { it.id },
        )
        assertEquals(2010, memories[1].data.year)
    }

    // ---- assets ------------------------------------------------------------------------------------

    @Test
    fun assetInfoWithExifAndPeople() {
        val asset = Fixtures.decode<AssetResponseDto>("asset-info")
        assertEquals("f02b2d6b-19ef-403b-8dbd-7899bb32a582", asset.id)
        assertEquals(AssetTypeEnum.IMAGE, asset.type)
        assertEquals("10e16a90-27ab-475d-b2b6-22131724fab8.jpg", asset.originalFileName)
        assertEquals("0E8xbDaUfp8ztkRksmhC9lB7C5c=", asset.checksum)
        assertEquals(3264, asset.width)
        assertEquals(2448, asset.height)
        assertEquals("2022-10-17T15:49:55.343Z", asset.fileCreatedAt)
        assertEquals("2022-10-17T11:49:55.343Z", asset.localDateTime)
        assertFalse(asset.isFavorite)
        assertFalse(asset.isEdited)
        assertEquals(demoUserId, asset.owner!!.id)
        assertEquals("2eaa691b-12a2-4293-ab03-7f0db1aefe61", asset.duplicateId)
        assertNull(asset.stack)
        assertEquals(emptyList<TagResponseDto>(), asset.tags)

        val exif = asset.exifInfo!!
        assertEquals("Google", exif.make)
        assertEquals("Pixel 4a", exif.model)
        assertEquals("Pixel 4a front camera 2.51mm f/2.0", exif.lensModel)
        assertEquals(3264, exif.exifImageWidth)
        assertEquals(3_316_953L, exif.fileSizeInByte)
        assertEquals(2.0, exif.fNumber!!, 1e-9)
        assertEquals(2.51, exif.focalLength!!, 1e-9)
        assertEquals(34, exif.iso)
        assertEquals("1/999", exif.exposureTime)
        assertEquals(34.3312277777778, exif.latitude!!, 1e-12)
        assertEquals(-84.2017888888889, exif.longitude!!, 1e-12)
        assertEquals("Dawsonville", exif.city)
        assertEquals("Georgia", exif.state)
        assertEquals("United States", exif.country)
        assertEquals("UTC-4", exif.timeZone)
        assertEquals("2022-10-17T15:49:55.343+00:00", exif.dateTimeOriginal)
        assertNull(exif.rating)

        val person = asset.people!!.single()
        assertEquals("The 11x Developer", person.name)
        assertEquals("a109aeb4-8dc0-4366-9276-a5c5a9303560", person.id)
    }

    @Test
    fun stacks() {
        val stacks = Fixtures.decode<List<StackResponseDto>>("stacks")
        assertEquals(2, stacks.size)
        val first = stacks.first()
        assertEquals("52a594d3-cab6-4aa0-b600-545b7ac78143", first.id)
        assertEquals("f617f7c9-b715-4502-af7c-9b4d712d8137", first.primaryAssetId)
        assertEquals(3, first.assets.size)
        assertEquals(first.primaryAssetId, first.assets.first().id)
    }

    // ---- sharing, tags, folders ----------------------------------------------------------------------

    @Test
    fun sharedLinks() {
        val link = Fixtures.decode<List<SharedLinkResponseDto>>("shared-links").single()
        assertEquals("99b40031-cbd6-461d-a7b9-71d139784c5c", link.id)
        assertEquals(SharedLinkType.INDIVIDUAL, link.type)
        assertEquals(demoUserId, link.userId)
        assertEquals("dummy-shared-link-key", link.key)
        assertTrue(link.allowDownload)
        assertFalse(link.allowUpload)
        assertTrue(link.showMetadata)
        assertNull(link.expiresAt)
        assertNull(link.description)
        assertNull(link.slug)
        assertNull(link.album)
        assertEquals("", link.password)
        assertEquals("90449c04-417c-4d74-b444-ca31b0590ec9", link.assets.single().id)
    }

    @Test
    fun partners() {
        val partners = Fixtures.decode<List<PartnerResponseDto>>("partners")
        assertEquals(listOf("Alex", "Bob", "Mich"), partners.map { it.name })
        assertEquals(listOf(UserAvatarColor.GRAY, UserAvatarColor.AMBER, UserAvatarColor.AMBER), partners.map { it.avatarColor })
        assertEquals(listOf(false, false, true), partners.map { it.inTimeline })
        assertEquals("alex@immich.app", partners.first().email)
        assertEquals("2026-01-22T14:51:07.763781+00:00", partners.first().profileChangedAt)
    }

    @Test
    fun tags() {
        val tags = Fixtures.decode<List<TagResponseDto>>("tags")
        assertEquals(4, tags.size)
        val root = tags[0]
        assertEquals("!unknown", root.name)
        assertEquals("!unknown", root.value)
        assertNull(root.parentId)
        assertNull(root.color)
        assertEquals(root.id, tags[1].parentId)
        assertEquals("!unknown/ascetic", tags[1].value)
    }

    @Test
    fun viewFolderUniquePaths() {
        val paths = Fixtures.decode<List<String>>("view-folder-unique-paths")
        assertEquals(5, paths.size)
        assertTrue(paths.all { it.startsWith("/data/upload/$demoUserId/") })
        assertEquals("/data/upload/$demoUserId/00/00", paths.first())
    }

    // ---- servers older than the pinned spec (v3.0 - v3.3) ----------------------------------------------

    private inline fun <reified T> decodeWithout(fixture: String, vararg keys: String): T {
        val json = Json.parseToJsonElement(Fixtures.text(fixture)).jsonObject
        return ImmichJson.decodeFromJsonElement(JsonObject(json.filterKeys { it !in keys }))
    }

    @Test
    fun versionWithoutFeatureLevelDecodes() {
        val version = decodeWithout<ServerVersionResponseDto>("server-version", "featureLevel")
        assertNull(version.featureLevel)
        assertEquals(3, version.major)
    }

    @Test
    fun userWithoutClusterGroupDecodes() {
        val user = decodeWithout<UserAdminResponseDto>("user-me", "clusterGroupId")
        assertNull(user.clusterGroupId)
        assertEquals("demo@immich.app", user.email)
    }

    @Test
    fun personWithoutSharingFieldsDecodes() {
        val person = decodeWithout<PersonResponseDto>("person", "otherPeople", "sharedBy", "sharedWith")
        assertNull(person.sharedBy)
        assertEquals("The 11x Developer", person.name)
    }

    @Test
    fun publicConfigWithoutNewerSectionsDecodes() {
        val config = decodeWithout<PublicConfigDto>("public-config", "ffmpeg", "map", "passkey")
        assertNull(config.map)
        assertNull(config.ffmpeg)
        assertTrue(config.passwordLogin.enabled)
    }
}
