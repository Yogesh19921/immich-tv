package app.immichtv.ui.albums

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.actions.AlbumRole
import app.immichtv.core.data.actions.SharedLinkItem
import app.immichtv.ui.common.Formatters
import app.immichtv.ui.common.Load
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.components.PanelRow
import app.immichtv.ui.components.rememberInitialFocus
import app.immichtv.ui.theme.ImmichColors

@Composable
private fun roleLabel(role: AlbumRole): String =
    stringResource(if (role == AlbumRole.EDITOR) R.string.albums_role_editor else R.string.albums_role_viewer)

/**
 * Who the album is shared with. The owner can add people and open a member to change what they may do or remove them;
 * everybody else only reads the list.
 */
@Composable
internal fun PeoplePage(state: AlbumOptionsModel.State, model: AlbumOptionsModel) {
    val album = state.album
    val isOwner = model.isOwner
    val keys = buildList {
        if (isOwner) add("add")
        add("owner")
        album.members.forEach { add("member-${it.userId}") }
    }
    val focus = rememberPageFocus(state.restoreFocusKey, keys.first(), keys)
    AlbumPanel(stringResource(if (isOwner) R.string.albums_share_with_people else R.string.immich_shared_with)) {
        PanelNote(album.name.ifBlank { stringResource(R.string.immich_unnamed_album) }, maxLines = 1)
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isOwner) {
                PanelRow(
                    label = stringResource(R.string.albums_add_people),
                    icon = AppIcons.Add,
                    onClick = { model.open(AlbumOptionsPage.AddPeople, "add") },
                    modifier = focus.modifier("add"),
                )
            }
            PanelRow(
                label = if (isOwner) stringResource(R.string.albums_you) else album.ownerName ?: stringResource(R.string.immich_unknown),
                icon = AlbumIcons.Person,
                value = stringResource(R.string.immich_owner),
                onClick = {},
                modifier = focus.modifier("owner"),
            )
            album.members.forEach { member ->
                key(member.userId) {
                    PanelRow(
                        label = member.name,
                        detail = member.email,
                        icon = AlbumIcons.Person,
                        value = roleLabel(member.role),
                        onClick = { if (isOwner) model.open(AlbumOptionsPage.Person(member.userId), "member-${member.userId}") },
                        modifier = focus.modifier("member-${member.userId}"),
                    )
                }
            }
            state.problem?.let { PanelNote(it.text(), isError = true) }
        }
    }
}

/** One member of the album: what they may do (the current role is checked) and removing them. */
@Composable
internal fun PersonPage(state: AlbumOptionsModel.State, model: AlbumOptionsModel, userId: String) {
    val member = state.album.members.firstOrNull { it.userId == userId } ?: return
    val keys = listOf("editor", "viewer", "remove")
    val focus = rememberPageFocus(null, if (member.role == AlbumRole.EDITOR) "editor" else "viewer", keys)
    AlbumPanel(member.name) {
        PanelNote(member.email, maxLines = 1)
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PanelRow(
                label = stringResource(R.string.albums_role_editor),
                detail = stringResource(R.string.albums_role_editor_detail),
                value = if (member.role == AlbumRole.EDITOR) CHECK else null,
                onClick = { if (member.role == AlbumRole.EDITOR) model.back() else model.setMemberRole(userId, AlbumRole.EDITOR) },
                modifier = focus.modifier("editor"),
            )
            PanelRow(
                label = stringResource(R.string.albums_role_viewer),
                detail = stringResource(R.string.albums_role_viewer_detail),
                value = if (member.role == AlbumRole.VIEWER) CHECK else null,
                onClick = { if (member.role == AlbumRole.VIEWER) model.back() else model.setMemberRole(userId, AlbumRole.VIEWER) },
                modifier = focus.modifier("viewer"),
            )
            PanelRow(
                label = stringResource(R.string.immich_remove),
                icon = AppIcons.Close,
                destructive = true,
                onClick = { model.removeMember(userId) },
                modifier = focus.modifier("remove"),
            )
            state.problem?.let { PanelNote(it.text(), isError = true) }
        }
    }
}

