package app.immichtv.core.data

import app.immichtv.core.api.Fixtures
import app.immichtv.core.api.generated.AssetResponseDto
import app.immichtv.core.api.generated.AssetTypeEnum
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetMappersTest {
    private val photo = Fixtures.decode<AssetResponseDto>("asset-info")

    private fun video(width: Int?, height: Int?, exifWidth: Int?, exifHeight: Int?, orientation: String?): AssetItem {
        val exif = photo.exifInfo!!.copy(exifImageWidth = exifWidth, exifImageHeight = exifHeight, orientation = orientation)
        return photo.copy(type = AssetTypeEnum.VIDEO, width = width, height = height, exifInfo = exif).toAssetItem()
    }

    @Test
    fun theServersOrientedSizeDecidesTheRatio() {
        // A Pixel video held upright: the server reports 2160x3840 while the stored EXIF size is 3840x2160 with orientation 6.
        val upright = video(width = 2160, height = 3840, exifWidth = 3840, exifHeight = 2160, orientation = "6")
        // The two may disagree (an edited asset): the server's size is the one to trust, not a guess from the EXIF.
        val edited = video(width = 2160, height = 3840, exifWidth = 3840, exifHeight = 2160, orientation = "1")

        assertEquals(2160f / 3840f, upright.ratio, 1e-6f)
        assertTrue(upright.isVertical)
        assertEquals(2160f / 3840f, edited.ratio, 1e-6f)
        assertTrue(edited.isVertical)
    }

    @Test
    fun theStoredSizeIsTurnedByItsOrientationWhenTheOrientedSizeIsMissing() {
        assertTrue(video(null, null, exifWidth = 1920, exifHeight = 1080, orientation = "6").isVertical)
        assertTrue("videos carry a rotation angle instead", video(null, null, exifWidth = 1920, exifHeight = 1080, orientation = "-90").isVertical)
        assertFalse(video(null, null, exifWidth = 1920, exifHeight = 1080, orientation = "1").isVertical)
        assertFalse(video(null, null, exifWidth = 1920, exifHeight = 1080, orientation = null).isVertical)
        assertEquals(1080f / 1920f, video(null, null, exifWidth = 1920, exifHeight = 1080, orientation = "8").ratio, 1e-6f)
    }

    @Test
    fun anAssetWithoutAnySizeIsSquare() {
        val item = video(null, null, exifWidth = null, exifHeight = null, orientation = "6")

        assertEquals(1f, item.ratio, 0f)
        assertFalse(item.isVertical)
    }
}
