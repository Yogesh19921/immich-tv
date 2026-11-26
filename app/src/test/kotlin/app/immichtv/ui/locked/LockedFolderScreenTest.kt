package app.immichtv.ui.locked

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.immichtv.core.media.MediaUrls
import app.immichtv.di.AssetSourceRegistry
import app.immichtv.ui.albums.assertFocusedText
import app.immichtv.ui.albums.leaveTouchMode
import app.immichtv.ui.albums.press
import app.immichtv.ui.albums.settle
import app.immichtv.ui.theme.ImmichTvTheme
import app.immichtv.ui.viewer.ViewerContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

/** The locked folder screen with the real view model and a fake server: what the user sees and which key does what. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class LockedFolderScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val registry = AssetSourceRegistry()
    private val source = FakeLockedSource(ViewerContext.LOCKED_KEY, total = 0)
    private var viewModel: LockedFolderViewModel? = null

    @After
    fun tearDown() {
        // Ends the watcher of an open folder, which would otherwise outlive the test.
        viewModel?.let { rule.runOnUiThread { it.lock() } }
    }

    private fun show(backend: FakeLockedBackend) {
        rule.leaveTouchMode()
        val model = LockedFolderViewModel(
            backend = backend,
            registry = registry,
            newSource = { source },
            detachedScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        )
        viewModel = model
        rule.setContent {
            ImmichTvTheme {
                LockedFolderScreen(
                    viewModel = model,
                    media = MediaUrls("http://localhost/api/"),
                    registry = registry,
                    columns = 6,
                    onOpenViewer = { _, _ -> },
                )
            }
        }
        rule.settle()
    }

    @Test
    fun aClosedFolderOpensOnThePinPadWithFocusOnTheFive() {
        show(FakeLockedBackend())

        rule.onNodeWithText("Locked Folder").assertExists()
        rule.onNodeWithText("Enter your PIN code").assertExists()
        rule.assertFocusedText("5")
    }

    @Test
    fun aWrongPinShowsTheErrorAndFocusStaysOnTheKeypad() {
        val backend = FakeLockedBackend(pin = "123456")
        show(backend)

        rule.press("center*6")

        assertEquals(listOf("555555"), backend.unlockAttempts)
        rule.onNodeWithText("Wrong PIN code").assertExists()
        rule.assertFocusedText("5")
    }

    @Test
    fun theRightPinOpensTheFolderAndLockClosesItAgain() {
        val backend = FakeLockedBackend(pin = "555555")
        show(backend)

        rule.press("center*6")

        rule.onNodeWithText("Enter your PIN code").assertDoesNotExist()
        rule.onNodeWithText("Photos and videos in the locked folder are hidden", substring = true).assertExists()
        // The empty folder has nothing to focus but the header buttons: a key press reaches them.
        rule.press("down")
        rule.assertFocusedText("Lock")

        rule.press("center")

        rule.onNodeWithText("Enter your PIN code").assertExists()
        rule.assertFocusedText("5")
        assertEquals(1, backend.locks)
    }

    @Test
    fun withoutAPinTheUserChoosesOneTwice() {
        val backend = FakeLockedBackend(hasPin = false)
        show(backend)
        rule.onNodeWithText("Set up a PIN code").assertExists()

        rule.press("center*6")
        rule.onNodeWithText("Confirm new PIN code").assertExists()
        rule.press("center*6")

        assertEquals(listOf("555555"), backend.pinsSetUp)
        rule.onNodeWithText("Photos and videos in the locked folder are hidden", substring = true).assertExists()
    }

    @Test
    fun aServerThatCannotBeReachedOffersToTryAgain() {
        val backend = FakeLockedBackend().apply { statusFailure = IOException("offline") }
        show(backend)
        rule.onNodeWithText("Could not load this. Check your connection.").assertExists()
        rule.assertFocusedText("Try again")

        backend.statusFailure = null
        rule.press("center")

        rule.onNodeWithText("Enter your PIN code").assertExists()
        rule.assertFocusedText("5")
    }
}
