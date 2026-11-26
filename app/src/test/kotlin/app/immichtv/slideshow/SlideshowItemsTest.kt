package app.immichtv.slideshow

import app.immichtv.core.data.AssetItem
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.common.Formatters
import kotlinx.coroutines.runBlocking
import nl.giejay.mediaslider.model.MetaDataType
import nl.giejay.mediaslider.model.SliderItemType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class SlideshowItemsTest {

    private val media = MediaUrls("https://photos.example/api/")
    private val taken = LocalDateTime.of(2025, 4, 30, 13, 5)

    private fun photo(city: String? = "Paris", country: String? = "France", ratio: Float = 1.5f) =
        AssetItem("p1", isVideo = false, ratio = ratio, takenAt = taken, city = city, country = country, isFavorite = true)

    @Test
    fun aPhotoUsesTheServerPreviewForBothTheImageAndTheThumbnail() {
        val item = photo().toSliderItem(media)

        val preview = "https://photos.example/api/assets/p1/thumbnail?size=preview&edited=true"
        assertEquals("p1", item.id)
        assertEquals(SliderItemType.IMAGE, item.type)
        assertEquals(preview, item.url)
        assertEquals(preview, item.thumbnailUrl)
        assertTrue(item.isFavorite)
        assertFalse(item.isPanorama)
    }

    @Test
    fun aVideoStreamsThePlaybackRenditionAndShowsTheSmallThumbnailAsPoster() {
        val item = AssetItem("v1", isVideo = true, ratio = 3f).toSliderItem(media)

        assertEquals(SliderItemType.VIDEO, item.type)
        assertEquals("https://photos.example/api/assets/v1/video/playback", item.url)
        assertEquals("https://photos.example/api/assets/v1/thumbnail?size=thumbnail&edited=true", item.thumbnailUrl)
        assertFalse("only photos count as panoramas", item.isPanorama)
    }

    @Test
    fun veryWidePhotosAreTreatedAsPanoramas() {
        assertTrue(photo(ratio = 2.6f).toSliderItem(media).isPanorama)
        assertFalse(photo(ratio = 1.9f).toSliderItem(media).isPanorama)
    }

    @Test
    fun verticalVideosAreDrawnInATextureViewAndEverythingElseInASurfaceView() {
        // The slider picks a TextureView for any orientation but 1. A SurfaceView shows a vertical phone video sideways and
        // stretched on TV hardware that ignores the rotation flag of its video layer.
        assertEquals(VERTICAL_VIDEO_ORIENTATION, AssetItem("v", isVideo = true, ratio = 0.5625f).toSliderItem(media).orientation)
        assertEquals(UPRIGHT_ORIENTATION, AssetItem("v", isVideo = true, ratio = 1.7778f).toSliderItem(media).orientation)
        assertEquals(UPRIGHT_ORIENTATION, AssetItem("v", isVideo = true).toSliderItem(media).orientation)
        assertEquals("photos have no video surface", UPRIGHT_ORIENTATION, photo(ratio = 0.75f).toSliderItem(media).orientation)
    }

    @Test
    fun overlayShowsTheLocalizedDateAndCityWithCountry() = runBlocking {
        val item = photo().toSliderItem(media)

        assertEquals(Formatters.date(taken), item.get(MetaDataType.DATE))
        assertEquals("Paris, France", item.get(MetaDataType.CITY))
    }

    @Test
    fun overlayLeavesOutWhatIsUnknown() = runBlocking {
        val onlyCountry = photo(city = null).toSliderItem(media)
        val blankCity = photo(city = "  ").toSliderItem(media)
        val nothing = AssetItem("x", isVideo = false).toSliderItem(media)

        assertEquals("France", onlyCountry.get(MetaDataType.CITY))
        assertEquals("France", blankCity.get(MetaDataType.CITY))
        assertNull(nothing.get(MetaDataType.DATE))
        assertNull(nothing.get(MetaDataType.CITY))
    }

    @Test
    fun theViewHolderWrapsASingleSlide() {
        val holder = photo().toSliderItemViewHolder(media)

        assertFalse(holder.hasSecondaryItem())
        assertEquals(listOf("p1"), holder.ids())
    }

    @Test
    fun configurationFollowsTheSettings() {
        val plain = SlideshowConfig.create(SlideshowSettings(), emptyList(), loadMore = null, selectTogglesPlayback = true)

        assertEquals(8, plain.interval)
        assertTrue("images are only ever decoded from the preview", plain.isOnlyUseThumbnails)
        assertFalse(plain.useLargeVideoBuffer)
        assertNotNull("video buffering is capped", plain.loadControl)
        assertTrue(plain.zoomAndScrollPanorama)
        assertTrue(plain.enableSlideAnimation)
        assertTrue("pictures dissolve into each other", plain.fadeTransition)
        assertEquals(TransitionSpeed.NORMAL.millis, plain.animationSpeedMillis)
        assertEquals(2, plain.metaDataConfig.size)
        assertTrue(plain.isGradiantOverlayVisible)
        assertEquals(1, plain.viewPlugins.size)
        assertEquals(1, plain.controllerPlugins.size)

        val lean = SlideshowConfig.create(
            SlideshowSettings(lowMemory = true, showOverlay = false, transition = TransitionSpeed.OFF, playVideoSound = false),
            emptyList(),
            loadMore = null,
            selectTogglesPlayback = false,
        )

        assertFalse("low memory turns zoom and pan off", lean.zoomAndScrollPanorama)
        assertFalse("no transition means an instant change", lean.enableSlideAnimation)
        assertFalse(lean.isVideoSoundEnable)
        assertTrue(lean.metaDataConfig.isEmpty())
        assertFalse(lean.isGradiantOverlayVisible)
        assertTrue(lean.viewPlugins.isEmpty())
    }

    @Test
    fun theScreensaverPlaysShorterPlaylistsThanTheApp() {
        val normal = SlideshowSettings()
        val lean = SlideshowSettings(lowMemory = true)

        assertTrue(normal.loaderOptions(inApp = true).maxItems > normal.loaderOptions(inApp = false).maxItems)
        assertTrue(lean.loaderOptions(inApp = false).maxItems < normal.loaderOptions(inApp = false).maxItems)
        assertEquals(false, SlideshowSettings(includeVideos = false).loaderOptions(inApp = false).includeVideos)
    }
}
