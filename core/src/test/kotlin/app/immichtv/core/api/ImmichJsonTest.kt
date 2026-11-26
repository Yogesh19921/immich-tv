package app.immichtv.core.api

import app.immichtv.core.api.generated.AlbumResponseDto
import app.immichtv.core.api.generated.AssetOrder
import app.immichtv.core.api.generated.AssetResponseDto
import app.immichtv.core.api.generated.AssetTypeEnum
import app.immichtv.core.api.generated.AssetVisibility
import app.immichtv.core.api.generated.MetadataSearchDto
import app.immichtv.core.api.generated.PartnerDirection
import app.immichtv.core.api.generated.SearchSuggestionType
import app.immichtv.core.api.generated.TimeBucketAssetResponseDto
import app.immichtv.core.api.generated.UserAvatarColor
import app.immichtv.core.api.generated.UserConfigDto
import app.immichtv.core.api.generated.UserResponseDto
import app.immichtv.core.api.generated.VideoCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the behavior the app relies on from [ImmichJson] together with the generated enums. */
class ImmichJsonTest {
    private fun assetInfo(vararg replacements: Pair<String, String>): AssetResponseDto =
        ImmichJson.decodeFromString(replacements.fold(Fixtures.text("asset-info")) { json, (from, to) -> json.replace(from, to) })

    @Test
    fun unknownEnumValueOnARequiredPropertyBecomesUnknown() {
        val asset = assetInfo("\"type\": \"IMAGE\"" to "\"type\": \"HOLOGRAM\"", "\"visibility\": \"timeline\"" to "\"visibility\": \"secret\"")

        assertEquals(AssetTypeEnum.UNKNOWN, asset.type)
        assertEquals(AssetVisibility.UNKNOWN, asset.visibility)
        assertEquals("f02b2d6b-19ef-403b-8dbd-7899bb32a582", asset.id)
    }

    @Test
    fun nullForARequiredEnumPropertyBecomesUnknown() {
        assertEquals(AssetTypeEnum.UNKNOWN, assetInfo("\"type\": \"IMAGE\"" to "\"type\": null").type)
    }

    @Test
    fun unknownEnumValueOnAnOptionalPropertyBecomesNull() {
        val json = Fixtures.text("album-info").replace("\"order\": \"desc\"", "\"order\": \"sideways\"")

        assertNull(ImmichJson.decodeFromString<AlbumResponseDto>(json).order)
    }

    @Test
    fun unknownEnumElementsInsideListsBecomeUnknown() {
        val bucketJson = Fixtures.text("timeline-bucket-plain")
            .replaceFirst("\"timeline\"", "\"secret\"")
        val bucket = ImmichJson.decodeFromString<TimeBucketAssetResponseDto>(bucketJson)
        assertEquals(
            listOf(AssetVisibility.UNKNOWN, AssetVisibility.TIMELINE, AssetVisibility.TIMELINE, AssetVisibility.TIMELINE),
            bucket.visibility,
        )

        val configJson = Fixtures.text("user-config").replace("\"hevc\"", "\"av2\"")
        assertEquals(
            listOf(VideoCodec.H264, VideoCodec.UNKNOWN),
            ImmichJson.decodeFromString<UserConfigDto>(configJson).ffmpeg.realtime.videoCodecs,
        )
    }

    @Test
    fun driftAuditSeesEnumsThatFellBackToUnknown() {
        val known = assetInfo()
        val unknown = assetInfo("\"type\": \"IMAGE\"" to "\"type\": \"HOLOGRAM\"")

        assertFalse(DriftAudit.hasCoercedEnum(known))
        assertTrue(DriftAudit.hasCoercedEnum(unknown))
    }

    @Test
    fun unknownKeysAreIgnored() {
        val json = Fixtures.text("user-me").replaceFirst("{", "{\"someFutureField\": {\"nested\": [1, 2, 3]},")

        assertEquals(UserAvatarColor.YELLOW, ImmichJson.decodeFromString<UserResponseDto>(json).avatarColor)
    }

    @Test
    fun requestBodiesOmitNullsAndDefaults() {
        assertEquals("{}", ImmichJson.encodeToString(MetadataSearchDto()))
        assertEquals(
            """{"size":2,"type":"VIDEO","visibility":"archive","withExif":true}""",
            ImmichJson.encodeToString(
                MetadataSearchDto(size = 2, withExif = true, type = AssetTypeEnum.VIDEO, visibility = AssetVisibility.ARCHIVE),
            ),
        )
    }

    @Test
    fun enumsPrintTheirWireValueBecauseRetrofitUsesToStringForQueryParameters() {
        assertEquals("shared-by", PartnerDirection.SHARED_BY.toString())
        assertEquals("camera-lens-model", SearchSuggestionType.CAMERA_LENS_MODEL.toString())
        assertEquals("desc", AssetOrder.DESC.toString())
        assertEquals("IMAGE", AssetTypeEnum.IMAGE.toString())
    }
}
