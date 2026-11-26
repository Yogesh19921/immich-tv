package app.immichtv.ui.sharing

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.actions.SharedLinkItem
import app.immichtv.core.data.actions.SharedLinkType
import app.immichtv.di.SessionServices
import app.immichtv.ui.common.DetailScaffold
import app.immichtv.ui.common.Formatters
import app.immichtv.ui.common.Load
import app.immichtv.ui.common.LoadContent
import app.immichtv.ui.common.countLabel
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.ConfirmPanel
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.components.PanelOverlay
import app.immichtv.ui.components.PanelRow
import app.immichtv.ui.components.SidePanel
import app.immichtv.ui.components.rememberFocusMemory
import app.immichtv.ui.components.rememberInitialFocus
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors

/**
 * The shared links of the signed-in user as a screen of its own. Back closes the open panel, then leaves the screen
 * (navigation pops it): no close callback is needed.
 */
@Composable
fun SharedLinksHost(services: SessionServices) {
    val viewModel: SharedLinksViewModel = viewModel(
        factory = viewModelFactory { initializer { SharedLinksViewModel(ActionsSharedLinksBackend(services.actions)) } },
    )
    SharedLinksScreen(viewModel)
}

/**
 * The user's shared links, one card each: title (album name or number of photos), address, expiry and what the link
 * allows. Select opens the link's options in a side panel: QR code, the download and metadata switches, expiry, delete.
 */
@Composable
fun SharedLinksScreen(viewModel: SharedLinksViewModel) {
    val state by viewModel.links.collectAsStateWithLifecycle()
    val panel by viewModel.panel.collectAsStateWithLifecycle()
    val links = (state as? Load.Loaded)?.value.orEmpty()
    // The card that opened a panel takes focus back when the panel closes.
    val returnFocus = remember { FocusRequester() }
    var anchorId by remember { mutableStateOf<String?>(null) }
    // The panel slides out with the content it had: keep the last one that was open.
    var shownPanel by remember { mutableStateOf<SharedLinkPanel>(SharedLinkPanel.None) }
    if (panel != SharedLinkPanel.None) shownPanel = panel

    Box(modifier = Modifier.fillMaxSize()) {
        DetailScaffold(
            title = stringResource(R.string.immich_shared_links),
            subtitle = if (links.isNotEmpty()) countLabel(R.plurals.immich_items_count, links.size) else null,
        ) {
            LoadContent(state, viewModel::reload, stringResource(R.string.error_loading), stringResource(R.string.retry)) { list ->
                if (list.isEmpty()) {
                    MessageState(stringResource(R.string.immich_you_dont_have_any_shared_links), Modifier.fillMaxSize())
                } else {
                    LinkList(
                        links = list,
                        isExpired = viewModel::isExpired,
                        anchorId = anchorId,
                        returnFocus = returnFocus,
                        onOpen = { link ->
                            anchorId = link.id
                            viewModel.open(link.id)
                        },
                    )
                }
            }
        }

        PanelOverlay(visible = panel != SharedLinkPanel.None, onDismiss = viewModel::back, returnFocusTo = returnFocus) {
            LinkPanel(
                panel = shownPanel,
                links = links,
                viewModel = viewModel,
                onDelete = { link ->
                    // The card is about to disappear: focus moves to its neighbour when the panel closes.
                    val index = links.indexOf(link)
                    anchorId = links.getOrNull(index + 1)?.id ?: links.getOrNull(index - 1)?.id
                    viewModel.delete(link)
                },
            )
        }

        StatusToastHost(viewModel.messages)
    }
}

@Composable
private fun LinkList(
    links: List<SharedLinkItem>,
    isExpired: (SharedLinkItem) -> Boolean,
    anchorId: String?,
    returnFocus: FocusRequester,
    onOpen: (SharedLinkItem) -> Unit,
) {
    val memory = rememberFocusMemory()
    LaunchedEffect(Unit) { memory.requestInitialFocus() }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(links, key = { _, link -> link.id }) { index, link ->
            val tracked = memory.track(link.id, isFirst = index == 0)
            LinkCard(
                link = link,
                expired = isExpired(link),
                modifier = if (link.id == anchorId) tracked.focusRequester(returnFocus) else tracked,
                onClick = { onOpen(link) },
            )
        }
    }
}

@Composable
private fun LinkCard(link: SharedLinkItem, expired: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ListCard(onClick = onClick, modifier = modifier) {
        CardIcon(AppIcons.Link)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                linkTitle(link),
                fontSize = 19.sp,
                fontWeight = FontWeight.Medium,
                color = ImmichColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(link.url, fontSize = 14.sp, color = ImmichColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    expiryLabel(link, expired),
                    fontSize = 13.sp,
                    color = if (expired) ImmichColors.Error else ImmichColors.TextSecondary,
                    maxLines = 1,
                )
                if (link.hasPassword) InfoChip(AppIcons.Lock, stringResource(R.string.immich_password))
                if (link.allowDownload) InfoChip(AppIcons.Download, stringResource(R.string.library_badge_download))
                if (link.showMetadata) InfoChip(AppIcons.Info, stringResource(R.string.library_badge_metadata))
                if (link.allowUpload) InfoChip(null, stringResource(R.string.library_badge_upload))
            }
        }
    }
}

