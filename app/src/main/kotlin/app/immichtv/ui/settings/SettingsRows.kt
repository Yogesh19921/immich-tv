package app.immichtv.ui.settings

import app.immichtv.R
import app.immichtv.core.data.ServerCapabilities
import app.immichtv.di.AppSettings
import app.immichtv.slideshow.ScreensaverSettings
import app.immichtv.slideshow.ScreensaverSetup
import app.immichtv.slideshow.ScreensaverSourceType
import app.immichtv.slideshow.SlideshowSettings
import app.immichtv.slideshow.TransitionSpeed
import app.immichtv.ui.settings.SettingsRow.Action
import app.immichtv.ui.settings.SettingsRow.Choice
import app.immichtv.ui.settings.SettingsRow.Header
import app.immichtv.ui.settings.SettingsRow.Info
import app.immichtv.ui.settings.SettingsRow.Note
import app.immichtv.ui.settings.SettingsRow.Stepper
import app.immichtv.ui.settings.SettingsRow.Toggle

/** Who is signed in where. */
data class AccountInfo(val userName: String, val userEmail: String, val serverUrl: String, val appVersion: String)

/** Everything the rows of every category are derived from. */
data class SettingsInputs(
    val account: AccountInfo,
    val setup: ScreensaverStatus,
    val capabilities: ServerCapabilities = ServerCapabilities(),
    val gridColumns: Int = AppSettings.DEFAULT_COLUMNS,
    val fullQuality: Boolean = false,
    val showPartners: Boolean = true,
    val compatVideo: Boolean = false,
    val slideshow: SlideshowSettings = SlideshowSettings(),
    val screensaver: ScreensaverSettings = ScreensaverSettings(),
    val cache: CacheState = CacheState(),
    val recentSearches: Int = 0,
)

/** Turns [SettingsInputs] into the rows of one category. Pure, so the rules (what is shown when) are unit-tested. */
internal object SettingsRows {
    /** The command that connects a computer to the TV; the address is for the user to fill in. */
    const val ADB_CONNECT_COMMAND = "adb connect TV_IP_ADDRESS"

    fun build(category: SettingsCategory, inputs: SettingsInputs): List<SettingsRow> = when (category) {
        SettingsCategory.ACCOUNT -> account(inputs)
        SettingsCategory.PHOTOS -> photos(inputs)
        SettingsCategory.SLIDESHOW -> slideshow(inputs.slideshow)
        SettingsCategory.SCREENSAVER -> screensaver(inputs)
        SettingsCategory.STORAGE -> storage(inputs)
        SettingsCategory.ABOUT -> about(inputs)
    }

    // ---- Account ---------------------------------------------------------------------------

    private fun account(i: SettingsInputs): List<SettingsRow> = buildList {
        if (i.account.userName.isNotBlank()) add(Info(RowId.ACCOUNT_NAME, res(R.string.immich_name), plain(i.account.userName)))
        add(Info(RowId.ACCOUNT_EMAIL, res(R.string.immich_email), plain(i.account.userEmail)))
        add(Info(RowId.ACCOUNT_SERVER, res(R.string.immich_login_form_endpoint_url), plain(i.account.serverUrl)))
        add(Info(RowId.ACCOUNT_SERVER_VERSION, res(R.string.settings_server_version), serverVersion(i.capabilities)))
        add(Info(RowId.ACCOUNT_FEATURES, res(R.string.settings_server_features), serverFeatures(i.capabilities)))
        add(Action(RowId.SIGN_OUT, res(R.string.immich_sign_out), destructive = true))
    }

    private fun serverVersion(capabilities: ServerCapabilities): SettingsText =
        capabilities.version.ifBlank { null }?.let(::plain) ?: res(R.string.immich_unknown)

