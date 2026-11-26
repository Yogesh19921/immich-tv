package app.immichtv.nav

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type

/**
 * Makes the remote's Back key always "go back", in one press.
 *
 * Compose treats a Back key that no handler consumed as "move focus out to the parent focus target" and swallows
 * it (`Key.Back` maps to `FocusDirection.Exit`). The activity never sees such a key, so wherever the focused element
 * has a focusable ancestor (the viewer's side panels, for example) the first press would only move focus and only a
 * second press would go back.
 *
 * This runs after every screen's own key handling (it is a bubbling `onKeyEvent` at the root), so a screen that
 * consumes Back itself still wins. A Back that gets this far is handed straight to the activity's back dispatcher,
 * which closes the topmost `BackHandler`, pops the destination, or leaves the app. Like the platform, it acts when
 * the key is released.
 */
@Composable
fun Modifier.backKeyGoesBack(): Modifier {
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher ?: return this
    return onKeyEvent { event ->
        if (event.key != Key.Back) return@onKeyEvent false
        if (event.type == KeyEventType.KeyUp) dispatcher.onBackPressed()
        true
    }
}
