package app.immichtv.slideshow

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import app.immichtv.R

/**
 * Selecting [ImmichDreamService] as the screensaver.
 *
 * Android TV and Fire OS only list their own screensavers in the settings UI, so a third-party one has to be
 * selected by writing the secure setting `screensaver_components`. That needs a computer with ADB, or the permission
 * `WRITE_SECURE_SETTINGS`, which can only be granted over ADB too but then lets the app select itself ([trySelect]).
 *
 * Fire OS (the procedure of the Immich-Android-TV project, https://github.com/giejay/Immich-Android-TV): first switch
 * off the Ambient Experience with `settings put secure amazon_ambient_enabled 0` and restart the device, then set
 * `screensaver_components`. Without the first step Fire OS keeps showing its own screensaver.
 *
 * [adbCommands] and [instructions] contain the commands for the real application id (`app.immichtv`, with a suffix
 * in the debug and perf builds); the class name is the same in every build.
 */
object ScreensaverSetup {
    /** Fully qualified; the manifest names it `.slideshow.ImmichDreamService`. */
    const val DREAM_SERVICE_CLASS = "app.immichtv.slideshow.ImmichDreamService"
    const val SETTING_SCREENSAVER = "screensaver_components"
    const val SETTING_FIRE_OS_AMBIENT = "amazon_ambient_enabled"
    const val PERMISSION_WRITE_SECURE_SETTINGS = "android.permission.WRITE_SECURE_SETTINGS"

    /** The commands to run on a computer, in this order (the first one on Fire OS only). */
    data class AdbCommands(
        val disableFireOsAmbient: String,
        val selectScreensaver: String,
        val grantWriteSecureSettings: String,
    )

    // ---- Pure logic ------------------------------------------------------------------------

    /** `package/class`, the form `screensaver_components` stores. */
    fun flattenedComponent(packageName: String): String = "$packageName/$DREAM_SERVICE_CLASS"

    fun adbCommands(packageName: String) = AdbCommands(
        disableFireOsAmbient = "adb shell settings put secure $SETTING_FIRE_OS_AMBIENT 0",
        selectScreensaver = "adb shell settings put secure $SETTING_SCREENSAVER ${flattenedComponent(packageName)}",
        grantWriteSecureSettings = "adb shell pm grant $packageName $PERMISSION_WRITE_SECURE_SETTINGS",
    )

    /**
     * Whether [setting], the comma-separated value of `screensaver_components`, lists our service. Entries may use
     * the short class form (`app.immichtv/.slideshow.ImmichDreamService`).
     */
    fun containsComponent(setting: String?, packageName: String): Boolean {
        val ours = flattenedComponent(packageName)
        return setting.orEmpty().split(',').any { normalize(it.trim()) == ours }
    }

    private fun normalize(entry: String): String? {
        val slash = entry.indexOf('/')
        if (slash <= 0 || slash == entry.lastIndex) return null
        val pkg = entry.substring(0, slash)
        val cls = entry.substring(slash + 1).let { if (it.startsWith(".")) pkg + it else it }
        return "$pkg/$cls"
    }

    // ---- Device ----------------------------------------------------------------------------

    fun componentName(packageName: String): ComponentName = ComponentName(packageName, DREAM_SERVICE_CLASS)

    fun componentName(context: Context): ComponentName = componentName(context.packageName)

    fun isSelected(context: Context): Boolean =
        containsComponent(Settings.Secure.getString(context.contentResolver, SETTING_SCREENSAVER), context.packageName)

    /** True once `adb shell pm grant <package> android.permission.WRITE_SECURE_SETTINGS` was run. */
    fun canSelfConfigure(context: Context): Boolean =
        context.checkSelfPermission(PERMISSION_WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Selects the dream without ADB. False when the permission is missing or the system refused. */
    fun trySelect(context: Context): Boolean {
        if (!canSelfConfigure(context)) return false
        return try {
            Settings.Secure.putString(context.contentResolver, SETTING_SCREENSAVER, flattenedComponent(context.packageName))
        } catch (e: SecurityException) {
            false
        }
    }

    /**
     * Opens the system's screensaver settings, where the dream can be picked on devices that list third-party ones.
     * False when there is no such screen: then show [instructions]. Google TV's picker only knows Google's own
     * screensavers, so it is not opened there.
     */
    fun openSystemSettings(context: Context): Boolean {
        if (Build.MANUFACTURER.equals("Google", ignoreCase = true)) return false
        val candidates = listOf(
            Intent(Settings.ACTION_DREAM_SETTINGS),
            Intent(Intent.ACTION_MAIN).setClassName("com.android.tv.settings", "com.android.tv.settings.device.display.daydream.DaydreamActivity"),
        )
        for (intent in candidates) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (e: ActivityNotFoundException) {
                continue
            } catch (e: SecurityException) {
                continue
            }
        }
        return false
    }

    /** True on Amazon devices, which need the Ambient Experience switched off first. */
    fun isFireOs(): Boolean = Build.MANUFACTURER.equals("Amazon", ignoreCase = true)

    /** The step-by-step text for the user, with the commands for this build. */
    fun instructions(context: Context): String {
        val commands = adbCommands(context.packageName)
        return context.getString(
            R.string.screensaver_adb_instructions,
            commands.disableFireOsAmbient,
            commands.selectScreensaver,
            commands.grantWriteSecureSettings,
        )
    }
}
