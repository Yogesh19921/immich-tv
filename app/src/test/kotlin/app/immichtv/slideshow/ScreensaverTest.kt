package app.immichtv.slideshow

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ScreensaverTest {

    @Test
    fun adbCommandsUseThePackageOfTheBuild() {
        val release = ScreensaverSetup.adbCommands("app.immichtv")
        val debug = ScreensaverSetup.adbCommands("app.immichtv.debug")

        assertEquals(
            "adb shell settings put secure screensaver_components app.immichtv/app.immichtv.slideshow.ImmichDreamService",
            release.selectScreensaver,
        )
        assertEquals("adb shell pm grant app.immichtv android.permission.WRITE_SECURE_SETTINGS", release.grantWriteSecureSettings)
        assertEquals("adb shell settings put secure amazon_ambient_enabled 0", release.disableFireOsAmbient)
        assertEquals(
            "adb shell settings put secure screensaver_components app.immichtv.debug/app.immichtv.slideshow.ImmichDreamService",
            debug.selectScreensaver,
        )
        assertEquals("adb shell pm grant app.immichtv.debug android.permission.WRITE_SECURE_SETTINGS", debug.grantWriteSecureSettings)
    }

    @Test
    fun selectionIsRecognizedInTheStoredSetting() {
        val pkg = "app.immichtv"
        val full = "app.immichtv/app.immichtv.slideshow.ImmichDreamService"

        assertTrue(ScreensaverSetup.containsComponent(full, pkg))
        assertTrue("the short form that adb users type", ScreensaverSetup.containsComponent("app.immichtv/.slideshow.ImmichDreamService", pkg))
        assertTrue(ScreensaverSetup.containsComponent("com.other/com.other.Dream, $full", pkg))
        assertFalse(ScreensaverSetup.containsComponent(null, pkg))
        assertFalse(ScreensaverSetup.containsComponent("", pkg))
        assertFalse(ScreensaverSetup.containsComponent("com.other/com.other.Dream", pkg))
        assertFalse("another build of the app is not this one", ScreensaverSetup.containsComponent(full, "app.immichtv.debug"))
        assertFalse(ScreensaverSetup.containsComponent("app.immichtv/", pkg))
    }

    @Test
    fun theServiceIsDeclaredInTheManifestUnderTheNameThatAdbUses() {
        val manifest = File("src/main/AndroidManifest.xml").readText()

        assertEquals("app.immichtv.slideshow.ImmichDreamService", ImmichDreamService::class.java.name)
        assertEquals(ImmichDreamService::class.java.name, ScreensaverSetup.DREAM_SERVICE_CLASS)
        assertTrue(manifest.contains("android:name=\".slideshow.ImmichDreamService\""))
        assertTrue(manifest.contains("android:permission=\"android.permission.BIND_DREAM_SERVICE\""))
        assertTrue(manifest.contains("android:resource=\"@xml/immich_dream\""))
        assertTrue(File("src/main/res/xml/immich_dream.xml").exists())
    }

    @Test
    fun theScreensaverLeavesOnSelectAndBackButNotWhileTheControllerIsOpen() {
        assertTrue(DreamKeys.exitsDream(KeyEvent.KEYCODE_DPAD_CENTER, controllerVisible = false))
        assertTrue(DreamKeys.exitsDream(KeyEvent.KEYCODE_ENTER, controllerVisible = false))
        assertFalse(DreamKeys.exitsDream(KeyEvent.KEYCODE_DPAD_CENTER, controllerVisible = true))
        assertTrue(DreamKeys.exitsDream(KeyEvent.KEYCODE_BACK, controllerVisible = true))
        assertFalse(DreamKeys.exitsDream(KeyEvent.KEYCODE_DPAD_LEFT, controllerVisible = false))
        assertFalse(DreamKeys.exitsDream(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, controllerVisible = false))
    }

    @Test
    fun theScreensaverSettingsChooseTheSource() {
        assertEquals(SlideshowSource.Random, ScreensaverSettings().toSource())
        assertEquals(SlideshowSource.Favorites, ScreensaverSettings(source = ScreensaverSourceType.FAVORITES).toSource())
        assertEquals(SlideshowSource.MainTimeline(), ScreensaverSettings(source = ScreensaverSourceType.ALL_PHOTOS).toSource())
        assertEquals(
            SlideshowSource.Album("alb", "Holiday"),
            ScreensaverSettings(source = ScreensaverSourceType.ALBUM, albumId = "alb", albumName = "Holiday").toSource(),
        )
        assertEquals(
            "no album chosen yet: random photos rather than a black screen",
            SlideshowSource.Random,
            ScreensaverSettings(source = ScreensaverSourceType.ALBUM).toSource(),
        )
    }
}
