package app.immichtv.ui.sharing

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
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
import app.immichtv.core.data.PartnerItem
import app.immichtv.core.data.actions.UserItem
import app.immichtv.core.media.MediaUrls
import app.immichtv.di.SessionServices
import app.immichtv.ui.common.DetailScaffold
import app.immichtv.ui.common.Load
import app.immichtv.ui.common.LoadContent
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.ConfirmPanel
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.components.PanelOverlay
import app.immichtv.ui.components.PanelRow
import app.immichtv.ui.components.SidePanel
import app.immichtv.ui.components.rememberFocusMemory
import app.immichtv.ui.components.rememberInitialFocus
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors
import coil3.compose.AsyncImage

private const val ADD_KEY = "add"

/**
 * Partner sharing of the signed-in user as a screen of its own. Changing whether a partner's photos show in the
 * timeline refreshes the main timeline and the home rows that list photos.
 */
@Composable
fun PartnersHost(services: SessionServices) {
    val viewModel: PartnersViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                PartnersViewModel(
                    backend = ServicesPartnersBackend(services.repository, services.actions),
                    myUserId = services.client.session.userId,
                    onTimelineChanged = {
                        services.refreshTimeline()
                        services.notifyChanged(SessionServices.DataKind.FAVORITES)
                    },
                )
            }
        },
    )
    PartnersScreen(viewModel, services.media)
}

/**
 * Two sections: the people who share their library with the user (Select switches "show in timeline") and the people the
 * user shares with (Select asks to stop sharing; the first row adds someone).
 */
@Composable
fun PartnersScreen(viewModel: PartnersViewModel, media: MediaUrls) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val panel by viewModel.panel.collectAsStateWithLifecycle()
    val candidates by viewModel.candidates.collectAsStateWithLifecycle()
    // The row that opened a panel takes focus back when the panel closes.
    val returnFocus = remember { FocusRequester() }
    var anchorKey by remember { mutableStateOf<String?>(null) }
    // The panel slides out with the content it had: keep the last one that was open.
    var shownPanel by remember { mutableStateOf<PartnersPanel>(PartnersPanel.None) }
    if (panel != PartnersPanel.None) shownPanel = panel

    Box(modifier = Modifier.fillMaxSize()) {
        DetailScaffold(title = stringResource(R.string.immich_partners)) {
            LoadContent(state, viewModel::reload, stringResource(R.string.error_loading), stringResource(R.string.retry)) { data ->
                PartnersList(
                    data = data,
                    media = media,
                    anchorKey = anchorKey,
                    returnFocus = returnFocus,
                    onToggleInTimeline = { viewModel.setInTimeline(it, !it.inTimeline) },
                    onAdd = {
                        anchorKey = ADD_KEY
                        viewModel.openPicker()
                    },
                    onRemove = { partner ->
                        anchorKey = partner.id.asSharedByKey()
                        viewModel.askRemove(partner)
                    },
                )
            }
        }

        PanelOverlay(visible = panel != PartnersPanel.None, onDismiss = viewModel::closePanel, returnFocusTo = returnFocus) {
            when (val current = shownPanel) {
                PartnersPanel.None -> Unit
                PartnersPanel.Picker -> PickerPanel(
                    state = candidates,
                    onPick = viewModel::add,
                    onRetry = viewModel::loadCandidates,
                    onClose = viewModel::closePanel,
                )
                is PartnersPanel.ConfirmRemove -> ConfirmPanel(
                    title = stringResource(R.string.immich_remove),
                    message = stringResource(R.string.library_partners_stop_message, current.partner.name),
                    confirmLabel = stringResource(R.string.immich_remove),
                    onConfirm = {
                        val shared = (state as? Load.Loaded)?.value?.sharedByMe.orEmpty()
                        val index = shared.indexOfFirst { it.id == current.partner.id }
                        // The row is about to disappear: focus moves to a neighbour when the panel closes.
                        anchorKey = shared.getOrNull(index + 1)?.id?.asSharedByKey()
                            ?: shared.getOrNull(index - 1)?.id?.asSharedByKey()
                            ?: ADD_KEY
                        viewModel.remove(current.partner)
                    },
                    onCancel = viewModel::closePanel,
                )
            }
        }

        StatusToastHost(viewModel.messages)
    }
}

private fun String.asSharedWithKey() = "in:$this"

private fun String.asSharedByKey() = "out:$this"

