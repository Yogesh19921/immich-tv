package app.immichtv.ui.settings

import androidx.lifecycle.viewModelScope
import app.immichtv.R
import app.immichtv.core.data.ServerCapabilities
import app.immichtv.di.AppSettings
import app.immichtv.slideshow.ScreensaverSourceType
import app.immichtv.slideshow.SlideshowSettings
import app.immichtv.slideshow.TransitionSpeed
import app.immichtv.ui.common.Load
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private val fixture = SettingsFixture()
    private val viewModels = mutableListOf<SettingsViewModel>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        viewModels.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }

    private fun viewModel(): SettingsViewModel = fixture.viewModel().also { viewModels += it }

    private fun SettingsViewModel.open(category: SettingsCategory) = onCategoryFocused(category)

    private val SettingsViewModel.rows get() = state.value.rows

    private inline fun <reified T : SettingsRow> SettingsViewModel.row(id: RowId): T = rows.first { it.id == id } as T

    private fun SettingsViewModel.isListed(id: RowId) = rows.any { it.id == id }

    // ---- Categories ------------------------------------------------------------------------

    @Test
    fun startsOnTheAccountCategory() {
        val vm = viewModel()

        assertEquals(SettingsCategory.ACCOUNT, vm.state.value.category)
        assertTrue(vm.isListed(RowId.SIGN_OUT))
        assertEquals(SettingsPanel.None, vm.state.value.panel)
    }

    @Test
    fun openingACategoryShowsItsRows() {
        val vm = viewModel()

        vm.open(SettingsCategory.PHOTOS)

        assertEquals(SettingsCategory.PHOTOS, vm.state.value.category)
        assertTrue(vm.isListed(RowId.GRID_COLUMNS))
        assertFalse(vm.isListed(RowId.SIGN_OUT))
    }

    @Test
    fun rowsFollowSettingsThatChangeElsewhere() {
        val vm = viewModel()
        vm.open(SettingsCategory.PHOTOS)

        fixture.appSettings.setGridColumns(6)
        fixture.appSettings.setFullQualityPhotos(true)
        fixture.capabilities.value = ServerCapabilities(version = "3.5.0")

        assertEquals(plain("6"), vm.row<SettingsRow.Stepper>(RowId.GRID_COLUMNS).value)
        assertTrue(vm.row<SettingsRow.Toggle>(RowId.FULL_QUALITY).checked)
        vm.open(SettingsCategory.ABOUT)
        assertEquals(plain("3.5.0"), vm.row<SettingsRow.Info>(RowId.ABOUT_SERVER_VERSION).value)
    }

    // ---- Photos ----------------------------------------------------------------------------

    @Test
    fun photoTogglesAreSavedInTheAppSettings() {
        val vm = viewModel()
        vm.open(SettingsCategory.PHOTOS)

        vm.activate(RowId.FULL_QUALITY)
        assertTrue(fixture.appSettings.fullQualityPhotos.value)
        vm.activate(RowId.FULL_QUALITY)
        assertFalse(fixture.appSettings.fullQualityPhotos.value)

        val before = fixture.appSettings.showPartnerPhotos.value
        vm.activate(RowId.SHOW_PARTNERS)
        assertEquals(!before, fixture.appSettings.showPartnerPhotos.value)
    }

    @Test
    fun theVideoCompatibilityModeIsOffUntilSwitchedOnAndFollowsTheSetting() {
        val vm = viewModel()
        vm.open(SettingsCategory.PHOTOS)
        assertFalse(vm.row<SettingsRow.Toggle>(RowId.COMPAT_VIDEO).checked)

        vm.activate(RowId.COMPAT_VIDEO)
        assertTrue(fixture.appSettings.compatVideo.value)
        assertTrue(vm.row<SettingsRow.Toggle>(RowId.COMPAT_VIDEO).checked)

        fixture.appSettings.setCompatVideo(false)
        assertFalse(vm.row<SettingsRow.Toggle>(RowId.COMPAT_VIDEO).checked)
    }

    @Test
    fun theColumnCountStepsWithinItsLimits() {
        val vm = viewModel()
        vm.open(SettingsCategory.PHOTOS)

        vm.adjust(RowId.GRID_COLUMNS, +1)
        assertEquals(AppSettings.DEFAULT_COLUMNS + 1, fixture.appSettings.gridColumns.value)

        repeat(20) { vm.adjust(RowId.GRID_COLUMNS, +1) }
        assertEquals(AppSettings.MAX_COLUMNS, fixture.appSettings.gridColumns.value)
        assertFalse(vm.row<SettingsRow.Stepper>(RowId.GRID_COLUMNS).canIncrease)

        repeat(20) { vm.adjust(RowId.GRID_COLUMNS, -1) }
        assertEquals(AppSettings.MIN_COLUMNS, fixture.appSettings.gridColumns.value)
    }

    @Test
    fun selectOnAStepperChangesNothing() {
        val vm = viewModel()
        vm.open(SettingsCategory.PHOTOS)

        vm.activate(RowId.GRID_COLUMNS)

        assertEquals(AppSettings.DEFAULT_COLUMNS, fixture.appSettings.gridColumns.value)
        assertEquals(SettingsPanel.None, vm.state.value.panel)
    }

    // ---- Slideshow -------------------------------------------------------------------------

    @Test
    fun everySlideshowSwitchIsSaved() {
        val vm = viewModel()
        vm.open(SettingsCategory.SLIDESHOW)
        val before = fixture.slideshow.slideshow.value

        vm.activate(RowId.SLIDESHOW_SHUFFLE)
        vm.activate(RowId.SLIDESHOW_VIDEOS)
        vm.activate(RowId.SLIDESHOW_OVERLAY)
        vm.activate(RowId.SLIDESHOW_LOW_MEMORY)

        val after = fixture.slideshow.slideshow.value
        assertEquals(!before.shuffle, after.shuffle)
        assertEquals(!before.includeVideos, after.includeVideos)
        assertEquals(!before.showOverlay, after.showOverlay)
        assertEquals(!before.lowMemory, after.lowMemory)
        assertEquals("what was not touched stays", before.intervalSeconds, after.intervalSeconds)
        assertEquals(before.transition, after.transition)
    }

    @Test
    fun soundAndZoomSwitchOnlyWhileTheyApply() {
        val vm = viewModel()
        vm.open(SettingsCategory.SLIDESHOW)
        fixture.slideshow.updateSlideshow { it.copy(includeVideos = false, playVideoSound = false, kenBurns = true, lowMemory = true) }

        vm.activate(RowId.SLIDESHOW_SOUND)
        vm.activate(RowId.SLIDESHOW_KEN_BURNS)
        assertFalse("sound is off while there are no videos", fixture.slideshow.slideshow.value.playVideoSound)
        assertTrue("zoom is left alone in low-memory mode", fixture.slideshow.slideshow.value.kenBurns)

        fixture.slideshow.updateSlideshow { it.copy(includeVideos = true, lowMemory = false) }
        vm.activate(RowId.SLIDESHOW_SOUND)
        vm.activate(RowId.SLIDESHOW_KEN_BURNS)
        assertTrue(fixture.slideshow.slideshow.value.playVideoSound)
        assertFalse(fixture.slideshow.slideshow.value.kenBurns)
    }

    @Test
    fun theIntervalStepsAlongTheLadderAndStaysInRange() {
        val vm = viewModel()
        vm.open(SettingsCategory.SLIDESHOW)

        vm.adjust(RowId.SLIDESHOW_INTERVAL, +1)
        assertEquals(9, fixture.slideshow.slideshow.value.intervalSeconds)

        repeat(60) { vm.adjust(RowId.SLIDESHOW_INTERVAL, +1) }
        assertEquals(SlideshowSettings.MAX_INTERVAL_SECONDS, fixture.slideshow.slideshow.value.intervalSeconds)
        assertFalse(vm.row<SettingsRow.Stepper>(RowId.SLIDESHOW_INTERVAL).canIncrease)

        repeat(60) { vm.adjust(RowId.SLIDESHOW_INTERVAL, -1) }
        assertEquals(SlideshowSettings.MIN_INTERVAL_SECONDS, fixture.slideshow.slideshow.value.intervalSeconds)
        assertFalse(vm.row<SettingsRow.Stepper>(RowId.SLIDESHOW_INTERVAL).canDecrease)
    }

    @Test
    fun theTransitionStepsThroughTheSpeedsAndTheListPicksOne() {
        val vm = viewModel()
        vm.open(SettingsCategory.SLIDESHOW)
        assertEquals(TransitionSpeed.NORMAL, fixture.slideshow.slideshow.value.transition)

        vm.adjust(RowId.SLIDESHOW_TRANSITION, +1)
        assertEquals(TransitionSpeed.SLOW, fixture.slideshow.slideshow.value.transition)
        vm.adjust(RowId.SLIDESHOW_TRANSITION, +1)
        assertEquals("no wrapping past the last speed", TransitionSpeed.SLOW, fixture.slideshow.slideshow.value.transition)

        vm.activate(RowId.SLIDESHOW_TRANSITION)
        assertEquals(SettingsPanel.Choices(RowId.SLIDESHOW_TRANSITION), vm.state.value.panel)
        vm.choose(RowId.SLIDESHOW_TRANSITION, TransitionSpeed.OFF.ordinal)
        assertEquals(TransitionSpeed.OFF, fixture.slideshow.slideshow.value.transition)
        assertEquals(SettingsPanel.None, vm.state.value.panel)
    }

    @Test
    fun theSlideshowAndTheScreensaverKeepTheirOwnSettings() {
        val vm = viewModel()
        val saverBefore = fixture.slideshow.screensaver.value.playback
        val appBefore = fixture.slideshow.slideshow.value

        vm.open(SettingsCategory.SLIDESHOW)
        vm.activate(RowId.SLIDESHOW_SHUFFLE)
        vm.adjust(RowId.SLIDESHOW_INTERVAL, +1)
        assertEquals("the screensaver is untouched", saverBefore, fixture.slideshow.screensaver.value.playback)

        vm.open(SettingsCategory.SCREENSAVER)
        vm.adjust(RowId.SAVER_INTERVAL, +1)
        vm.activate(RowId.SAVER_OVERLAY)
        assertEquals(IntervalSteps.step(saverBefore.intervalSeconds, +1), fixture.slideshow.screensaver.value.playback.intervalSeconds)
        assertEquals(!saverBefore.showOverlay, fixture.slideshow.screensaver.value.playback.showOverlay)
        assertEquals(IntervalSteps.step(appBefore.intervalSeconds, +1), fixture.slideshow.slideshow.value.intervalSeconds)
        assertEquals(appBefore.showOverlay, fixture.slideshow.slideshow.value.showOverlay)
    }

    // ---- Screensaver -----------------------------------------------------------------------

    @Test
    fun theScreensaverSourceCyclesAndKeepsTheChosenAlbum() {
        val vm = viewModel()
        vm.open(SettingsCategory.SCREENSAVER)
        fixture.slideshow.updateScreensaver { it.copy(albumId = "a", albumName = "Holiday") }

        vm.adjust(RowId.SAVER_SOURCE, +1)
        assertEquals(ScreensaverSourceType.FAVORITES, fixture.slideshow.screensaver.value.source)
        vm.adjust(RowId.SAVER_SOURCE, +1)
        assertEquals(ScreensaverSourceType.ALBUM, fixture.slideshow.screensaver.value.source)
        assertTrue(vm.isListed(RowId.SAVER_ALBUM))
        vm.adjust(RowId.SAVER_SOURCE, +1)
        vm.adjust(RowId.SAVER_SOURCE, +1)
        assertEquals(ScreensaverSourceType.ALL_PHOTOS, fixture.slideshow.screensaver.value.source)
        assertFalse(vm.isListed(RowId.SAVER_ALBUM))
        assertEquals("the album is remembered for later", "a", fixture.slideshow.screensaver.value.albumId)

        vm.choose(RowId.SAVER_SOURCE, ScreensaverSourceType.RANDOM.ordinal)
        assertEquals(ScreensaverSourceType.RANDOM, fixture.slideshow.screensaver.value.source)
    }

    @Test
    fun onlyPhotosFlipsWhetherVideosAreIncluded() {
        val vm = viewModel()
        vm.open(SettingsCategory.SCREENSAVER)
        assertTrue(fixture.slideshow.screensaver.value.onlyPhotos)

        vm.activate(RowId.SAVER_ONLY_PHOTOS)

        assertFalse(fixture.slideshow.screensaver.value.onlyPhotos)
        assertTrue(vm.isListed(RowId.SAVER_SOUND))
    }

    @Test
    fun theAlbumPanelLoadsAlbumsAlphabeticallyAndPickingOneSelectsIt() {
        val vm = viewModel()
        vm.open(SettingsCategory.SCREENSAVER)
        fixture.slideshow.updateScreensaver { it.copy(source = ScreensaverSourceType.ALBUM) }

        vm.activate(RowId.SAVER_ALBUM)

        assertEquals(SettingsPanel.Albums, vm.state.value.panel)
        val loaded = vm.albums.value as Load.Loaded
        assertEquals(listOf("autumn", "Beach", "Camping"), loaded.value.map { it.name })

        vm.pickAlbum(loaded.value[1])

        with(fixture.slideshow.screensaver.value) {
            assertEquals(ScreensaverSourceType.ALBUM, source)
            assertEquals("b", albumId)
            assertEquals("Beach", albumName)
        }
        assertEquals(SettingsPanel.None, vm.state.value.panel)
        assertEquals("b", vm.state.value.albumId)
    }

    @Test
    fun aFailedAlbumLoadCanBeRetriedAndALoadedListIsKept() {
        var failing = true
        fixture.albums = { if (failing) error("offline") else listOf(album("a", "Alps")) }
        val vm = viewModel()
        vm.open(SettingsCategory.SCREENSAVER)
        fixture.slideshow.updateScreensaver { it.copy(source = ScreensaverSourceType.ALBUM) }

        vm.activate(RowId.SAVER_ALBUM)
        assertEquals(Load.Failed, vm.albums.value)

        failing = false
        vm.reloadAlbums()
        assertEquals(listOf("Alps"), (vm.albums.value as Load.Loaded).value.map { it.name })

        vm.dismissPanel()
        vm.activate(RowId.SAVER_ALBUM)
        assertEquals("a loaded list is kept for the next time the panel opens", 2, fixture.albumLoads)
    }

    @Test
    fun selectingTheScreensaverReportsTheOutcomeAndRefreshesTheStatus() = runTest {
        fixture.device.status = FakeDevice.defaultStatus.copy(canSelfConfigure = true)
        val vm = viewModel()
        vm.open(SettingsCategory.SCREENSAVER)
        val messages = collectMessages(vm)

        vm.activate(RowId.SAVER_SELECT)

        assertEquals(1, fixture.device.selectCalls)
        assertEquals(res(R.string.screensaver_selected), vm.row<SettingsRow.Info>(RowId.SAVER_STATUS).value)
        assertEquals(listOf(res(R.string.settings_saver_selected_ok)), messages)

        fixture.device.selectResult = false
        fixture.device.status = fixture.device.status.copy(selected = false)
        vm.activate(RowId.SAVER_SELECT)
        assertEquals(res(R.string.settings_saver_select_failed), messages.last())
        assertEquals(res(R.string.screensaver_not_selected), vm.row<SettingsRow.Info>(RowId.SAVER_STATUS).value)
    }

    @Test
    fun theStatusIsReadAgainWhenTheScreenComesBack() {
        val vm = viewModel()
        vm.open(SettingsCategory.SCREENSAVER)
        assertEquals(res(R.string.screensaver_not_selected), vm.row<SettingsRow.Info>(RowId.SAVER_STATUS).value)

        fixture.device.status = fixture.device.status.copy(selected = true)
        vm.refreshSetup()

        assertEquals(res(R.string.screensaver_selected), vm.row<SettingsRow.Info>(RowId.SAVER_STATUS).value)
    }

    @Test
    fun aDeviceWithoutScreensaverSettingsGetsAMessage() = runTest {
        val vm = viewModel()
        vm.open(SettingsCategory.SCREENSAVER)
        val messages = collectMessages(vm)

        vm.activate(RowId.SAVER_SYSTEM_SETTINGS)
        assertEquals(1, fixture.device.systemSettingsCalls)
        assertTrue("the settings opened: nothing to say", messages.isEmpty())

        fixture.device.systemSettingsResult = false
        vm.activate(RowId.SAVER_SYSTEM_SETTINGS)
        assertEquals(listOf(res(R.string.settings_saver_no_system_settings)), messages)
    }

    @Test
    fun previewAsksTheHostToPlayTheScreensaver() = runTest {
        val vm = viewModel()
        vm.open(SettingsCategory.SCREENSAVER)

        vm.activate(RowId.SAVER_PREVIEW)

        assertEquals(SettingsEffect.PreviewScreensaver, vm.effects.first())
    }

    // ---- Account ---------------------------------------------------------------------------

    @Test
    fun signingOutAsksFirstAndThenHappensOnlyOnce() = runTest {
        val vm = viewModel()

        vm.activate(RowId.SIGN_OUT)
        assertEquals(SettingsPanel.ConfirmSignOut, vm.state.value.panel)
        assertNull("nothing happens before the confirmation", withTimeoutOrNull(1) { vm.effects.first() })

        vm.confirmSignOut()
        vm.confirmSignOut()

        assertTrue(vm.state.value.signingOut)
        assertEquals(SettingsEffect.SignOut, vm.effects.first())
        assertNull("a second press does not sign out again", withTimeoutOrNull(1) { vm.effects.first() })
    }

    @Test
    fun cancellingTheSignOutPanelClosesItWithoutSigningOut() = runTest {
        val vm = viewModel()
        vm.activate(RowId.SIGN_OUT)

        vm.dismissPanel()

        assertEquals(SettingsPanel.None, vm.state.value.panel)
        assertFalse(vm.state.value.signingOut)
        assertNull(withTimeoutOrNull(1) { vm.effects.first() })
    }

    @Test
    fun theLicensesOpenInAPanel() {
        val vm = viewModel()
        vm.open(SettingsCategory.ABOUT)

        vm.activate(RowId.LICENSES)

        assertEquals(SettingsPanel.Licenses, vm.state.value.panel)
        assertEquals(RowId.LICENSES, vm.state.value.panel.origin)
    }

    // ---- Storage ---------------------------------------------------------------------------

    @Test
    fun theCachesAreMeasuredWhenTheStorageCategoryOpens() {
        val vm = viewModel()
        vm.open(SettingsCategory.STORAGE)

        assertEquals(plain(ByteFormat.format(10_000)), vm.row<SettingsRow.Info>(RowId.CACHE_PHOTOS_DISK).value)
        assertEquals(plain(ByteFormat.format(5_000)), vm.row<SettingsRow.Info>(RowId.CACHE_SLIDESHOW).value)
    }

    @Test
    fun clearingTheCacheShowsProgressThenWhatWasFreed() = runTest {
        val vm = viewModel()
        vm.open(SettingsCategory.STORAGE)
        val messages = collectMessages(vm)
        val gate = CompletableDeferred<Unit>()
        fixture.caches.clearGate = gate

        vm.activate(RowId.CLEAR_CACHE)
        assertTrue(vm.row<SettingsRow.Action>(RowId.CLEAR_CACHE).busy)
        vm.activate(RowId.CLEAR_CACHE)
        assertEquals("a second press while clearing is ignored", 1, fixture.caches.clearCalls)

        gate.complete(Unit)

        assertFalse(vm.row<SettingsRow.Action>(RowId.CLEAR_CACHE).busy)
        assertEquals(plain(ByteFormat.format(0)), vm.row<SettingsRow.Info>(RowId.CACHE_PHOTOS_DISK).value)
        assertEquals(
            listOf(res(R.string.immich_advanced_settings_clear_image_cache_success, ByteFormat.format(17_000))),
            messages,
        )
    }

    @Test
    fun aFailedClearReportsTheErrorAndKeepsTheSizes() = runTest {
        fixture.caches.failClear = true
        val vm = viewModel()
        vm.open(SettingsCategory.STORAGE)
        val messages = collectMessages(vm)

        vm.activate(RowId.CLEAR_CACHE)

        assertEquals(listOf(res(R.string.immich_advanced_settings_clear_image_cache_error)), messages)
        assertFalse(vm.row<SettingsRow.Action>(RowId.CLEAR_CACHE).busy)
        assertEquals(plain(ByteFormat.format(10_000)), vm.row<SettingsRow.Info>(RowId.CACHE_PHOTOS_DISK).value)
    }

    @Test
    fun recentSearchesCanBeCleared() = runTest {
        fixture.appSettings.addRecentSearch("beach")
        val vm = viewModel()
        vm.open(SettingsCategory.STORAGE)
        val messages = collectMessages(vm)
        assertTrue(vm.row<SettingsRow.Action>(RowId.CLEAR_SEARCHES).enabled)

        vm.activate(RowId.CLEAR_SEARCHES)

        assertTrue(fixture.appSettings.recentSearches.value.isEmpty())
        assertTrue("the row stays, disabled, so the focus has somewhere to be", vm.isListed(RowId.CLEAR_SEARCHES))
        assertFalse(vm.row<SettingsRow.Action>(RowId.CLEAR_SEARCHES).enabled)
        assertEquals(listOf(res(R.string.settings_searches_cleared)), messages)

        vm.activate(RowId.CLEAR_SEARCHES)
        assertEquals("nothing to clear: no second message", 1, messages.size)
    }

    // ---- Focus memory ----------------------------------------------------------------------

    @Test
    fun focusReturnsToTheRowItLeftAndFallsBackToTheFirstOne() {
        val vm = viewModel()
        vm.open(SettingsCategory.SLIDESHOW)
        assertEquals("nothing focused before: the first row", RowId.SLIDESHOW_INTERVAL, vm.entryRow())

        vm.onRowFocused(RowId.SLIDESHOW_OVERLAY)
        assertTrue(vm.paneHadFocus)
        assertEquals(RowId.SLIDESHOW_OVERLAY, vm.entryRow())

        vm.open(SettingsCategory.PHOTOS)
        assertFalse("focus is on a category now", vm.paneHadFocus)
        assertEquals(RowId.GRID_COLUMNS, vm.entryRow())

        vm.open(SettingsCategory.SLIDESHOW)
        assertEquals("each category remembers its own row", RowId.SLIDESHOW_OVERLAY, vm.entryRow())
    }

    @Test
    fun aRememberedRowThatIsGoneIsNotUsed() {
        val vm = viewModel()
        vm.open(SettingsCategory.SCREENSAVER)
        fixture.slideshow.updateScreensaver { it.copy(source = ScreensaverSourceType.ALBUM) }
        vm.onRowFocused(RowId.SAVER_ALBUM)

        fixture.slideshow.updateScreensaver { it.copy(source = ScreensaverSourceType.RANDOM) }

        assertEquals("the first row it can stop on", RowId.SAVER_STATUS, vm.entryRow())
    }

    /** Collects what the view model says; the list fills as messages arrive. */
    private fun kotlinx.coroutines.test.TestScope.collectMessages(vm: SettingsViewModel): MutableList<SettingsText> {
        val collected = mutableListOf<SettingsText>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.messages.collect { collected += it } }
        return collected
    }
}
