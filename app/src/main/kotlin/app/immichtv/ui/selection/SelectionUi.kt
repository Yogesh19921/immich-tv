package app.immichtv.ui.selection

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.TagItem
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.components.ActionListPanel
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.ConfirmPanel
import app.immichtv.ui.components.PanelAction
import app.immichtv.ui.components.PanelOverlay
import app.immichtv.ui.components.ToastPill
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors
import app.immichtv.ui.viewer.AlbumPickerPanel
import app.immichtv.ui.viewer.NewAlbumPanel
import app.immichtv.ui.viewer.NewTagPanel
import app.immichtv.ui.viewer.TagsPanel
import app.immichtv.ui.viewer.UiText
import app.immichtv.ui.viewer.resolve
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

private const val TOAST_MS = 2_600L

/**
 * Everything selection mode puts on top of a photo grid: the "N selected" bar, the actions panel with its pickers and
 * confirmations, and the result toast. Put it last in a `Box` that fills the grid area. [onPanelClosed] is called
 * when a panel went away so the grid can take focus back.
 */
@Composable
fun SelectionHost(
    viewModel: SelectionViewModel,
    media: MediaUrls,
    onPanelClosed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val panel by viewModel.panel.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val selection = viewModel.selection
    var toast by remember { mutableStateOf<UiText?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.messages.collectLatest {
            toast = it
            delay(TOAST_MS)
            toast = null
        }
    }
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(panel) {
        val open = panel != SelectionPanel.None
        if (wasOpen && !open) onPanelClosed()
        wasOpen = open
    }

    Box(modifier = modifier) {
        if (selection.active && panel == SelectionPanel.None) {
            SelectionBar(count = selection.count, modifier = Modifier.align(Alignment.BottomCenter))
        }

        PanelOverlay(
            visible = panel != SelectionPanel.None,
            onDismiss = {
                when (panel) {
                    SelectionPanel.NewAlbum -> viewModel.showPanel(SelectionPanel.AlbumPicker)
                    SelectionPanel.NewTag -> viewModel.showPanel(SelectionPanel.Tags)
                    else -> viewModel.closePanel()
                }
            },
        ) {
            PanelContent(viewModel, panel, albums, tags, media)
        }

        toast?.let { ToastPill(it.resolve(), Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp)) }
    }
}

@Composable
private fun PanelContent(
    viewModel: SelectionViewModel,
    panel: SelectionPanel,
    albums: app.immichtv.ui.common.Load<List<app.immichtv.core.data.AlbumItem>>,
    tags: app.immichtv.ui.common.Load<List<TagItem>>,
    media: MediaUrls,
) {
    when (panel) {
        SelectionPanel.None -> Unit
        SelectionPanel.Actions -> {
            val items = viewModel.selection.items()
            ActionListPanel(
                title = pluralStringResource(R.plurals.immich_selected_count, items.size, items.size),
                actions = bulkActionsFor(viewModel.context, items).map { action ->
                    PanelAction(action.icon(), action.label(), destructive = action.isDestructive()) { viewModel.perform(action) }
                },
            )
        }
        SelectionPanel.AlbumPicker -> AlbumPickerPanel(
            state = albums,
            media = media,
            onPick = viewModel::addToAlbum,
            onNewAlbum = { viewModel.showPanel(SelectionPanel.NewAlbum) },
            onRetry = viewModel::loadAlbums,
        )
        SelectionPanel.NewAlbum -> NewAlbumPanel(
            onCreate = viewModel::addToNewAlbum,
            onCancel = { viewModel.showPanel(SelectionPanel.AlbumPicker) },
        )
        SelectionPanel.Tags -> TagsPanel(
            allTags = tags,
            photoTags = emptyList(),
            onToggle = { tag, _ -> viewModel.tag(tag) },
            onNewTag = { viewModel.showPanel(SelectionPanel.NewTag) },
            onRetry = viewModel::loadTags,
        )
        SelectionPanel.NewTag -> NewTagPanel(
            onCreate = viewModel::addToNewTag,
            onCancel = { viewModel.showPanel(SelectionPanel.Tags) },
        )
        is SelectionPanel.Confirm -> {
            val permanent = panel.action == BulkAction.DELETE_PERMANENTLY || !viewModel.trashEnabled
            val label = if (panel.action == BulkAction.DELETE_PERMANENTLY) {
                stringResource(R.string.immich_delete_permanently)
            } else {
                stringResource(R.string.immich_delete)
            }
            ConfirmPanel(
                title = label,
                message = stringResource(if (permanent) R.string.selection_confirm_delete_permanent else R.string.selection_confirm_trash),
                confirmLabel = label,
                onConfirm = { viewModel.confirm(panel.action) },
                onCancel = viewModel::closePanel,
            )
        }
    }
}

/** The bar at the bottom while photos are picked: how many, and which keys do what. */
@Composable
private fun SelectionBar(count: Int, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))),
    ) {
        Row(
            modifier = Modifier.align(Alignment.BottomStart).padding(start = Dimens.ScreenPaddingHorizontal, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                pluralStringResource(R.plurals.immich_selected_count, count, count),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = ImmichColors.Primary,
            )
            Text(stringResource(R.string.selection_hint), fontSize = 14.sp, color = ImmichColors.TextSecondary)
        }
    }
}

private fun BulkAction.icon() = when (this) {
    BulkAction.FAVORITE, BulkAction.UNFAVORITE -> AppIcons.Favorite
    BulkAction.ADD_TO_ALBUM -> AppIcons.PhotoLibrary
    BulkAction.REMOVE_FROM_ALBUM -> AppIcons.Close
    BulkAction.ADD_TAG -> AppIcons.Label
    BulkAction.STACK -> AppIcons.Layers
    BulkAction.ARCHIVE, BulkAction.UNARCHIVE -> AppIcons.Archive
    BulkAction.MOVE_TO_LOCKED, BulkAction.REMOVE_FROM_LOCKED -> AppIcons.Lock
    BulkAction.TRASH, BulkAction.DELETE_PERMANENTLY -> AppIcons.Delete
    BulkAction.RESTORE -> AppIcons.Restore
    BulkAction.SELECT_ALL_LOADED -> AppIcons.Check
    BulkAction.CLEAR -> AppIcons.Close
}

@Composable
private fun BulkAction.label(): String = stringResource(
    when (this) {
        BulkAction.FAVORITE -> R.string.immich_favorite
        BulkAction.UNFAVORITE -> R.string.immich_unfavorite
        BulkAction.ADD_TO_ALBUM -> R.string.immich_add_to_album
        BulkAction.REMOVE_FROM_ALBUM -> R.string.immich_remove_from_album
        BulkAction.ADD_TAG -> R.string.immich_tags
        BulkAction.STACK -> R.string.immich_stack
        BulkAction.ARCHIVE -> R.string.immich_archive
        BulkAction.UNARCHIVE -> R.string.immich_unarchive
        BulkAction.MOVE_TO_LOCKED -> R.string.immich_move_to_locked_folder
        BulkAction.REMOVE_FROM_LOCKED -> R.string.immich_remove_from_locked_folder
        BulkAction.TRASH -> R.string.immich_delete
        BulkAction.RESTORE -> R.string.immich_restore
        BulkAction.DELETE_PERMANENTLY -> R.string.immich_delete_permanently
        BulkAction.SELECT_ALL_LOADED -> R.string.immich_select_all
        BulkAction.CLEAR -> R.string.immich_deselect_all
    },
)

private fun BulkAction.isDestructive() = this == BulkAction.TRASH || this == BulkAction.DELETE_PERMANENTLY