@Composable
private fun PartnersList(
    data: PartnersData,
    media: MediaUrls,
    anchorKey: String?,
    returnFocus: FocusRequester,
    onToggleInTimeline: (PartnerItem) -> Unit,
    onAdd: () -> Unit,
    onRemove: (PartnerItem) -> Unit,
) {
    val memory = rememberFocusMemory()
    LaunchedEffect(Unit) { memory.requestInitialFocus() }
    // The first row that can take focus: the first partner sharing with the user, else the "add" row.
    fun rowModifier(key: String, isFirst: Boolean): Modifier {
        val tracked = memory.track(key, isFirst)
        return if (key == anchorKey) tracked.focusRequester(returnFocus) else tracked
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "header-with") { SectionHeader(stringResource(R.string.immich_shared_with_me)) }
        if (data.sharedWithMe.isEmpty()) {
            item(key = "empty-with") { EmptyLine(stringResource(R.string.library_partners_none_sharing_with_you)) }
        }
        itemsIndexed(data.sharedWithMe, key = { _, partner -> partner.id.asSharedWithKey() }) { index, partner ->
            PartnerRow(
                title = stringResource(R.string.immich_shared_from_partner, partner.name),
                partner = partner,
                avatarUrl = media.profileImage(partner.id),
                modifier = rowModifier(partner.id.asSharedWithKey(), isFirst = index == 0),
                onClick = { onToggleInTimeline(partner) },
            ) {
                Text(stringResource(R.string.immich_show_in_timeline), fontSize = 14.sp, color = ImmichColors.TextSecondary, maxLines = 1)
                Text(
                    stringResource(if (partner.inTimeline) R.string.immich_enabled else R.string.immich_disabled),
                    fontSize = 17.sp,
                    color = ImmichColors.Primary,
                    maxLines = 1,
                )
            }
        }

        item(key = "header-by") { SectionHeader(stringResource(R.string.immich_shared_by_me)) }
        item(key = ADD_KEY) {
            ListCard(onClick = onAdd, modifier = rowModifier(ADD_KEY, isFirst = data.sharedWithMe.isEmpty())) {
                CardIcon(AppIcons.PersonAdd)
                Text(stringResource(R.string.library_partners_add), fontSize = 18.sp, color = ImmichColors.TextPrimary, maxLines = 1)
            }
        }
        if (data.sharedByMe.isEmpty()) {
            item(key = "empty-by") { EmptyLine(stringResource(R.string.immich_partner_page_empty_message)) }
        }
        items(data.sharedByMe, key = { partner -> partner.id.asSharedByKey() }) { partner ->
            PartnerRow(
                title = stringResource(R.string.immich_shared_with_partner, partner.name),
                partner = partner,
                avatarUrl = media.profileImage(partner.id),
                modifier = rowModifier(partner.id.asSharedByKey(), isFirst = false),
                onClick = { onRemove(partner) },
            )
        }
    }
}

@Composable
private fun PartnerRow(
    title: String,
    partner: PartnerItem,
    avatarUrl: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    ListCard(onClick = onClick, modifier = modifier) {
        Avatar(partner.name, avatarUrl)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, fontSize = 18.sp, color = ImmichColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(partner.email, fontSize = 13.sp, color = ImmichColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { trailing() }
    }
}

/** The user's picture, or the first letter of the name on the slate circle when there is none. */
@Composable
private fun Avatar(name: String, imageUrl: String) {
    Box(modifier = Modifier.size(42.dp).clip(CircleShape).background(ImmichColors.SurfaceVariant), contentAlignment = Alignment.Center) {
        Text(name.trim().take(1).uppercase(), fontSize = 20.sp, fontWeight = FontWeight.Medium, color = ImmichColors.Primary)
        AsyncImage(model = imageUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        color = ImmichColors.Primary,
        modifier = Modifier.padding(start = 4.dp, top = 10.dp),
    )
}

@Composable
private fun EmptyLine(text: String) {
    Text(text, fontSize = 15.sp, color = ImmichColors.TextSecondary, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
}

// ---- Picker ------------------------------------------------------------------------------------

@Composable
private fun PickerPanel(state: Load<List<UserItem>>, onPick: (UserItem) -> Unit, onRetry: () -> Unit, onClose: () -> Unit) {
    val firstFocus = rememberInitialFocus()
    SidePanel(stringResource(R.string.library_partners_select_title)) {
        when (state) {
            Load.Loading -> LoadingState(Modifier.fillMaxWidth().padding(top = 24.dp))
            Load.Failed -> MessageState(
                stringResource(R.string.error_loading),
                Modifier.fillMaxWidth().padding(top = 16.dp),
                actionLabel = stringResource(R.string.retry),
                onAction = onRetry,
            )
            is Load.Loaded -> if (state.value.isEmpty()) {
                Text(
                    stringResource(R.string.library_partners_no_more_users),
                    fontSize = 15.sp,
                    color = ImmichColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                )
                PanelRow(stringResource(R.string.immich_close), onClick = onClose, icon = AppIcons.Close, modifier = Modifier.focusRequester(firstFocus))
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(state.value, key = { _, user -> user.id }) { index, user ->
                        PanelRow(
                            label = user.name.ifBlank { user.email },
                            detail = user.email.takeIf { user.name.isNotBlank() },
                            icon = AppIcons.People,
                            onClick = { onPick(user) },
                            modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        )
                    }
                }
            }
        }
    }
}
