package app.immichtv.ui.settings

import app.immichtv.slideshow.ScreensaverSettings
import app.immichtv.slideshow.ScreensaverSourceType
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreensaverPreviewTest {

    @Test
    fun thePreviewPlaysWhatTheScreensaverPlays() {
        val settings = listOf(
            ScreensaverSettings(source = ScreensaverSourceType.RANDOM),
            ScreensaverSettings(source = ScreensaverSourceType.FAVORITES),
            ScreensaverSettings(source = ScreensaverSourceType.ALL_PHOTOS),
            ScreensaverSettings(source = ScreensaverSourceType.ALBUM, albumId = "alb", albumName = "Holiday"),
            ScreensaverSettings(source = ScreensaverSourceType.ALBUM),
        )

        for (saver in settings) {
            assertEquals("$saver", saver.toSource(), saver.previewRoute().toSource())
        }
    }
}
