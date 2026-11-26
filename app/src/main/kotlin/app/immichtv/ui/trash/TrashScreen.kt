package app.immichtv.ui.trash

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.AssetSource
import app.immichtv.di.AssetSourceRegistry
import app.immichtv.di.SessionServices
import app.immichtv.ui.common.DetailScaffold
import app.immichtv.ui.common.HeaderAction
import app.immichtv.ui.common.countLabel
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.ConfirmPanel
import app.immichtv.ui.components.PanelOverlay
import app.immichtv.ui.components.requestFocusWhenReady
import app.immichtv.ui.photos.AssetGridContent
import app.immichtv.ui.sharing.StatusToastHost
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors

/**
 * Creates the [TrashViewModel] of a signed-in session.
 *
 * @param onTrashChanged reloads the list of trashed items after it was restored or emptied (for example the refresh
 *   function of the trash grid's source).
 */
@Composable
fun rememberTrashViewModel(services: SessionServices, onTrashChanged: () -> Unit): TrashViewModel = viewModel(
    factory = viewModelFactory {
        initializer {
            TrashViewModel(
                backend = ServicesTrashBackend(services.repository, services.actions),
                onTrashChanged = onTrashChanged,
                onRestored = {
                    // Restored photos are back in the timeline, the favorites and their albums.
                    services.refreshTimeline()
                    services.notifyChanged(SessionServices.DataKind.FAVORITES)
                    services.notifyChanged(SessionServices.DataKind.ALBUMS)
                },
            )
        }
    },
)

/**
 * The Trash screen: its photo grid with "Restore all" and "Empty trash" in the header, the retention note under it and the
 * confirmation panels. [source] is the grid of trashed photos (the screen's own source view model owns it); [onRetry]
 * reloads it, and is also what runs after the trash was restored or emptied.
 */
@Composable
fun TrashHost(
    services: SessionServices,
    source: AssetSource,
    registry: AssetSourceRegistry,
    columns: Int,
    onOpenViewer: (sourceKey: String, index: Int) -> Unit,
    onRetry: () -> Unit,
) {
    val viewModel = rememberTrashViewModel(services, onTrashChanged = onRetry)
    val snapshot by source.snapshot.collectAsStateWithLifecycle()
    Box(modifier = Modifier.fillMaxSize()) {
        DetailScaffold(
            title = stringResource(R.string.immich_trash),
            subtitle = if (snapshot.total > 0) countLabel(R.plurals.immich_items_count, snapshot.total, snapshot.hasMore) else null,
            actions = if (snapshot.total > 0) {
                { TrashHeaderActions(viewModel) }
            } else {
                null
            },
        ) {
            TrashInfoLine(viewModel)
            AssetGridContent(
                source = source,
                media = services.media,
                registry = registry,
                columns = columns,
                onOpenViewer = onOpenViewer,
                onRetry = onRetry,
                emptyText = stringResource(R.string.immich_trash_no_results_message),
                services = services,
            )
        }
        TrashActionsPanel(viewModel)
        StatusToastHost(viewModel.messages)
    }
}

/**
 * "Restore all" and "Empty trash" for the header of the Trash screen (`DetailScaffold(actions = ...)`). Select asks the
 * [viewModel] for a confirmation, which [TrashActionsPanel] shows; focus returns to the button when the panel closes.
 */
@Composable
fun TrashHeaderActions(viewModel: TrashViewModel, modifier: Modifier = Modifier) {
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    val restoreFocus = remember { FocusRequester() }
    val emptyFocus = remember { FocusRequester() }
    var lastAsked by remember { mutableStateOf<TrashRequest?>(null) }
    LaunchedEffect(pending) {
        val asked = pending
        if (asked != null) {
            lastAsked = asked
        } else {
            when (lastAsked) {
                TrashRequest.RESTORE_ALL -> restoreFocus.requestFocusWhenReady()
                TrashRequest.EMPTY -> emptyFocus.requestFocusWhenReady()
                null -> Unit
            }
        }
    }
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HeaderAction(
            icon = AppIcons.Restore,
            label = stringResource(R.string.library_trash_restore_all),
            onClick = { viewModel.ask(TrashRequest.RESTORE_ALL) },
            modifier = Modifier.focusRequester(restoreFocus),
        )
        HeaderAction(
            icon = AppIcons.Delete,
            label = stringResource(R.string.immich_empty_trash),
            onClick = { viewModel.ask(TrashRequest.EMPTY) },
            modifier = Modifier.focusRequester(emptyFocus),
        )
    }
}

/** "Trashed items will be permanently deleted after N days", once the server has told N; place it under the header. */
@Composable
fun TrashInfoLine(viewModel: TrashViewModel, modifier: Modifier = Modifier) {
    val days by viewModel.trashDays.collectAsStateWithLifecycle()
    val shown = days?.takeIf { it > 0 } ?: return
    Text(
        text = stringResource(R.string.immich_trash_page_info, shown.toString()),
        fontSize = 13.sp,
        color = ImmichColors.TextSecondary,
        maxLines = 1,
        modifier = modifier.padding(start = Dimens.ScreenPaddingHorizontal, top = 2.dp),
    )
}

/**
 * The confirmation that slides in for what [TrashHeaderActions] asked for. Put it last in the `Box` that fills the
 * screen, above the content.
 */
@Composable
fun TrashActionsPanel(viewModel: TrashViewModel) {
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    // The panel slides out with the content it had: keep the last request that was pending.
    var shown by remember { mutableStateOf(pending) }
    if (pending != null) shown = pending
    PanelOverlay(visible = pending != null, onDismiss = viewModel::dismiss) {
        when (shown) {
            TrashRequest.RESTORE_ALL -> ConfirmPanel(
                title = stringResource(R.string.library_trash_restore_all),
                message = stringResource(R.string.library_trash_restore_message),
                confirmLabel = stringResource(R.string.library_trash_restore_all),
                onConfirm = viewModel::confirm,
                onCancel = viewModel::dismiss,
                confirmIcon = AppIcons.Restore,
                destructive = false,
            )
            TrashRequest.EMPTY -> ConfirmPanel(
                title = stringResource(R.string.immich_empty_trash),
                message = stringResource(R.string.immich_empty_trash_confirmation),
                confirmLabel = stringResource(R.string.immich_empty_trash),
                onConfirm = viewModel::confirm,
                onCancel = viewModel::dismiss,
            )
            null -> Unit
        }
    }
}
