package app.immichtv.ui.settings

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import app.immichtv.R

/** Text that the UI turns into a string, so row builders and view models need no Context. */
sealed interface SettingsText {
    data class Res(@StringRes val id: Int, val args: List<Any> = emptyList()) : SettingsText

    data class Plain(val value: String) : SettingsText

    /** [parts] one after the other, e.g. the names of the enabled server features. */
    data class Join(val parts: List<SettingsText>, val separator: String = ", ") : SettingsText

    fun asString(resources: Resources): String = when (this) {
        is Res -> resources.getString(id, *args.toTypedArray())
        is Plain -> value
        is Join -> parts.joinToString(separator) { it.asString(resources) }
    }
}

internal fun res(@StringRes id: Int, vararg args: Any): SettingsText = SettingsText.Res(id, args.toList())

internal fun plain(value: String): SettingsText = SettingsText.Plain(value)

@Composable
fun SettingsText.resolve(): String = asString(LocalResources.current)

/** The entries of the left column. */
enum class SettingsCategory(@StringRes val label: Int) {
    ACCOUNT(R.string.settings_category_account),
    PHOTOS(R.string.settings_category_photos),
    SLIDESHOW(R.string.immich_slideshow),
    SCREENSAVER(R.string.screensaver_title),
    STORAGE(R.string.settings_category_storage),
    ABOUT(R.string.settings_about),
}

/** Which settings profile a playback row edits: the in-app slideshow or the screensaver. */
enum class PlaybackProfile { SLIDESHOW, SCREENSAVER }

/** The fields of `SlideshowSettings` a row can edit. The screensaver shows [VIDEOS] as "only photos". */
enum class PlaybackField { INTERVAL, SHUFFLE, VIDEOS, SOUND, KEN_BURNS, OVERLAY, TRANSITION, LOW_MEMORY }

/** Identifies a row: it keys the lazy list, the remembered focus and every action. */
enum class RowId(val profile: PlaybackProfile? = null, val field: PlaybackField? = null) {
    ACCOUNT_NAME,
    ACCOUNT_EMAIL,
    ACCOUNT_SERVER,
    ACCOUNT_SERVER_VERSION,
    ACCOUNT_FEATURES,
    SIGN_OUT,

    GRID_COLUMNS,
    FULL_QUALITY,
    SHOW_PARTNERS,
    COMPAT_VIDEO,

    SLIDESHOW_INTERVAL(PlaybackProfile.SLIDESHOW, PlaybackField.INTERVAL),
    SLIDESHOW_SHUFFLE(PlaybackProfile.SLIDESHOW, PlaybackField.SHUFFLE),
    SLIDESHOW_VIDEOS(PlaybackProfile.SLIDESHOW, PlaybackField.VIDEOS),
    SLIDESHOW_SOUND(PlaybackProfile.SLIDESHOW, PlaybackField.SOUND),
    SLIDESHOW_KEN_BURNS(PlaybackProfile.SLIDESHOW, PlaybackField.KEN_BURNS),
    SLIDESHOW_OVERLAY(PlaybackProfile.SLIDESHOW, PlaybackField.OVERLAY),
    SLIDESHOW_TRANSITION(PlaybackProfile.SLIDESHOW, PlaybackField.TRANSITION),
    SLIDESHOW_LOW_MEMORY(PlaybackProfile.SLIDESHOW, PlaybackField.LOW_MEMORY),

    SAVER_STATUS,
    SAVER_SELECT,
    SAVER_PREVIEW,
    SAVER_SYSTEM_SETTINGS,
    SAVER_HEADER_OPTIONS,
    SAVER_SOURCE,
    SAVER_ALBUM,
    SAVER_ONLY_PHOTOS(PlaybackProfile.SCREENSAVER, PlaybackField.VIDEOS),
    SAVER_SHUFFLE(PlaybackProfile.SCREENSAVER, PlaybackField.SHUFFLE),
    SAVER_INTERVAL(PlaybackProfile.SCREENSAVER, PlaybackField.INTERVAL),
    SAVER_TRANSITION(PlaybackProfile.SCREENSAVER, PlaybackField.TRANSITION),
    SAVER_KEN_BURNS(PlaybackProfile.SCREENSAVER, PlaybackField.KEN_BURNS),
    SAVER_OVERLAY(PlaybackProfile.SCREENSAVER, PlaybackField.OVERLAY),
    SAVER_SOUND(PlaybackProfile.SCREENSAVER, PlaybackField.SOUND),
    SAVER_LOW_MEMORY(PlaybackProfile.SCREENSAVER, PlaybackField.LOW_MEMORY),
    SAVER_HEADER_ADB,
    SAVER_ADB_INTRO,
    SAVER_ADB_CONNECT,
    SAVER_ADB_AMBIENT,
    SAVER_ADB_SELECT,
    SAVER_ADB_GRANT,

    CACHE_PHOTOS_DISK,
    CACHE_PHOTOS_MEMORY,
    CACHE_SLIDESHOW,
    CLEAR_CACHE,
    CLEAR_SEARCHES,

    ABOUT_APP_VERSION,
    ABOUT_UNOFFICIAL,
    ABOUT_SERVER_VERSION,
    LICENSES,
    ;

