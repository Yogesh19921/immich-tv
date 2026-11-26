package app.immichtv.ui.settings

import app.immichtv.R
import app.immichtv.core.data.ServerCapabilities
import app.immichtv.di.AppSettings
import app.immichtv.slideshow.ScreensaverSettings
import app.immichtv.slideshow.ScreensaverSetup
import app.immichtv.slideshow.ScreensaverSourceType
import app.immichtv.slideshow.SlideshowSettings
import app.immichtv.slideshow.TransitionSpeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsRowsTest {

    private fun inputs(
        setup: ScreensaverStatus = FakeDevice.defaultStatus,
        capabilities: ServerCapabilities = ServerCapabilities(version = "3.4.2", smartSearch = true, map = true),
        gridColumns: Int = AppSettings.DEFAULT_COLUMNS,
        slideshow: SlideshowSettings = SlideshowSettings(),
        screensaver: ScreensaverSettings = ScreensaverSettings(),
        cache: CacheState = CacheState(),
        recentSearches: Int = 0,
        account: AccountInfo = testAccount,
    ) = SettingsInputs(
        account = account,
        setup = setup,
        capabilities = capabilities,
        gridColumns = gridColumns,
        slideshow = slideshow,
        screensaver = screensaver,
        cache = cache,
        recentSearches = recentSearches,
    )

    private fun rows(category: SettingsCategory, inputs: SettingsInputs = inputs()) = SettingsRows.build(category, inputs)

    private inline fun <reified T : SettingsRow> List<SettingsRow>.row(id: RowId): T = first { it.id == id } as T

    private fun List<SettingsRow>.ids() = map { it.id }

    // ---- Structure -------------------------------------------------------------------------

    @Test
    fun everyRowHasAUniqueIdAndEveryCategoryHasSomethingToFocus() {
        val variants = listOf(
            inputs(),
            inputs(setup = FakeDevice.defaultStatus.copy(selected = true, canSelfConfigure = true, fireOs = true), recentSearches = 3),
            inputs(
                screensaver = ScreensaverSettings(source = ScreensaverSourceType.ALBUM, albumId = "a", albumName = "Holiday").withOnlyPhotos(false),
                slideshow = SlideshowSettings(lowMemory = true, includeVideos = false),
                cache = CacheState(CacheUsage(1, 2, 3), clearing = true),
                capabilities = ServerCapabilities(),
            ),
            inputs(screensaver = ScreensaverSettings(source = ScreensaverSourceType.FAVORITES), account = testAccount.copy(userName = "")),
        )
        for (variant in variants) {
            val all = SettingsCategory.entries.flatMap { rows(it, variant) }
            assertEquals("row ids are keys of the lazy list and of the focus memory", all.size, all.ids().toSet().size)
            for (category in SettingsCategory.entries) {
                assertTrue("$category needs a row focus can land on", rows(category, variant).any { it.focusable })
            }
        }
    }

    @Test
    fun everyPlaybackFieldOfBothProfilesHasARowId() {
        for (profile in PlaybackProfile.entries) {
            for (field in PlaybackField.entries) {
                val id = RowId.playback(profile, field)
                assertEquals(profile, id.profile)
                assertEquals(field, id.field)
            }
        }
    }

    // ---- Account ---------------------------------------------------------------------------

    @Test
    fun accountShowsWhoIsSignedInWhereAndWhatTheServerOffers() {
        val rows = rows(SettingsCategory.ACCOUNT)

        assertEquals(
            listOf(RowId.ACCOUNT_NAME, RowId.ACCOUNT_EMAIL, RowId.ACCOUNT_SERVER, RowId.ACCOUNT_SERVER_VERSION, RowId.ACCOUNT_FEATURES, RowId.SIGN_OUT),
            rows.ids(),
        )
        assertEquals(plain("Jane Doe"), rows.row<SettingsRow.Info>(RowId.ACCOUNT_NAME).value)
        assertEquals(plain("http://192.168.1.5:2283"), rows.row<SettingsRow.Info>(RowId.ACCOUNT_SERVER).value)
        assertEquals(plain("3.4.2"), rows.row<SettingsRow.Info>(RowId.ACCOUNT_SERVER_VERSION).value)
        assertEquals(
            "only the features the server has switched on",
            SettingsText.Join(listOf(res(R.string.settings_feature_smart_search), res(R.string.immich_map), res(R.string.immich_trash))),
            rows.row<SettingsRow.Info>(RowId.ACCOUNT_FEATURES).value,
        )
        assertTrue(rows.row<SettingsRow.Action>(RowId.SIGN_OUT).destructive)
    }

    @Test
    fun accountCopesWithAMissingNameAnUnknownVersionAndNoFeatures() {
        val rows = rows(
            SettingsCategory.ACCOUNT,
            inputs(account = testAccount.copy(userName = " "), capabilities = ServerCapabilities(trash = false)),
        )

        assertFalse(RowId.ACCOUNT_NAME in rows.ids())
        assertEquals(res(R.string.immich_unknown), rows.row<SettingsRow.Info>(RowId.ACCOUNT_SERVER_VERSION).value)
        assertEquals(res(R.string.immich_none), rows.row<SettingsRow.Info>(RowId.ACCOUNT_FEATURES).value)
    }

    // ---- Photos ----------------------------------------------------------------------------

    @Test
    fun theColumnStepperKnowsItsLimits() {
        fun stepper(columns: Int) = rows(SettingsCategory.PHOTOS, inputs(gridColumns = columns)).row<SettingsRow.Stepper>(RowId.GRID_COLUMNS)

        assertEquals(plain("8"), stepper(8).value)
        assertTrue(stepper(8).canDecrease && stepper(8).canIncrease)
        assertFalse(stepper(AppSettings.MIN_COLUMNS).canDecrease)
        assertFalse(stepper(AppSettings.MAX_COLUMNS).canIncrease)
        assertEquals("a stored value outside the range is shown clamped", plain(AppSettings.MAX_COLUMNS.toString()), stepper(99).value)
    }

    @Test
    fun theVideoCompatibilityToggleShowsTheStoredValue() {
        fun toggle(on: Boolean) = rows(SettingsCategory.PHOTOS, inputs().copy(compatVideo = on)).row<SettingsRow.Toggle>(RowId.COMPAT_VIDEO)

        assertFalse(toggle(false).checked)
        assertTrue(toggle(true).checked)
    }

    // ---- Slideshow -------------------------------------------------------------------------

    @Test
    fun theSlideshowHasARowForEveryFieldAndShowsItsValue() {
        val settings = SlideshowSettings(
            intervalSeconds = 45,
            shuffle = true,
            includeVideos = true,
            playVideoSound = true,
            kenBurns = true,
            showOverlay = false,
            transition = TransitionSpeed.SLOW,
            lowMemory = false,
        )
        val rows = rows(SettingsCategory.SLIDESHOW, inputs(slideshow = settings))

        assertEquals(
            PlaybackField.entries.toSet(),
            rows.mapNotNull { it.id.field }.toSet(),
        )
        assertTrue(rows.all { it.id.profile == PlaybackProfile.SLIDESHOW })
        assertEquals(IntervalSteps.format(45), rows.row<SettingsRow.Stepper>(RowId.SLIDESHOW_INTERVAL).value)
        assertTrue(rows.row<SettingsRow.Toggle>(RowId.SLIDESHOW_SHUFFLE).checked)
        assertTrue(rows.row<SettingsRow.Toggle>(RowId.SLIDESHOW_VIDEOS).checked)
        assertTrue(rows.row<SettingsRow.Toggle>(RowId.SLIDESHOW_SOUND).checked)
        assertTrue(rows.row<SettingsRow.Toggle>(RowId.SLIDESHOW_KEN_BURNS).checked)
        assertFalse(rows.row<SettingsRow.Toggle>(RowId.SLIDESHOW_OVERLAY).checked)
        assertFalse(rows.row<SettingsRow.Toggle>(RowId.SLIDESHOW_LOW_MEMORY).checked)
        val transition = rows.row<SettingsRow.Choice>(RowId.SLIDESHOW_TRANSITION)
        assertEquals(TransitionSpeed.SLOW.ordinal, transition.selected)
        assertEquals(TransitionSpeed.entries.size, transition.options.size)
        assertEquals(res(R.string.settings_transition_slow), transition.value)
    }

    @Test
    fun soundNeedsVideosAndZoomNeedsEnoughMemory() {
        val rows = rows(
            SettingsCategory.SLIDESHOW,
            inputs(slideshow = SlideshowSettings(includeVideos = false, playVideoSound = true, kenBurns = true, lowMemory = true)),
        )

        val sound = rows.row<SettingsRow.Toggle>(RowId.SLIDESHOW_SOUND)
        assertFalse("no videos, no sound", sound.enabled || sound.checked)
        assertEquals(res(R.string.settings_sound_needs_videos), sound.detail)

        val zoom = rows.row<SettingsRow.Toggle>(RowId.SLIDESHOW_KEN_BURNS)
        assertFalse("the player draws no zoom in low-memory mode", zoom.enabled || zoom.checked)
        assertEquals(res(R.string.settings_ken_burns_low_memory), zoom.detail)
    }

    // ---- Screensaver -----------------------------------------------------------------------

    private fun saver(settings: ScreensaverSettings, setup: ScreensaverStatus = FakeDevice.defaultStatus) =
        rows(SettingsCategory.SCREENSAVER, inputs(screensaver = settings, setup = setup))

    @Test
    fun theAlbumRowAndTheShuffleRowAppearOnlyWhereTheyMatterTheSource() {
        val random = saver(ScreensaverSettings(source = ScreensaverSourceType.RANDOM)).ids()
        assertFalse(RowId.SAVER_ALBUM in random)
        assertFalse("random photos are in random order already", RowId.SAVER_SHUFFLE in random)

        val favorites = saver(ScreensaverSettings(source = ScreensaverSourceType.FAVORITES)).ids()
        assertFalse(RowId.SAVER_ALBUM in favorites)
        assertTrue(RowId.SAVER_SHUFFLE in favorites)

        val timeline = saver(ScreensaverSettings(source = ScreensaverSourceType.ALL_PHOTOS)).ids()
        assertFalse(RowId.SAVER_ALBUM in timeline)
        assertTrue(RowId.SAVER_SHUFFLE in timeline)

        val album = saver(ScreensaverSettings(source = ScreensaverSourceType.ALBUM, albumId = "a", albumName = "Holiday")).ids()
        assertTrue(RowId.SAVER_ALBUM in album && RowId.SAVER_SHUFFLE in album)
    }

    @Test
    fun theSourceChoiceListsEverySourceInOrder() {
        val choice = saver(ScreensaverSettings(source = ScreensaverSourceType.FAVORITES)).row<SettingsRow.Choice>(RowId.SAVER_SOURCE)

        assertEquals(ScreensaverSourceType.entries.map(SettingsRows::sourceLabel), choice.options)
        assertEquals(ScreensaverSourceType.FAVORITES.ordinal, choice.selected)
    }

    @Test
    fun theAlbumRowShowsTheChosenAlbumOrAsksForOne() {
        fun album(settings: ScreensaverSettings) = saver(settings.copy(source = ScreensaverSourceType.ALBUM)).row<SettingsRow.Action>(RowId.SAVER_ALBUM)

        val chosen = album(ScreensaverSettings(albumId = "a", albumName = "Holiday"))
        assertEquals(plain("Holiday"), chosen.value)
        assertNull(chosen.detail)

        val none = album(ScreensaverSettings())
        assertEquals(res(R.string.settings_saver_album_none), none.value)
        assertEquals("says what is shown meanwhile", res(R.string.settings_saver_album_detail), none.detail)

        assertEquals(res(R.string.immich_unnamed_album), album(ScreensaverSettings(albumId = "a", albumName = " ")).value)
    }

    @Test
    fun onlyPhotosIsTheOppositeOfIncludingVideosAndSoundComesWithVideos() {
        val photosOnly = saver(ScreensaverSettings())
        assertTrue(photosOnly.row<SettingsRow.Toggle>(RowId.SAVER_ONLY_PHOTOS).checked)
        assertFalse(RowId.SAVER_SOUND in photosOnly.ids())

        val withVideos = saver(ScreensaverSettings().withOnlyPhotos(false))
        assertFalse(withVideos.row<SettingsRow.Toggle>(RowId.SAVER_ONLY_PHOTOS).checked)
        assertTrue(RowId.SAVER_SOUND in withVideos.ids())
    }

    @Test
    fun theScreensaverRowsUseTheScreensaverSettingsNotTheSlideshowOnes() {
        val rows = rows(
            SettingsCategory.SCREENSAVER,
            inputs(
                slideshow = SlideshowSettings(intervalSeconds = 120),
                screensaver = ScreensaverSettings(playback = SlideshowSettings(intervalSeconds = 20, showOverlay = false)),
            ),
        )

        assertEquals(IntervalSteps.format(20), rows.row<SettingsRow.Stepper>(RowId.SAVER_INTERVAL).value)
        assertFalse(rows.row<SettingsRow.Toggle>(RowId.SAVER_OVERLAY).checked)
        assertTrue(rows.mapNotNull { it.id.profile }.all { it == PlaybackProfile.SCREENSAVER })
    }

    @Test
    fun theStatusSaysWhetherImmichTvIsTheScreensaver() {
        assertEquals(
            res(R.string.screensaver_not_selected),
            saver(ScreensaverSettings()).row<SettingsRow.Info>(RowId.SAVER_STATUS).value,
        )
        assertEquals(
            res(R.string.screensaver_selected),
            saver(ScreensaverSettings(), FakeDevice.defaultStatus.copy(selected = true)).row<SettingsRow.Info>(RowId.SAVER_STATUS).value,
        )
    }

    @Test
    fun theSelectButtonNeedsThePermissionAndStaysOnceSelected() {
        assertFalse(RowId.SAVER_SELECT in saver(ScreensaverSettings()).ids())

        val allowed = FakeDevice.defaultStatus.copy(canSelfConfigure = true)
        assertTrue(RowId.SAVER_SELECT in saver(ScreensaverSettings(), allowed).ids())
        assertTrue("a row that vanished under the focus would strand it", RowId.SAVER_SELECT in saver(ScreensaverSettings(), allowed.copy(selected = true)).ids())
    }

    @Test
    fun theAdbStepsShowTheExactCommandsOfThisBuild() {
        val rows = saver(ScreensaverSettings(), FakeDevice.defaultStatus.copy(packageName = "app.immichtv.debug"))
        val commands = ScreensaverSetup.adbCommands("app.immichtv.debug")

        assertEquals(SettingsRows.ADB_CONNECT_COMMAND, rows.row<SettingsRow.Note>(RowId.SAVER_ADB_CONNECT).command)
        assertEquals(commands.selectScreensaver, rows.row<SettingsRow.Note>(RowId.SAVER_ADB_SELECT).command)
        assertEquals("the permission is offered while the app does not have it", commands.grantWriteSecureSettings, rows.row<SettingsRow.Note>(RowId.SAVER_ADB_GRANT).command)
        assertTrue(commands.selectScreensaver.endsWith("app.immichtv.debug/app.immichtv.slideshow.ImmichDreamService"))
    }

    @Test
    fun theAmbientExperienceStepIsForFireOsOnlyAndStepsAreNumberedInOrder() {
        val other = saver(ScreensaverSettings())
        assertFalse(RowId.SAVER_ADB_AMBIENT in other.ids())
        assertEquals(listOf<Any>(1), other.row<SettingsRow.Note>(RowId.SAVER_ADB_CONNECT).text.args())
        assertEquals(listOf<Any>(2), other.row<SettingsRow.Note>(RowId.SAVER_ADB_SELECT).text.args())

        val fire = saver(ScreensaverSettings(), FakeDevice.defaultStatus.copy(fireOs = true))
        val ambient = fire.row<SettingsRow.Note>(RowId.SAVER_ADB_AMBIENT)
        assertEquals(ScreensaverSetup.adbCommands("app.immichtv").disableFireOsAmbient, ambient.command)
        assertEquals(listOf<Any>(2), ambient.text.args())
        assertEquals(listOf<Any>(3), fire.row<SettingsRow.Note>(RowId.SAVER_ADB_SELECT).text.args())
        assertTrue(
            "the ambient step comes before the select step",
            fire.ids().indexOf(RowId.SAVER_ADB_AMBIENT) < fire.ids().indexOf(RowId.SAVER_ADB_SELECT),
        )
    }

    @Test
    fun theGrantStepGoesAwayOnceTheAppMaySelectItself() {
        val rows = saver(ScreensaverSettings(), FakeDevice.defaultStatus.copy(canSelfConfigure = true))

        assertFalse(RowId.SAVER_ADB_GRANT in rows.ids())
    }

    private fun SettingsText.args(): List<Any> = (this as SettingsText.Res).args

    // ---- Storage ---------------------------------------------------------------------------

    @Test
    fun storageShowsPlaceholdersUntilTheCachesAreMeasured() {
        val rows = rows(SettingsCategory.STORAGE)

        assertEquals(res(R.string.settings_cache_measuring), rows.row<SettingsRow.Info>(RowId.CACHE_PHOTOS_DISK).value)
        assertFalse(rows.row<SettingsRow.Action>(RowId.CLEAR_CACHE).busy)
    }

    @Test
    fun storageShowsTheMeasuredSizesAndBusyWhileClearing() {
        val usage = CacheUsage(photoDiskBytes = 98_700_000, photoMemoryBytes = 12_000_000, slideshowDiskBytes = 1_500)
        val rows = rows(SettingsCategory.STORAGE, inputs(cache = CacheState(usage, clearing = true)))

        assertEquals(plain(ByteFormat.format(98_700_000)), rows.row<SettingsRow.Info>(RowId.CACHE_PHOTOS_DISK).value)
        assertEquals(plain(ByteFormat.format(12_000_000)), rows.row<SettingsRow.Info>(RowId.CACHE_PHOTOS_MEMORY).value)
        assertEquals(plain(ByteFormat.format(1_500)), rows.row<SettingsRow.Info>(RowId.CACHE_SLIDESHOW).value)
        assertTrue(rows.row<SettingsRow.Action>(RowId.CLEAR_CACHE).busy)
    }

    @Test
    fun clearingSearchesIsOfferedOnlyWhenThereAreSome() {
        assertFalse(rows(SettingsCategory.STORAGE, inputs(recentSearches = 0)).row<SettingsRow.Action>(RowId.CLEAR_SEARCHES).enabled)
        assertTrue(rows(SettingsCategory.STORAGE, inputs(recentSearches = 2)).row<SettingsRow.Action>(RowId.CLEAR_SEARCHES).enabled)
    }

    // ---- About -----------------------------------------------------------------------------

    @Test
    fun aboutShowsTheVersionsAndOffersTheLicenses() {
        val rows = rows(SettingsCategory.ABOUT)

        assertEquals(plain("0.1.0"), rows.row<SettingsRow.Info>(RowId.ABOUT_APP_VERSION).value)
        assertEquals(plain("3.4.2"), rows.row<SettingsRow.Info>(RowId.ABOUT_SERVER_VERSION).value)
        assertEquals(res(R.string.login_unofficial), rows.row<SettingsRow.Note>(RowId.ABOUT_UNOFFICIAL).text)
        assertEquals(res(R.string.immich_licenses), rows.row<SettingsRow.Action>(RowId.LICENSES).label)
    }
}