    /** The server features the app uses that are switched on, or "None". */
    fun serverFeatures(capabilities: ServerCapabilities): SettingsText {
        val enabled = buildList {
            if (capabilities.smartSearch) add(res(R.string.settings_feature_smart_search))
            if (capabilities.ocr) add(res(R.string.settings_feature_ocr))
            if (capabilities.map) add(res(R.string.immich_map))
            if (capabilities.trash) add(res(R.string.immich_trash))
            if (capabilities.facialRecognition) add(res(R.string.settings_feature_faces))
            if (capabilities.realtimeTranscoding) add(res(R.string.settings_feature_transcoding))
        }
        return if (enabled.isEmpty()) res(R.string.immich_none) else SettingsText.Join(enabled)
    }

    // ---- Photos & videos -------------------------------------------------------------------

    private fun photos(i: SettingsInputs): List<SettingsRow> {
        val columns = i.gridColumns.coerceIn(AppSettings.MIN_COLUMNS, AppSettings.MAX_COLUMNS)
        return listOf(
            Stepper(
                id = RowId.GRID_COLUMNS,
                label = res(R.string.settings_grid_columns),
                value = plain(columns.toString()),
                canDecrease = columns > AppSettings.MIN_COLUMNS,
                canIncrease = columns < AppSettings.MAX_COLUMNS,
            ),
            Toggle(
                id = RowId.FULL_QUALITY,
                label = res(R.string.immich_display_original_photos),
                checked = i.fullQuality,
                detail = res(R.string.settings_full_quality_detail),
            ),
            Toggle(
                id = RowId.SHOW_PARTNERS,
                label = res(R.string.settings_show_partners),
                checked = i.showPartners,
                detail = res(R.string.settings_show_partners_detail),
            ),
            Toggle(
                id = RowId.COMPAT_VIDEO,
                label = res(R.string.settings_compat_video),
                checked = i.compatVideo,
                detail = res(R.string.settings_compat_video_detail),
            ),
        )
    }

    // ---- Slideshow and screensaver playback ------------------------------------------------

    private fun slideshow(s: SlideshowSettings): List<SettingsRow> = listOf(
        intervalRow(PlaybackProfile.SLIDESHOW, s),
        shuffleRow(PlaybackProfile.SLIDESHOW, s),
        Toggle(
            id = RowId.SLIDESHOW_VIDEOS,
            label = res(R.string.immich_videos),
            checked = s.includeVideos,
            detail = res(R.string.settings_videos_detail),
        ),
        soundRow(PlaybackProfile.SLIDESHOW, s),
        kenBurnsRow(PlaybackProfile.SLIDESHOW, s),
        overlayRow(PlaybackProfile.SLIDESHOW, s),
        transitionRow(PlaybackProfile.SLIDESHOW, s),
        lowMemoryRow(PlaybackProfile.SLIDESHOW, s),
    )

    private fun intervalRow(profile: PlaybackProfile, s: SlideshowSettings) = Stepper(
        id = RowId.playback(profile, PlaybackField.INTERVAL),
        label = res(R.string.settings_interval),
        value = IntervalSteps.format(s.intervalSeconds),
        canDecrease = IntervalSteps.canDecrease(s.intervalSeconds),
        canIncrease = IntervalSteps.canIncrease(s.intervalSeconds),
    )

    private fun shuffleRow(profile: PlaybackProfile, s: SlideshowSettings) =
        Toggle(RowId.playback(profile, PlaybackField.SHUFFLE), res(R.string.immich_shuffle), s.shuffle)

    /** Sound only exists while videos are part of the show. */
    private fun soundRow(profile: PlaybackProfile, s: SlideshowSettings) = Toggle(
        id = RowId.playback(profile, PlaybackField.SOUND),
        label = res(R.string.settings_video_sound),
        checked = s.playVideoSound && s.includeVideos,
        detail = if (s.includeVideos) null else res(R.string.settings_sound_needs_videos),
        enabled = s.includeVideos,
    )

    /** The player draws no zoom and pan in low-memory mode, so the row shows what will actually happen. */
    private fun kenBurnsRow(profile: PlaybackProfile, s: SlideshowSettings) = Toggle(
        id = RowId.playback(profile, PlaybackField.KEN_BURNS),
        label = res(R.string.settings_ken_burns),
        checked = s.kenBurns && !s.lowMemory,
        detail = if (s.lowMemory) res(R.string.settings_ken_burns_low_memory) else res(R.string.settings_ken_burns_detail),
        enabled = !s.lowMemory,
    )

