package app.immichtv.ui.locked

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.immichtv.R
import app.immichtv.BuildConfig
import app.immichtv.core.data.AssetSource
import app.immichtv.core.data.TimelineFilter
import app.immichtv.core.media.MediaUrls
import app.immichtv.di.AssetSourceRegistry
import app.immichtv.di.SessionServices
import app.immichtv.ui.common.DetailScaffold
import app.immichtv.ui.common.HeaderAction
import app.immichtv.ui.common.countLabel
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.components.requestFocusWhenReady
import app.immichtv.ui.photos.AssetGridContent
import app.immichtv.ui.viewer.ViewerContext

/**
 * The locked folder of the signed-in session as a screen of its own. Its photo list is registered with [registry] under
 * [ViewerContext.LOCKED_KEY], so the viewer opened from the grid knows it shows the locked folder. The folder is closed
 * again when the screen is left for good (popped) or the activity stops, not while the viewer is on top of it.
 *
 * @param onOpenViewer opens the viewer on the list with the given key at the given position (as every grid does).
 * @param onSlideshow plays the open folder as a slideshow (the argument is the list's key); null hides the button.
 */
@Composable
fun LockedFolderHost(
    services: SessionServices,
    registry: AssetSourceRegistry,
    columns: Int,
    onOpenViewer: (sourceKey: String, index: Int) -> Unit,
    onSlideshow: ((String) -> Unit)? = null,
) {
    val viewModel: LockedFolderViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                LockedFolderViewModel(
                    backend = ActionsLockedFolderBackend(services.actions),
                    registry = registry,
                    newSource = { scope -> services.repository.timeline(ViewerContext.LOCKED_KEY, TimelineFilter.locked(), scope) },
                    canSetUpPin = BuildConfig.MANAGE_ENABLED,
                )
            }
        },
    )
    // The folder closes when the activity stops (screensaver, Home), also while the viewer is on top of this screen.
    val activity = LocalContext.current.findComponentActivity()
    LaunchedEffect(viewModel, activity) { activity?.let { viewModel.lockWhenStopped(it.lifecycle) } }
    LockedFolderScreen(viewModel, services.media, registry, columns, onOpenViewer, onSlideshow, services)
}

private fun Context.findComponentActivity(): ComponentActivity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is ComponentActivity) return context
        context = context.baseContext
    }
    return null
}

/** The locked folder: the PIN pad while it is closed, the photo grid once it is open. */
@Composable
fun LockedFolderScreen(
    viewModel: LockedFolderViewModel,
    media: MediaUrls,
    registry: AssetSourceRegistry,
    columns: Int,
    onOpenViewer: (sourceKey: String, index: Int) -> Unit,
    onSlideshow: ((String) -> Unit)? = null,
    services: SessionServices? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The server's session window may have run out while the viewer or another app was in front.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.recheck() }

    when (val current = state) {
        is LockedFolderState.Unlocked -> OpenFolder(
            source = current.source,
            media = media,
            registry = registry,
            columns = columns,
            services = services,
            onOpenViewer = onOpenViewer,
            onSlideshow = onSlideshow,
            onRetry = viewModel::retry,
            onLock = viewModel::lock,
        )
        else -> DetailScaffold(title = stringResource(R.string.immich_locked_folder)) {
            when (current) {
                LockedFolderState.Loading -> LoadingState(Modifier.fillMaxSize())
                LockedFolderState.Failed -> RetryMessage(onRetry = viewModel::load)
                LockedFolderState.NoPin -> MessageState(stringResource(R.string.view_only_locked_no_pin), Modifier.fillMaxSize())
                is LockedFolderState.Pad -> PinPadFor(current, viewModel)
                is LockedFolderState.Unlocked -> Unit
            }
        }
    }
}

@Composable
private fun OpenFolder(
    source: AssetSource,
    media: MediaUrls,
    registry: AssetSourceRegistry,
    columns: Int,
    services: SessionServices?,
    onOpenViewer: (sourceKey: String, index: Int) -> Unit,
    onSlideshow: ((String) -> Unit)?,
    onRetry: () -> Unit,
    onLock: () -> Unit,
) {
    val snapshot by source.snapshot.collectAsStateWithLifecycle()
    DetailScaffold(
        title = stringResource(R.string.immich_locked_folder),
        subtitle = if (snapshot.total > 0) countLabel(R.plurals.immich_items_count, snapshot.total, snapshot.hasMore) else null,
        actions = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (onSlideshow != null && snapshot.total > 0) {
                    HeaderAction(AppIcons.Slideshow, stringResource(R.string.immich_slideshow), onClick = { onSlideshow(source.key) })
                }
                HeaderAction(AppIcons.Lock, stringResource(R.string.library_lock), onClick = onLock)
            }
        },
    ) {
        AssetGridContent(
            source = source,
            media = media,
            registry = registry,
            columns = columns,
            onOpenViewer = onOpenViewer,
            onRetry = onRetry,
            emptyText = stringResource(R.string.immich_no_locked_photos_message),
            services = services,
        )
    }
}

@Composable
private fun PinPadFor(pad: LockedFolderState.Pad, viewModel: LockedFolderViewModel) {
    val title = when (pad.mode) {
        PadMode.UNLOCK -> R.string.immich_enter_your_pin_code
        PadMode.CREATE -> R.string.library_locked_setup_title
        PadMode.CONFIRM -> R.string.library_locked_confirm_title
    }
    val subtitle = when (pad.mode) {
        PadMode.UNLOCK -> R.string.immich_enter_your_pin_code_subtitle
        PadMode.CREATE -> R.string.library_locked_setup_subtitle
        PadMode.CONFIRM -> R.string.library_locked_confirm_subtitle
    }
    val error = when (pad.error) {
        null -> null
        PadError.WRONG_PIN -> R.string.immich_wrong_pin_code
        PadError.MISMATCH -> R.string.library_locked_mismatch
        PadError.SETUP_FAILED -> R.string.library_locked_setup_failed
        PadError.CONNECTION -> R.string.immich_errors_unable_to_connect
    }
    PinPad(
        title = stringResource(title),
        subtitle = stringResource(subtitle),
        length = pad.entry.length,
        error = error?.let { stringResource(it) },
        busy = pad.busy,
        // A new PIN has exactly six digits; an existing one may be shorter.
        canConfirm = if (pad.mode == PadMode.UNLOCK) pad.entry.canSubmit else pad.entry.isFull,
        onDigit = viewModel::onDigit,
        onBackspace = viewModel::onBackspace,
        onConfirm = viewModel::onConfirm,
    )
}

/** The error message with its retry button, which takes focus right away. */
@Composable
private fun RetryMessage(onRetry: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocusWhenReady() }
    MessageState(
        message = stringResource(R.string.error_loading),
        modifier = Modifier.fillMaxSize().focusRequester(focus).focusGroup(),
        actionLabel = stringResource(R.string.retry),
        onAction = onRetry,
    )
}