@Composable
private fun InfoChip(icon: ImageVector?, text: String) {
    Row(
        modifier = Modifier.background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) {
            Image(icon, contentDescription = null, colorFilter = ColorFilter.tint(ImmichColors.TextSecondary), modifier = Modifier.size(13.dp))
        }
        Text(text, fontSize = 12.sp, color = ImmichColors.TextSecondary, maxLines = 1)
    }
}

@Composable
private fun linkTitle(link: SharedLinkItem): String = when (link.type) {
    SharedLinkType.ALBUM -> link.albumName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.immich_unnamed_album)
    SharedLinkType.INDIVIDUAL -> countLabel(R.plurals.immich_assets_count, link.assetCount)
}

@Composable
private fun expiryLabel(link: SharedLinkItem, expired: Boolean): String = when {
    link.expiresAt == null -> stringResource(R.string.immich_shared_link_expires_never)
    expired -> stringResource(R.string.immich_expired)
    else -> stringResource(R.string.immich_expires_date, Formatters.date(link.expiresAt).orEmpty())
}

@Composable
private fun expiryValue(link: SharedLinkItem, expired: Boolean): String = when {
    link.expiresAt == null -> stringResource(R.string.library_never)
    expired -> stringResource(R.string.immich_expired)
    else -> Formatters.date(link.expiresAt).orEmpty()
}

@Composable
private fun onOff(enabled: Boolean): String = stringResource(if (enabled) R.string.immich_enabled else R.string.immich_disabled)

// ---- Panels ------------------------------------------------------------------------------------

@Composable
private fun LinkPanel(panel: SharedLinkPanel, links: List<SharedLinkItem>, viewModel: SharedLinksViewModel, onDelete: (SharedLinkItem) -> Unit) {
    val link = links.firstOrNull { it.id == panel.linkId } ?: return
    when (panel) {
        SharedLinkPanel.None -> Unit
        is SharedLinkPanel.Options -> OptionsPanel(link, panel.focus, viewModel)
        is SharedLinkPanel.QrCode -> QrCodePanel(link, onClose = viewModel::back)
        is SharedLinkPanel.Expiry -> ExpiryPanel(viewModel, link)
        is SharedLinkPanel.ConfirmDelete -> ConfirmPanel(
            title = stringResource(R.string.library_link_delete_title),
            message = stringResource(R.string.library_link_delete_message),
            confirmLabel = stringResource(R.string.immich_delete),
            onConfirm = { onDelete(link) },
            onCancel = viewModel::back,
        )
    }
}

@Composable
private fun OptionsPanel(link: SharedLinkItem, focus: LinkAction, viewModel: SharedLinksViewModel) {
    val initialFocus = rememberInitialFocus()
    fun focusOn(action: LinkAction) = if (action == focus) Modifier.focusRequester(initialFocus) else Modifier
    SidePanel(linkTitle(link)) {
        PanelRow(
            label = stringResource(R.string.library_link_show_qr),
            icon = AppIcons.QrCode,
            onClick = { viewModel.showQrCode(link.id) },
            modifier = focusOn(LinkAction.QR_CODE),
        )
        PanelRow(
            label = stringResource(R.string.library_link_allow_download),
            icon = AppIcons.Download,
            value = onOff(link.allowDownload),
            onClick = { viewModel.setAllowDownload(link, !link.allowDownload) },
            modifier = focusOn(LinkAction.ALLOW_DOWNLOAD),
        )
        PanelRow(
            label = stringResource(R.string.library_link_show_metadata),
            icon = AppIcons.Info,
            value = onOff(link.showMetadata),
            onClick = { viewModel.setShowMetadata(link, !link.showMetadata) },
            modifier = focusOn(LinkAction.SHOW_METADATA),
        )
        PanelRow(
            label = stringResource(R.string.library_link_expiry),
            icon = AppIcons.Schedule,
            value = expiryValue(link, viewModel.isExpired(link)),
            onClick = { viewModel.chooseExpiry(link.id) },
            modifier = focusOn(LinkAction.EXPIRY),
        )
        PanelRow(
            label = stringResource(R.string.immich_delete),
            icon = AppIcons.Delete,
            destructive = true,
            onClick = { viewModel.askDelete(link.id) },
            modifier = focusOn(LinkAction.DELETE),
        )
    }
}

@Composable
private fun QrCodePanel(link: SharedLinkItem, onClose: () -> Unit) {
    val closeFocus = rememberInitialFocus()
    SidePanel(stringResource(R.string.library_link_qr_title)) {
        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
            QrCodeImage(link.url, size = 228.dp)
        }
        Text(
            link.url,
            fontSize = 12.sp,
            color = ImmichColors.TextSecondary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        PanelRow(
            label = stringResource(R.string.immich_close),
            icon = AppIcons.Close,
            onClick = onClose,
            modifier = Modifier.focusRequester(closeFocus),
        )
    }
}

@Composable
private fun ExpiryPanel(viewModel: SharedLinksViewModel, link: SharedLinkItem) {
    val firstFocus = rememberInitialFocus()
    SidePanel(stringResource(R.string.library_link_expire_after)) {
        ExpiryOption.entries.forEachIndexed { index, option ->
            PanelRow(
                label = option.days?.let { pluralStringResource(R.plurals.library_days, it, it) } ?: stringResource(R.string.library_never),
                value = viewModel.expiryFor(option)?.let { Formatters.date(it) },
                onClick = { viewModel.setExpiry(link, option) },
                modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
            )
        }
    }
}
