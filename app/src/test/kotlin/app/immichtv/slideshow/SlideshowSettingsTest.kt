package app.immichtv.slideshow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlideshowSettingsTest {

    private val prefs = FakeSharedPreferences()

    @Test
    fun appAndScreensaverStartWithTheirOwnDefaults() {
        val repo = SlideshowSettingsRepository(prefs)

        val app = repo.slideshow.value
        assertEquals(8, app.intervalSeconds)
        assertTrue("the app slideshow plays videos", app.includeVideos)
        assertTrue(app.playVideoSound)

        val dream = repo.screensaver.value
        assertEquals(ScreensaverSourceType.RANDOM, dream.source)
        assertTrue("the screensaver shows photos only", dream.onlyPhotos)
        assertFalse(dream.playback.playVideoSound)
        assertEquals("a screensaver keeps each photo longer than the slideshow", 15, dream.playback.intervalSeconds)
    }

    @Test
    fun aChosenScreensaverIntervalWinsOverTheDefaultAndLeavesTheAppAlone() {
        val repo = SlideshowSettingsRepository(prefs)

        repo.updateScreensaver { it.copy(playback = it.playback.copy(intervalSeconds = 5)) }

        val reloaded = SlideshowSettingsRepository(prefs)
        assertEquals(5, reloaded.screensaver.value.playback.intervalSeconds)
        assertEquals(8, reloaded.slideshow.value.intervalSeconds)
    }

    @Test
    fun zoomAndPanIsOffBeforeAndroid8() {
        assertFalse(SlideshowSettingsRepository.Defaults.forDevice(sdkInt = 25, isLowRamDevice = false).slideshow().kenBurns)
        assertTrue(SlideshowSettingsRepository.Defaults.forDevice(sdkInt = 26, isLowRamDevice = false).screensaver().playback.kenBurns)
        assertTrue(SlideshowSettingsRepository.Defaults.forDevice(sdkInt = 28, isLowRamDevice = true).slideshow().lowMemory)

        val repo = SlideshowSettingsRepository(prefs, SlideshowSettingsRepository.Defaults.forDevice(25, false))
        assertFalse(repo.screensaver.value.playback.kenBurns)
        repo.updateScreensaver { it.copy(playback = it.playback.copy(kenBurns = true)) }
        assertTrue("an explicit choice wins over the device default", repo.screensaver.value.playback.kenBurns)
    }

    @Test
    fun changesSurviveARestartAndStayIndependent() {
        val repo = SlideshowSettingsRepository(prefs)
        repo.updateSlideshow { it.copy(intervalSeconds = 30, shuffle = true, transition = TransitionSpeed.SLOW, showOverlay = false) }
        repo.updateScreensaver {
            it.copy(source = ScreensaverSourceType.ALBUM, albumId = "alb-1", albumName = "Holiday").withOnlyPhotos(false)
        }

        val reloaded = SlideshowSettingsRepository(prefs)

        with(reloaded.slideshow.value) {
            assertEquals(30, intervalSeconds)
            assertTrue(shuffle)
            assertEquals(TransitionSpeed.SLOW, transition)
            assertFalse(showOverlay)
        }
        with(reloaded.screensaver.value) {
            assertEquals(ScreensaverSourceType.ALBUM, source)
            assertEquals("alb-1", albumId)
            assertEquals("Holiday", albumName)
            assertFalse(onlyPhotos)
            assertEquals("the app's interval does not reach the screensaver", ScreensaverSettings.DEFAULT_INTERVAL_SECONDS, playback.intervalSeconds)
        }
    }

    @Test
    fun intervalIsKeptInRange() {
        val repo = SlideshowSettingsRepository(prefs)

        repo.updateSlideshow { it.copy(intervalSeconds = 0) }
        assertEquals(SlideshowSettings.MIN_INTERVAL_SECONDS, repo.slideshow.value.intervalSeconds)
        repo.updateSlideshow { it.copy(intervalSeconds = 100_000) }
        assertEquals(SlideshowSettings.MAX_INTERVAL_SECONDS, repo.slideshow.value.intervalSeconds)

        prefs.edit().putInt("app.interval", -5).apply()
        assertEquals(SlideshowSettings.MIN_INTERVAL_SECONDS, SlideshowSettingsRepository(prefs).slideshow.value.intervalSeconds)
    }

    @Test
    fun unknownStoredValuesFallBackToTheDefaults() {
        prefs.edit().putString("app.transition", "WARP").putString("dream.source", "RECENT").apply()

        val repo = SlideshowSettingsRepository(prefs)

        assertEquals(TransitionSpeed.NORMAL, repo.slideshow.value.transition)
        assertEquals(ScreensaverSourceType.RANDOM, repo.screensaver.value.source)
        assertNull(repo.screensaver.value.albumId)
    }

    @Test
    fun instancesOverTheSamePreferencesStayInSync() {
        val first = SlideshowSettingsRepository(prefs)
        val second = SlideshowSettingsRepository(prefs)

        first.updateSlideshow { it.copy(lowMemory = true) }
        first.updateScreensaver { it.copy(source = ScreensaverSourceType.FAVORITES) }

        assertTrue(second.slideshow.value.lowMemory)
        assertEquals(ScreensaverSourceType.FAVORITES, second.screensaver.value.source)
    }
}
