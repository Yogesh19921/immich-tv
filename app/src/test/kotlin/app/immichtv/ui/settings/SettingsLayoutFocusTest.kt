package app.immichtv.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import app.immichtv.R
import app.immichtv.di.AppSettings
import app.immichtv.slideshow.ScreensaverSourceType
import app.immichtv.slideshow.TransitionSpeed
import app.immichtv.ui.theme.ImmichTvTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Presses D-pad keys on the whole settings screen (on the JVM, with Robolectric) and checks where focus goes: into the
 * pane and back, panels that trap it and give it back, steppers and choices, and no focus lost when a panel closes.
 * This is the part of the screen that cannot be seen in a unit test of the view model.
 *
 * LEGACY graphics on SDK 34: with native graphics (and SDK 35 and later) the Android view never takes focus, so Compose
 * cannot take the initial focus either. Nothing is drawn in this mode; the screen is only driven and inspected through
 * its semantics.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@OptIn(ExperimentalTestApi::class)
class SettingsLayoutFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val fixture = SettingsFixture()
    private var shown by mutableStateOf(true)

    private fun setUp(): SettingsViewModel {
        val vm = fixture.viewModel()
        rule.setContent { ImmichTvTheme { if (shown) SettingsLayout(vm) } }
        rule.waitForIdle()
        return vm
    }

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    private fun pressTimes(key: Key, times: Int) = repeat(times) { press(key) }

    private fun settle() {
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    private fun texts(node: SemanticsNode): List<String> =
        (node.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()) + node.children.flatMap { texts(it) }

    private fun focusedTexts(): List<String> = texts(rule.onNode(isFocused()).fetchSemanticsNode())

    private fun focusedCount() = rule.onAllNodes(isFocused()).fetchSemanticsNodes().size

    private fun string(id: Int, vararg args: Any) = rule.activity.getString(id, *args)

    private fun assertFocusOn(text: String) = assertTrue("focus is on ${focusedTexts()}, wanted $text", focusedTexts().contains(text))

    private fun openCategory(index: Int) = pressTimes(Key.DirectionDown, index)

    // ---- Categories and the pane -----------------------------------------------------------

    @Test
    fun opensWithFocusOnTheFirstCategory() {
        setUp()

        rule.onNodeWithText(string(R.string.settings_category_account)).assertIsFocused()
    }

    @Test
    fun rightEntersThePaneAndLeftReturnsToTheCategory() {
        setUp()

        press(Key.DirectionRight)
        assertFocusOn("Jane Doe")

        press(Key.DirectionLeft)
        rule.onNodeWithText(string(R.string.settings_category_account)).assertIsFocused()
    }

    @Test
    fun selectOnACategoryEntersThePaneToo() {
        setUp()
        openCategory(1)

        press(Key.DirectionCenter)

        assertFocusOn(string(R.string.settings_grid_columns))
    }

    @Test
    fun movingDownTheCategoriesShowsEachOnesRows() {
        setUp()

        press(Key.DirectionDown)
        rule.onNodeWithText(string(R.string.settings_category_photos)).assertIsFocused()
        rule.onNodeWithText(string(R.string.settings_grid_columns)).assertExists()

        press(Key.DirectionDown)
        rule.onNodeWithText(string(R.string.immich_slideshow)).assertIsFocused()
        rule.onNodeWithText(string(R.string.settings_interval)).assertExists()
    }

    @Test
    fun upAtTheFirstCategoryAndDownAtTheLastStayPut() {
        setUp()

        press(Key.DirectionUp)
        rule.onNodeWithText(string(R.string.settings_category_account)).assertIsFocused()
        pressTimes(Key.DirectionDown, 10)
        rule.onNodeWithText(string(R.string.settings_about)).assertIsFocused()
    }

    @Test
    fun theFirstAndLastRowOfThePaneKeepTheFocus() {
        setUp()
        press(Key.DirectionRight)
        press(Key.DirectionUp)
        assertFocusOn("Jane Doe")

        pressTimes(Key.DirectionDown, 12)
        assertFocusOn(string(R.string.immich_sign_out))
        press(Key.DirectionRight)
        assertFocusOn(string(R.string.immich_sign_out))
    }

    @Test
    fun theLastFocusedRowIsRememberedWhenReturningToThePane() {
        setUp()
        press(Key.DirectionRight)
        pressTimes(Key.DirectionDown, 2)
        assertFocusOn("http://192.168.1.5:2283")

        press(Key.DirectionLeft)
        press(Key.DirectionDown) // another category and back
        press(Key.DirectionUp)
        press(Key.DirectionRight)

        assertFocusOn("http://192.168.1.5:2283")
    }

    // ---- Rows ------------------------------------------------------------------------------

    @Test
    fun selectFlipsAToggleAndKeepsTheFocus() {
        setUp()
        openCategory(1)
        press(Key.DirectionRight)
        press(Key.DirectionDown)
        assertFocusOn(string(R.string.immich_display_original_photos))

        press(Key.DirectionCenter)

        assertTrue(fixture.appSettings.fullQualityPhotos.value)
        assertFocusOn(string(R.string.immich_display_original_photos))
    }

    @Test
    fun theStepperChangesWithLeftAndRightAndLeavesAtItsLowEnd() {
        val vm = setUp()
        openCategory(1)
        press(Key.DirectionRight)
        assertFocusOn(string(R.string.settings_grid_columns))

        press(Key.DirectionRight)
        assertEquals(9, fixture.appSettings.gridColumns.value)
        pressTimes(Key.DirectionLeft, 2)
        assertEquals(7, fixture.appSettings.gridColumns.value)
        pressTimes(Key.DirectionLeft, 2)
        assertEquals(5, fixture.appSettings.gridColumns.value)
        assertFocusOn(string(R.string.settings_grid_columns))

        press(Key.DirectionLeft)
        rule.onNodeWithText(string(R.string.settings_category_photos)).assertIsFocused()
        assertFalse(vm.paneHadFocus)
    }

    @Test
    fun holdingLeftRunsDownTheStepperButDoesNotLeaveThePane() {
        val vm = setUp()
        openCategory(1)
        press(Key.DirectionRight)
        assertFocusOn(string(R.string.settings_grid_columns))

        // The test clock repeats a held key like the remote does: the first event is fresh, the rest are repeats.
        rule.onRoot().performKeyInput {
            keyDown(Key.DirectionLeft)
            advanceEventTime(3_000)
            keyUp(Key.DirectionLeft)
        }
        rule.waitForIdle()

        assertEquals(AppSettings.MIN_COLUMNS, fixture.appSettings.gridColumns.value)
        assertFocusOn(string(R.string.settings_grid_columns))
        assertTrue(vm.paneHadFocus)
    }

    @Test
    fun aChoiceStepsWithLeftAndRightAndLeavesFromItsFirstOption() {
        setUp()
        openCategory(2)
        press(Key.DirectionRight)
        pressTimes(Key.DirectionDown, 6)
        assertFocusOn(string(R.string.settings_transition))

        press(Key.DirectionRight)
        assertEquals(TransitionSpeed.SLOW, fixture.slideshow.slideshow.value.transition)
        pressTimes(Key.DirectionLeft, 3)
        assertEquals(TransitionSpeed.OFF, fixture.slideshow.slideshow.value.transition)
        assertFocusOn(string(R.string.settings_transition))

        press(Key.DirectionLeft)
        rule.onNodeWithText(string(R.string.immich_slideshow)).assertIsFocused()
    }

    @Test
    fun aChoiceOpensItsListAndPickingClosesIt() {
        val vm = setUp()
        openCategory(2)
        press(Key.DirectionRight)
        pressTimes(Key.DirectionDown, 6)
        assertFocusOn(string(R.string.settings_transition))

        press(Key.DirectionCenter)
        assertEquals(SettingsPanel.Choices(RowId.SLIDESHOW_TRANSITION), vm.state.value.panel)
        assertFocusOn(string(R.string.settings_transition_normal))

        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        settle()

        assertEquals(TransitionSpeed.SLOW, fixture.slideshow.slideshow.value.transition)
        assertEquals(SettingsPanel.None, vm.state.value.panel)
        assertFocusOn(string(R.string.settings_transition))
    }

    @Test
    fun aDisabledToggleDoesNothing() {
        setUp()
        openCategory(2)
        press(Key.DirectionRight)
        pressTimes(Key.DirectionDown, 3) // interval, shuffle, videos, sound
        fixture.slideshow.updateSlideshow { it.copy(includeVideos = false, playVideoSound = false) }
        rule.waitForIdle()
        assertFocusOn(string(R.string.settings_video_sound))

        press(Key.DirectionCenter)

        assertFalse(fixture.slideshow.slideshow.value.playVideoSound)
        assertFocusOn(string(R.string.settings_video_sound))
    }

    // ---- Panels ----------------------------------------------------------------------------

    @Test
    fun theSignOutPanelTrapsFocusAndBackClosesIt() {
        val vm = setUp()
        press(Key.DirectionRight)
        pressTimes(Key.DirectionDown, 5)
        assertFocusOn(string(R.string.immich_sign_out))

        press(Key.DirectionCenter)
        assertEquals(SettingsPanel.ConfirmSignOut, vm.state.value.panel)
        assertFocusOn(string(R.string.immich_cancel))

        press(Key.DirectionLeft)
        press(Key.DirectionUp)
        press(Key.DirectionRight)
        assertFocusOn(string(R.string.immich_cancel))

        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        settle()

        assertEquals(SettingsPanel.None, vm.state.value.panel)
        assertFocusOn(string(R.string.immich_sign_out))
    }

    @Test
    fun withoutAPanelNothingInTheScreenHandlesBack() {
        setUp()
        press(Key.DirectionRight)

        assertFalse("Back must fall through to the navigation, which leaves the screen", rule.activity.onBackPressedDispatcher.hasEnabledCallbacks())
    }

    @Test
    fun theAlbumPanelFocusesTheCurrentAlbumAndPickingOneReturnsToTheRow() {
        val vm = setUp()
        fixture.slideshow.updateScreensaver { it.copy(source = ScreensaverSourceType.ALBUM, albumId = "c", albumName = "Camping") }
        openCategory(3)
        press(Key.DirectionRight)
        pressTimes(Key.DirectionDown, 2) // status, preview, system settings
        assertFocusOn(string(R.string.settings_saver_system))
        pressTimes(Key.DirectionDown, 2) // the source, then the album
        assertFocusOn(string(R.string.immich_album))

        press(Key.DirectionCenter)
        settle()
        assertEquals(SettingsPanel.Albums, vm.state.value.panel)
        assertTrue("the current album is focused", focusedTexts().any { it.startsWith("Camping") })

        press(Key.DirectionUp)
        assertTrue(focusedTexts().toString(), focusedTexts().any { it == "Beach" })
        press(Key.DirectionCenter)
        settle()

        assertEquals("b", fixture.slideshow.screensaver.value.albumId)
        assertEquals(SettingsPanel.None, vm.state.value.panel)
        assertFocusOn(string(R.string.immich_album))
    }

    @Test
    fun theAlbumPanelHoldsTheFocusWhileLoadingAndThenFocusesAnAlbum() {
        val vm = setUp()
        val gate = CompletableDeferred<Unit>()
        fixture.albums = {
            gate.await()
            listOf(album("a", "Alps"), album("b", "Beach"))
        }
        fixture.slideshow.updateScreensaver { it.copy(source = ScreensaverSourceType.ALBUM) }
        openCategory(3)
        press(Key.DirectionRight)
        pressTimes(Key.DirectionDown, 4)
        press(Key.DirectionCenter)
        settle()
        assertEquals(SettingsPanel.Albums, vm.state.value.panel)
        assertEquals("the focus waits in the panel", 1, focusedCount())

        pressTimes(Key.DirectionLeft, 2)
        press(Key.DirectionUp)
        assertEquals("and cannot leave it", 1, focusedCount())

        gate.complete(Unit)
        settle()
        assertTrue(focusedTexts().toString(), focusedTexts().contains("Alps"))
    }

    @Test
    fun aFailedAlbumLoadFocusesRetryAndRetryLoadsAgain() {
        val vm = setUp()
        var online = false
        fixture.albums = { if (online) listOf(album("a", "Alps")) else error("offline") }
        fixture.slideshow.updateScreensaver { it.copy(source = ScreensaverSourceType.ALBUM) }
        openCategory(3)
        press(Key.DirectionRight)
        pressTimes(Key.DirectionDown, 4)
        press(Key.DirectionCenter)
        settle()
        assertFocusOn(string(R.string.immich_retry))

        online = true
        press(Key.DirectionCenter)
        settle()

        assertTrue(vm.albums.value.toString(), vm.albums.value is app.immichtv.ui.common.Load.Loaded)
        assertTrue(focusedTexts().toString(), focusedTexts().contains("Alps"))
    }

    @Test
    fun clearingTheCacheShowsAMessageThatGoesAway() {
        setUp()
        openCategory(4)
        press(Key.DirectionRight)
        pressTimes(Key.DirectionDown, 3)
        assertFocusOn(string(R.string.immich_advanced_settings_clear_image_cache))

        press(Key.DirectionCenter)
        settle()

        val message = string(R.string.immich_advanced_settings_clear_image_cache_success, ByteFormat.format(17_000))
        rule.onNodeWithText(message).assertExists()
        assertFocusOn(string(R.string.immich_advanced_settings_clear_image_cache))

        rule.mainClock.advanceTimeBy(5_000)
        rule.waitForIdle()
        rule.onNodeWithText(message).assertDoesNotExist()
    }

    @Test
    fun theLicensesPanelOpensAndScrolls() {
        val vm = setUp()
        openCategory(5)
        press(Key.DirectionRight)
        pressTimes(Key.DirectionDown, 3)
        press(Key.DirectionCenter)
        // The notice is read from the resources on an IO thread, which the test clock does not drive.
        rule.waitUntil(timeoutMillis = 10_000) { focusedCount() == 1 && focusedTexts().isNotEmpty() }
        assertEquals(SettingsPanel.Licenses, vm.state.value.panel)
        assertTrue(focusedTexts().toString(), focusedTexts().any { it.contains("community project") })

        press(Key.DirectionDown)
        assertTrue(focusedTexts().toString(), focusedTexts().any { it.contains("AGPL") })

        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
        assertEquals(SettingsPanel.None, vm.state.value.panel)
        assertFocusOn(string(R.string.immich_licenses))
    }

    // ---- Focus never gets lost -------------------------------------------------------------

    @Test
    fun comingBackToTheScreenRestoresTheFocusedRow() {
        setUp()
        openCategory(2)
        press(Key.DirectionRight)
        pressTimes(Key.DirectionDown, 2)
        assertFocusOn(string(R.string.immich_videos))

        shown = false // the preview takes over
        rule.waitForIdle()
        shown = true
        settle()

        assertFocusOn(string(R.string.immich_videos))
    }

    @Test
    fun comingBackFromACategoryRestoresTheCategoryFocus() {
        setUp()
        openCategory(2)

        shown = false
        rule.waitForIdle()
        shown = true
        settle()

        rule.onNodeWithText(string(R.string.immich_slideshow)).assertIsFocused()
    }

    @Test
    fun aRowThatDisappearsUnderTheFocusLeavesItOnTheOpenCategory() {
        val vm = setUp()
        openCategory(3)
        press(Key.DirectionRight)
        pressTimes(Key.DirectionDown, vm.rows.filter { it.focusable }.map { it.id }.indexOf(RowId.SAVER_ADB_GRANT))
        assertTrue(focusedTexts().toString(), focusedTexts().any { it.startsWith("adb shell pm grant") })

        fixture.device.status = fixture.device.status.copy(canSelfConfigure = true)
        vm.refreshSetup()
        settle()

        assertFalse(RowId.SAVER_ADB_GRANT in vm.rows.map { it.id })
        // The system re-focuses the screen when the focused node goes away: it must not land on another category.
        assertEquals(SettingsCategory.SCREENSAVER, vm.state.value.category)
        assertEquals(listOf(string(R.string.screensaver_title)), focusedTexts())
    }

    private val SettingsViewModel.rows get() = state.value.rows
}
