package app.immichtv.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.immichtv.ui.theme.Dimens
import kotlinx.coroutines.delay

/**
 * Remembers which item of a list held focus so a screen can put focus back there when it returns
 * (after a viewer or detail screen closes) and can claim focus for the first item when it opens.
 * The key survives navigation because [rememberFocusMemory] stores it with the back stack entry.
 *
 * Attach [track] to every focusable item, then call [requestInitialFocus] once the items exist.
 */
@Stable
class FocusMemory(private val restoreKey: String?) {
    /** Key of the item that most recently held focus; this is what gets saved. */
    var currentKey: String? = restoreKey
        private set

    private val restore = FocusRequester()
    private val first = FocusRequester()
    private var requested = false

    /** Modifier for the item identified by [key]; [isFirst] marks the fallback target. */
    fun track(key: String, isFirst: Boolean = false): Modifier {
        var modifier: Modifier = Modifier
        if (key == restoreKey) modifier = modifier.focusRequester(restore)
        if (isFirst) modifier = modifier.focusRequester(first)
        return modifier.onFocusChanged { if (it.hasFocus) currentKey = key }
    }

    /**
     * Focuses the remembered item, or the first one when nothing was remembered or the remembered
     * item is gone. Items of lazy containers are composed a frame or two after this is called, so it
     * retries briefly. Only the first call per instance does anything.
     */
    suspend fun requestInitialFocus() {
        if (requested) return
        requested = true
        repeat(MAX_ATTEMPTS) { attempt ->
            val tryRestored = restoreKey != null && attempt < RESTORE_ATTEMPTS
            if (tryRestored && focus(restore)) return
            if (!tryRestored && focus(first)) return
            delay(RETRY_DELAY_MS)
        }
    }

    private fun focus(requester: FocusRequester): Boolean = runCatching { requester.requestFocus() }.getOrDefault(false)

    private companion object {
        const val RESTORE_ATTEMPTS = 6
        const val MAX_ATTEMPTS = 14
        const val RETRY_DELAY_MS = 50L
    }
}

private val FocusMemorySaver = Saver<FocusMemory, String>(
    save = { it.currentKey ?: "" },
    restore = { FocusMemory(it.ifEmpty { null }) },
)

/** A [FocusMemory] that is restored when the current navigation destination is shown again. */
@Composable
fun rememberFocusMemory(): FocusMemory = rememberSaveable(saver = FocusMemorySaver) { FocusMemory(null) }

/**
 * Requests focus once the target of this requester is composed; lazy containers and freshly shown
 * panels attach it a frame or two late, so this retries briefly. Returns false if it never worked.
 */
suspend fun FocusRequester.requestFocusWhenReady(attempts: Int = 14, delayMs: Long = 50): Boolean {
    repeat(attempts) {
        if (runCatching { requestFocus() }.getOrDefault(false)) return true
        delay(delayMs)
    }
    return false
}

/** A [FocusRequester] that takes focus as soon as the composable it is attached to is shown. */
@Composable
fun rememberInitialFocus(): FocusRequester {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { requester.requestFocusWhenReady() }
    return requester
}

/**
 * A scrollable grid of focusable cards with initial-focus and focus-restore behaviour. Each card
 * receives the modifier it must apply to its focusable root ([itemContent] gets `(item, focus)`).
 */
@Composable
fun <T> FocusGrid(
    items: List<T>,
    keyOf: (T) -> String,
    columns: Int,
    modifier: Modifier = Modifier,
    spacing: Dp = 10.dp,
    verticalSpacing: Dp = spacing,
    contentPadding: PaddingValues = PaddingValues(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 12.dp),
    itemContent: @Composable (item: T, focus: Modifier) -> Unit,
) {
    val memory = rememberFocusMemory()
    val state = rememberLazyGridState()
    LaunchedEffect(Unit) { memory.requestInitialFocus() }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = state,
        modifier = modifier,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
    ) {
        itemsIndexed(items, key = { _, item -> keyOf(item) }) { index, item ->
            itemContent(item, memory.track(keyOf(item), isFirst = index == 0))
        }
    }
}
