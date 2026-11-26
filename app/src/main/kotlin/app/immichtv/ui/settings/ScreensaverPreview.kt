package app.immichtv.ui.settings

import app.immichtv.slideshow.ScreensaverSettings
import app.immichtv.slideshow.ScreensaverSourceType
import app.immichtv.slideshow.SlideshowRoute

/**
 * The in-app slideshow that shows what the screensaver would show: same photos, in the slideshow screen. For the
 * navigation graph's `onPreviewScreensaver`, which cannot start the real screensaver (only the system can).
 * An album screensaver without a chosen album plays random photos, like the screensaver itself
 * ([ScreensaverSettings.toSource]).
 */
fun ScreensaverSettings.previewRoute(): SlideshowRoute = when (source) {
    ScreensaverSourceType.RANDOM -> SlideshowRoute(SlideshowRoute.Kind.RANDOM)
    ScreensaverSourceType.FAVORITES -> SlideshowRoute(SlideshowRoute.Kind.FAVORITES)
    ScreensaverSourceType.ALBUM ->
        if (albumId == null) SlideshowRoute(SlideshowRoute.Kind.RANDOM) else SlideshowRoute(SlideshowRoute.Kind.ALBUM, id = albumId, name = albumName)
    ScreensaverSourceType.ALL_PHOTOS -> SlideshowRoute(SlideshowRoute.Kind.TIMELINE)
}