    private fun overlayRow(profile: PlaybackProfile, s: SlideshowSettings) =
        Toggle(RowId.playback(profile, PlaybackField.OVERLAY), res(R.string.immich_show_slideshow_metadata_overlay), s.showOverlay)

    private fun transitionRow(profile: PlaybackProfile, s: SlideshowSettings) = Choice(
        id = RowId.playback(profile, PlaybackField.TRANSITION),
        label = res(R.string.settings_transition),
        options = TransitionSpeed.entries.map(::transitionLabel),
        selected = s.transition.ordinal,
    )

    private fun lowMemoryRow(profile: PlaybackProfile, s: SlideshowSettings) = Toggle(
        id = RowId.playback(profile, PlaybackField.LOW_MEMORY),
        label = res(R.string.settings_low_memory),
        checked = s.lowMemory,
        detail = res(R.string.settings_low_memory_detail),
    )

    fun transitionLabel(speed: TransitionSpeed): SettingsText = when (speed) {
        TransitionSpeed.OFF -> res(R.string.settings_off)
        TransitionSpeed.FAST -> res(R.string.settings_transition_fast)
        TransitionSpeed.NORMAL -> res(R.string.settings_transition_normal)
        TransitionSpeed.SLOW -> res(R.string.settings_transition_slow)
    }

    // ---- Screensaver -----------------------------------------------------------------------

    private fun screensaver(i: SettingsInputs): List<SettingsRow> {
        val saver = i.screensaver
        val playback = saver.playback
        val profile = PlaybackProfile.SCREENSAVER
        return buildList {
            add(
                Info(
                    RowId.SAVER_STATUS,
                    res(R.string.screensaver_title),
                    res(if (i.setup.selected) R.string.screensaver_selected else R.string.screensaver_not_selected),
                ),
            )
            // Stays when the screensaver is already selected: a row that vanishes under the focus would strand it.
            if (i.setup.canSelfConfigure) {
                add(Action(RowId.SAVER_SELECT, res(R.string.settings_saver_select), res(R.string.settings_saver_select_detail)))
            }
            add(Action(RowId.SAVER_PREVIEW, res(R.string.settings_saver_preview), res(R.string.settings_saver_preview_detail)))
            add(Action(RowId.SAVER_SYSTEM_SETTINGS, res(R.string.settings_saver_system), res(R.string.settings_saver_system_detail)))

            add(Header(RowId.SAVER_HEADER_OPTIONS, res(R.string.settings_saver_options)))
            add(
                Choice(
                    id = RowId.SAVER_SOURCE,
                    label = res(R.string.settings_saver_source),
                    options = ScreensaverSourceType.entries.map(::sourceLabel),
                    selected = saver.source.ordinal,
                ),
            )
            if (saver.source == ScreensaverSourceType.ALBUM) add(albumRow(saver))
            add(
                Toggle(
                    id = RowId.SAVER_ONLY_PHOTOS,
                    label = res(R.string.settings_only_photos),
                    checked = saver.onlyPhotos,
                    detail = res(R.string.settings_only_photos_detail),
                ),
            )
            // Random assets come in random order anyway.
            if (saver.source != ScreensaverSourceType.RANDOM) add(shuffleRow(profile, playback))
            add(intervalRow(profile, playback))
            add(transitionRow(profile, playback))
            add(kenBurnsRow(profile, playback))
            add(overlayRow(profile, playback))
            if (!saver.onlyPhotos) add(soundRow(profile, playback))
            add(lowMemoryRow(profile, playback))

            addAll(adbSteps(i.setup))
        }
    }