    companion object {
        /** The row that edits [field] of [profile]. */
        fun playback(profile: PlaybackProfile, field: PlaybackField): RowId =
            entries.first { it.profile == profile && it.field == field }
    }
}

/**
 * One line of the right-hand pane. Rows are plain data (no lambdas) so equal rows are skipped by Compose; what a
 * row does is decided by its [id] in the view model.
 */
sealed interface SettingsRow {
    val id: RowId

    /** Whether the D-pad can stop on the row. Read-only text is focusable so the list can scroll to it. */
    val focusable: Boolean get() = true

    /** A caption over the rows below it. */
    data class Header(override val id: RowId, val title: SettingsText) : SettingsRow {
        override val focusable: Boolean get() = false
    }

    /** Select flips it. A disabled toggle stays focusable but does nothing; [detail] says why. */
    data class Toggle(
        override val id: RowId,
        val label: SettingsText,
        val checked: Boolean,
        val detail: SettingsText? = null,
        val enabled: Boolean = true,
    ) : SettingsRow

    /** Left/Right step through [options], Select lists them. [selected] indexes [options]. */
    data class Choice(
        override val id: RowId,
        val label: SettingsText,
        val options: List<SettingsText>,
        val selected: Int,
        val detail: SettingsText? = null,
    ) : SettingsRow {
        val value: SettingsText get() = options[selected]
    }

    /** A number that Left/Right change. */
    data class Stepper(
        override val id: RowId,
        val label: SettingsText,
        val value: SettingsText,
        val canDecrease: Boolean,
        val canIncrease: Boolean,
        val detail: SettingsText? = null,
    ) : SettingsRow

    /** A read-only label and value. */
    data class Info(override val id: RowId, val label: SettingsText, val value: SettingsText) : SettingsRow

    /** A read-only paragraph, optionally followed by a [command] to type on a computer. */
    data class Note(override val id: RowId, val text: SettingsText, val command: String? = null) : SettingsRow

    /**
     * Select does something: opens a panel, runs a command. [value] is a current value shown at the right edge. A
     * disabled action stays focusable but does nothing; [busy] shows a spinner while the action runs.
     */
    data class Action(
        override val id: RowId,
        val label: SettingsText,
        val detail: SettingsText? = null,
        val value: SettingsText? = null,
        val destructive: Boolean = false,
        val busy: Boolean = false,
        val enabled: Boolean = true,
    ) : SettingsRow
}

/** What a press along the pane/category axis does to the focused row. */
sealed interface RowKeyOutcome {
    /** Change the row's value one step in this direction (-1 decrease, +1 increase). */
    data class Adjust(val direction: Int) : RowKeyOutcome

    /** Move focus back to the category list. */
    data object LeaveToCategories : RowKeyOutcome

    /** The key is used up (or means nothing here): keep focus where it is. */
    data object Consume : RowKeyOutcome
}

/**
 * A horizontal press on a row; [direction] is -1 towards the category list (Left, or Right in a right-to-left layout)
 * and +1 away from it. Rows with a value change it; every other row (and a value row that cannot go any further
 * towards the list) hands focus back to the category list. Holding the key must not run through the end of a value
 * and out of the pane, so only a fresh press leaves: [isRepeat] is true for the auto-repeat events of a held key.
 */
fun SettingsRow.onHorizontalKey(direction: Int, isRepeat: Boolean): RowKeyOutcome {
    require(direction == -1 || direction == 1) { "direction must be -1 or 1" }
    val towardsCategories = direction < 0
    return when (this) {
        is SettingsRow.Stepper -> when {
            towardsCategories && canDecrease -> RowKeyOutcome.Adjust(-1)
            !towardsCategories && canIncrease -> RowKeyOutcome.Adjust(1)
            towardsCategories && !isRepeat -> RowKeyOutcome.LeaveToCategories
            else -> RowKeyOutcome.Consume
        }
        is SettingsRow.Choice -> when {
            towardsCategories && selected > 0 -> RowKeyOutcome.Adjust(-1)
            !towardsCategories && selected < options.lastIndex -> RowKeyOutcome.Adjust(1)
            towardsCategories && !isRepeat -> RowKeyOutcome.LeaveToCategories
            else -> RowKeyOutcome.Consume
        }
        else -> if (towardsCategories) RowKeyOutcome.LeaveToCategories else RowKeyOutcome.Consume
    }
}

/** The panel that slides in over the screen. */
sealed interface SettingsPanel {
    /** The row that opened the panel; focus goes back to it when the panel closes. */
    val origin: RowId?

    data object None : SettingsPanel {
        override val origin: RowId? get() = null
    }

    /** The options of a [SettingsRow.Choice]. */
    data class Choices(val row: RowId) : SettingsPanel {
        override val origin: RowId get() = row
    }

    /** The albums the screensaver can show. */
    data object Albums : SettingsPanel {
        override val origin: RowId get() = RowId.SAVER_ALBUM
    }

    data object ConfirmSignOut : SettingsPanel {
        override val origin: RowId get() = RowId.SIGN_OUT
    }

    data object Licenses : SettingsPanel {
        override val origin: RowId get() = RowId.LICENSES
    }
}

/** Things the screen host has to do because they leave the settings screen. */
sealed interface SettingsEffect {
    data object SignOut : SettingsEffect
    data object PreviewScreensaver : SettingsEffect
}
