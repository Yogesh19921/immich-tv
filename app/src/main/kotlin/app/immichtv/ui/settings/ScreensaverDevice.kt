package app.immichtv.ui.settings

import android.content.Context
import app.immichtv.slideshow.ScreensaverSetup

/** What the settings need to know about the screensaver at the moment. */
data class ScreensaverStatus(
    /** The application id of this build (it differs in the debug and perf builds); the adb commands use it. */
    val packageName: String,
    /** Immich TV is listed in the system's `screensaver_components`. */
    val selected: Boolean,
    /** `WRITE_SECURE_SETTINGS` was granted over adb, so the app can select itself. */
    val canSelfConfigure: Boolean,
    /** An Amazon device, where the Ambient Experience has to be switched off as well. */
    val fireOs: Boolean,
)

/** The device side of the screensaver set-up, behind an interface so the view model can be tested without a device. */
interface ScreensaverDevice {
    fun status(): ScreensaverStatus

    /** Selects Immich TV as the screensaver without adb; false when that is not allowed or the system refused. */
    fun trySelect(): Boolean

    /** Opens the system's screensaver settings; false when this device has no such screen. */
    fun openSystemSettings(): Boolean
}

/** [ScreensaverDevice] over [ScreensaverSetup]. Nothing here may throw: the settings must open on any device. */
internal class AndroidScreensaverDevice(context: Context) : ScreensaverDevice {
    // The application context is enough: the system settings are started in a new task.
    private val app = context.applicationContext

    override fun status() = ScreensaverStatus(
        packageName = app.packageName,
        selected = runCatching { ScreensaverSetup.isSelected(app) }.getOrDefault(false),
        canSelfConfigure = runCatching { ScreensaverSetup.canSelfConfigure(app) }.getOrDefault(false),
        fireOs = ScreensaverSetup.isFireOs(),
    )

    override fun trySelect(): Boolean = runCatching { ScreensaverSetup.trySelect(app) }.getOrDefault(false)

    override fun openSystemSettings(): Boolean = runCatching { ScreensaverSetup.openSystemSettings(app) }.getOrDefault(false)
}