    fun sourceLabel(type: ScreensaverSourceType): SettingsText = when (type) {
        ScreensaverSourceType.RANDOM -> res(R.string.settings_source_random)
        ScreensaverSourceType.FAVORITES -> res(R.string.immich_favorites)
        ScreensaverSourceType.ALBUM -> res(R.string.immich_album)
        ScreensaverSourceType.ALL_PHOTOS -> res(R.string.settings_source_all)
    }

    private fun albumRow(saver: ScreensaverSettings): Action {
        val chosen = saver.albumId != null
        val name = saver.albumName?.takeIf { it.isNotBlank() }
        return Action(
            id = RowId.SAVER_ALBUM,
            label = res(R.string.immich_album),
            value = when {
                name != null -> plain(name)
                chosen -> res(R.string.immich_unnamed_album)
                else -> res(R.string.settings_saver_album_none)
            },
            detail = if (chosen) null else res(R.string.settings_saver_album_detail),
        )
    }

    /** What to type on a computer to select the screensaver, with the commands of this build and device. */
    private fun adbSteps(setup: ScreensaverStatus): List<SettingsRow> = buildList {
        val commands = ScreensaverSetup.adbCommands(setup.packageName)
        var step = 1
        add(Header(RowId.SAVER_HEADER_ADB, res(R.string.settings_saver_adb_header)))
        add(Note(RowId.SAVER_ADB_INTRO, res(R.string.settings_saver_adb_intro)))
        add(Note(RowId.SAVER_ADB_CONNECT, res(R.string.settings_saver_adb_connect, step++), ADB_CONNECT_COMMAND))
        if (setup.fireOs) {
            add(Note(RowId.SAVER_ADB_AMBIENT, res(R.string.settings_saver_adb_ambient, step++), commands.disableFireOsAmbient))
        }
        add(Note(RowId.SAVER_ADB_SELECT, res(R.string.settings_saver_adb_select, step), commands.selectScreensaver))
        if (!setup.canSelfConfigure) {
            add(Note(RowId.SAVER_ADB_GRANT, res(R.string.settings_saver_adb_grant), commands.grantWriteSecureSettings))
        }
    }

    // ---- Storage ---------------------------------------------------------------------------

    private fun storage(i: SettingsInputs): List<SettingsRow> {
        val usage = i.cache.usage
        fun size(bytes: Long?): SettingsText = if (bytes == null) res(R.string.settings_cache_measuring) else plain(ByteFormat.format(bytes))
        return buildList {
            add(Info(RowId.CACHE_PHOTOS_DISK, res(R.string.settings_cache_photos), size(usage?.photoDiskBytes)))
            add(Info(RowId.CACHE_PHOTOS_MEMORY, res(R.string.settings_cache_memory), size(usage?.photoMemoryBytes)))
            add(Info(RowId.CACHE_SLIDESHOW, res(R.string.settings_cache_slideshow), size(usage?.slideshowDiskBytes)))
            add(
                Action(
                    id = RowId.CLEAR_CACHE,
                    label = res(R.string.immich_advanced_settings_clear_image_cache),
                    detail = res(R.string.settings_cache_clear_detail),
                    busy = i.cache.clearing,
                ),
            )
            // Always listed: it would vanish under the focus the moment the searches are cleared.
            add(
                Action(
                    id = RowId.CLEAR_SEARCHES,
                    label = res(R.string.immich_clear_all_recent_searches),
                    detail = if (i.recentSearches > 0) null else res(R.string.settings_searches_none),
                    enabled = i.recentSearches > 0,
                ),
            )
        }
    }

    // ---- About -----------------------------------------------------------------------------

    private fun about(i: SettingsInputs): List<SettingsRow> = listOf(
        Info(RowId.ABOUT_APP_VERSION, res(R.string.immich_server_info_box_app_version), plain(i.account.appVersion)),
        Note(RowId.ABOUT_UNOFFICIAL, res(R.string.login_unofficial)),
        Info(RowId.ABOUT_SERVER_VERSION, res(R.string.settings_server_version), serverVersion(i.capabilities)),
        Action(RowId.LICENSES, res(R.string.immich_licenses), res(R.string.settings_licenses_detail)),
    )
}