/** Pick somebody to share with: the role they get first (Viewer or Editor), then the person; one press adds them. */
@Composable
internal fun AddPeoplePage(state: AlbumOptionsModel.State, model: AlbumOptionsModel) {
    LaunchedEffect(Unit) { model.loadCandidates() }
    val roleFocus = rememberInitialFocus()
    AlbumPanel(stringResource(R.string.albums_add_people)) {
        PanelNote(state.album.name.ifBlank { stringResource(R.string.immich_unnamed_album) }, maxLines = 1)
        PanelRow(
            label = stringResource(R.string.albums_role),
            icon = AppIcons.Edit,
            value = roleLabel(state.newMemberRole),
            onClick = model::toggleNewMemberRole,
            modifier = Modifier.focusRequester(roleFocus),
        )
        when (val candidates = state.candidates) {
            Load.Loading -> LoadingState(Modifier.fillMaxWidth().padding(top = 24.dp))
            Load.Failed -> MessageState(
                stringResource(R.string.error_loading),
                Modifier.fillMaxWidth().padding(top = 16.dp),
                actionLabel = stringResource(R.string.retry),
                onAction = model::loadCandidates,
            )
            is Load.Loaded -> if (candidates.value.isEmpty()) {
                PanelNote(stringResource(R.string.albums_nobody_to_add))
            } else {
                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    candidates.value.forEach { user ->
                        key(user.id) {
                            PanelRow(
                                label = user.name,
                                detail = user.email,
                                icon = AlbumIcons.Person,
                                onClick = { model.addMember(user) },
                            )
                        }
                    }
                }
            }
        }
        state.problem?.let { PanelNote(it.text(), isError = true) }
    }
}

@Composable
private fun expiryLabel(expiry: LinkExpiry): String = stringResource(
    when (expiry) {
        LinkExpiry.NEVER -> R.string.albums_expiry_never
        LinkExpiry.HOUR -> R.string.albums_expiry_hour
        LinkExpiry.DAY -> R.string.albums_expiry_day
        LinkExpiry.WEEK -> R.string.albums_expiry_week
        LinkExpiry.MONTH -> R.string.albums_expiry_month
        LinkExpiry.QUARTER -> R.string.albums_expiry_quarter
    },
)

@Composable
private fun onOff(value: Boolean): String = stringResource(if (value) R.string.settings_on else R.string.settings_off)

/** How the new shared link should work; Create link (focused first) makes it with whatever is chosen. */
@Composable
internal fun LinkFormPage(state: AlbumOptionsModel.State, model: AlbumOptionsModel) {
    val link = state.link
    val createFocus = rememberInitialFocus()
    AlbumPanel(stringResource(R.string.albums_create_link)) {
        PanelNote(state.album.name.ifBlank { stringResource(R.string.immich_unnamed_album) }, maxLines = 1)
        PanelRow(
            label = stringResource(R.string.albums_link_expires),
            icon = AppIcons.Schedule,
            value = expiryLabel(link.expiry),
            onClick = model::cycleExpiry,
        )
        PanelRow(
            label = stringResource(R.string.albums_link_allow_download),
            icon = AlbumIcons.Download,
            value = onOff(link.allowDownload),
            onClick = model::toggleAllowDownload,
        )
        PanelRow(
            label = stringResource(R.string.albums_link_show_metadata),
            icon = AppIcons.Visibility,
            value = onOff(link.showMetadata),
            onClick = model::toggleShowMetadata,
        )
        state.problem?.let { PanelNote(it.text(), isError = true) }
        PanelRow(
            label = stringResource(R.string.albums_link_create),
            icon = AppIcons.Link,
            detail = if (state.busy) stringResource(R.string.albums_creating) else null,
            onClick = model::createLink,
            modifier = Modifier.focusRequester(createFocus),
        )
    }
}

/** The new link's address in large type, with what the link allows. */
@Composable
internal fun LinkReadyPage(state: AlbumOptionsModel.State, link: SharedLinkItem, model: AlbumOptionsModel) {
    val doneFocus = rememberInitialFocus()
    val expiry = link.expiresAt?.let { stringResource(R.string.immich_expires_date, Formatters.dateTime(it).orEmpty()) }
        ?: stringResource(R.string.immich_shared_link_expires_never)
    AlbumPanel(stringResource(R.string.albums_link_title)) {
        PanelNote(state.album.name.ifBlank { stringResource(R.string.immich_unnamed_album) }, maxLines = 1)
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.fillMaxWidth().background(ImmichColors.SurfaceVariant, RoundedCornerShape(8.dp)).padding(12.dp)) {
                Text(link.url, fontSize = 19.sp, fontFamily = FontFamily.Monospace, color = ImmichColors.TextPrimary)
            }
            PanelNote(expiry)
            PanelNote(stringResource(R.string.albums_link_allow_download) + ": " + onOff(link.allowDownload))
            PanelNote(stringResource(R.string.albums_link_show_metadata) + ": " + onOff(link.showMetadata))
            PanelNote(stringResource(R.string.albums_link_hint))
        }
        PanelRow(
            label = stringResource(R.string.immich_done),
            icon = AppIcons.Check,
            onClick = { model.back() },
            modifier = Modifier.focusRequester(doneFocus),
        )
    }
}

private const val CHECK = "✓"
