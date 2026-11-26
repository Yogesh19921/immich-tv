package app.immichtv.ui.albums

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.rules.ActivityScenarioRule

typealias UiRule = AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>

/**
 * Android opens a window in touch mode, where views cannot take focus; a TV is never in touch mode, and the focus
 * requests of the screens would all fail. Call this before `setContent`.
 */
fun UiRule.leaveTouchMode() {
    runOnUiThread {
        val viewRoot = activity.window.decorView.parent
        val ensureTouchMode = viewRoot.javaClass.getDeclaredMethod("ensureTouchMode", Boolean::class.javaPrimitiveType)
        ensureTouchMode.isAccessible = true
        ensureTouchMode.invoke(viewRoot, false)
    }
}

/** Lets compositions, effects and the animations and focus retries of a screen run their course. */
fun UiRule.settle() {
    waitForIdle()
    mainClock.advanceTimeBy(1_500)
    waitForIdle()
}

private val remoteKeys = mapOf(
    "up" to Key.DirectionUp,
    "down" to Key.DirectionDown,
    "left" to Key.DirectionLeft,
    "right" to Key.DirectionRight,
    "center" to Key.DirectionCenter,
)

/** Presses remote keys one after the other, given as words: `"up right*3 center"` (`*n` repeats a key). */
@OptIn(ExperimentalTestApi::class)
fun UiRule.press(script: String) {
    for (step in script.trim().split(Regex("\\s+"))) {
        val name = step.substringBefore('*')
        val key = remoteKeys[name] ?: error("unknown key $name")
        repeat(step.substringAfter('*', "1").toInt()) {
            onRoot().performKeyInput { pressKey(key) }
            settle()
        }
    }
}

/** The Back key, as the activity's back dispatcher sees it. */
fun UiRule.back() {
    runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
    settle()
}

/** A readable dump of what is on screen and where focus is, for debugging a failing test. */
fun UiRule.dump(): String {
    fun render(node: SemanticsNode, depth: Int, out: StringBuilder) {
        val config = node.config
        val text = config.getOrNull(SemanticsProperties.Text)?.joinToString("|") { it.text }
        val description = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("|")
        val focused = config.getOrNull(SemanticsProperties.Focused)
        if (text != null || description != null || focused != null) {
            out.append("  ".repeat(depth)).append("text=").append(text).append(" desc=").append(description)
                .append(" focused=").append(focused).append(" at=").append(node.boundsInRoot).append('\n')
        }
        node.children.forEach { render(it, depth + 1, out) }
    }
    val out = StringBuilder()
    render(onRoot().fetchSemanticsNode(), 0, out)
    return out.toString()
}

/** Some node that shows [text] has focus (the node is the focusable row or button, which merges its texts). */
fun UiRule.assertFocusedText(text: String) {
    onNode(hasText(text) and isFocused()).assertExists("no focused node shows \"$text\"\n${dump()}")
}

fun UiRule.assertFocusedDescription(description: String) {
    onNode(hasContentDescription(description) and isFocused()).assertExists("no focused node is described as \"$description\"\n${dump()}")
}
