package app.immichtv.ui.albums

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import app.immichtv.ui.theme.ImmichTvTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class ActivityPanelFocusTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val gateway = FakeGateway().apply {
        activity += listOf(
            comment("c1", ALEX, "first comment", name = "Alex"),
            comment("c2", ME, "my own comment", name = "Me"),
            comment("c3", SAM, "third comment", name = "Sam"),
            like("l1", ALEX, name = "Alex"),
        )
    }

    private fun show(assetId: String? = null) {
        rule.leaveTouchMode()
        val model = ActivityModel(TestScope(UnconfinedTestDispatcher()), gateway, "alb", assetId)
        rule.setContent { ImmichTvTheme { ActivityPanel("Comments", model, media = null) } }
        rule.settle()
    }

    private fun assertFocusedComment(text: String) {
        // Own comments are one clickable node that merges its texts; the others are a focusable row around them.
        rule.onNode((hasText(text) or hasAnyDescendant(hasText(text))) and isFocused())
            .assertExists("the comment \"$text\" is not focused\n${rule.dump()}")
    }

    private fun type(text: String) {
        rule.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        rule.settle()
    }

    @Test
    fun opensOnTheLikeRowAndLikingTogglesInPlace() {
        show()
        rule.assertFocusedText("Like")
        rule.onNodeWithText("Liked by Alex").assertExists()

        rule.press("center")

        rule.assertFocusedText("Liked")
        rule.onNodeWithText("Liked by You, Alex").assertExists()
        assertTrue(gateway.calls.contains("setLike(alb|null|true)"))

        rule.press("center")

        rule.assertFocusedText("Like")
        assertTrue(gateway.calls.contains("setLike(alb|null|false)"))
    }

    @Test
    fun downWalksThroughTheCommentsToTheFieldAndSendAndFocusStaysInside() {
        show()

        rule.press("down")
        assertFocusedComment("first comment")
        rule.press("down")
        assertFocusedComment("my own comment")
        rule.press("down")
        assertFocusedComment("third comment")

        rule.press("down")
        rule.onNode(hasSetTextAction()).assertIsFocused()
        rule.press("down")
        rule.assertFocusedText("Send")
        rule.press("down left right")
        rule.assertFocusedText("Send")

        rule.press("up*5 up left right")
        rule.assertFocusedText("Like")
    }

    @Test
    fun ownCommentsAskBeforeTheyAreDeletedAndCancelReturnsToThem() {
        show()
        rule.press("down*2 center")
        rule.onNodeWithText("Delete this comment? This cannot be undone.").assertExists()
        rule.assertFocusedText("Cancel")

        rule.press("center")

        rule.onNodeWithText("Delete this comment? This cannot be undone.").assertDoesNotExist()
        assertFocusedComment("my own comment")
        assertTrue(gateway.calls.none { it.startsWith("deleteActivity") })
    }

    @Test
    fun confirmingDeletesTheCommentAndFocusReturnsToTheLikeRow() {
        show()

        rule.press("down*2 center down center")

        assertTrue(gateway.calls.contains("deleteActivity(c2)"))
        rule.onNodeWithText("my own comment").assertDoesNotExist()
        rule.assertFocusedText("Like")
    }

    @Test
    fun otherPeoplesCommentsCanBeReadButNotDeleted() {
        show()

        rule.press("down center")

        assertFocusedComment("first comment")
        rule.onNodeWithText("Delete this comment? This cannot be undone.").assertDoesNotExist()
    }

    @Test
    fun aCommentTypedIntoTheFieldIsSentWithSend() {
        show()
        type("Great trip!")

        rule.press("down*5 center")

        assertTrue(gateway.calls.contains("addComment(alb|null|Great trip!)"))
        rule.onNodeWithText("Great trip!").assertExists()
    }

    @Test
    fun sendingFromTheKeyboardPostsClearsTheFieldAndMovesFocusToSend() {
        show()
        type("From the keyboard")
        rule.press("down*4")
        rule.onNode(hasSetTextAction()).assertIsFocused()

        rule.onNode(hasSetTextAction()).performImeAction()
        rule.settle()

        assertTrue(gateway.calls.contains("addComment(alb|null|From the keyboard)"))
        rule.onNode(hasSetTextAction()).assertTextEquals("")
        rule.assertFocusedText("Send")
    }

    @Test
    fun anEmptyThreadSaysSo() {
        gateway.activity.clear()
        show()

        rule.onNodeWithText("No comments yet.").assertExists()
        rule.assertFocusedText("Like")
        rule.press("down")
        rule.onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test
    fun aRefusedLikeShowsAMessage() {
        gateway.failing += "setLike"
        show()

        rule.press("center")

        rule.onNodeWithText("Your like could not be saved.").assertExists()
        rule.assertFocusedText("Like")
    }

    @Test
    fun aFailedLoadOffersARetry() {
        gateway.failing += "activities"
        show()
        rule.onNodeWithText("Try again").assertExists()

        gateway.failing.clear()
        rule.press("down center")

        rule.onNodeWithText("first comment").assertExists()
        assertEquals(2, gateway.calls.count { it.startsWith("activities") })
    }
}
