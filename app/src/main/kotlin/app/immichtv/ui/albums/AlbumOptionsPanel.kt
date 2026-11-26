package app.immichtv.ui.albums

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.immichtv.R
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.actions.AlbumAssetOrder
import app.immichtv.core.media.MediaUrls
import app.immichtv.di.SessionServices
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.ConfirmPanel
import app.immichtv.ui.components.PanelRow
import app.immichtv.ui.components.TvTextField
import app.immichtv.ui.components.rememberInitialFocus

/**
 * The options of an album as a side panel (put it in a `PanelOverlay`). The owner can rename it, edit its description,
 * set the photo order, switch comments on or off, share it with people, create a shared link and delete it; everybody
 * else can see who it is shared with, read the comments and leave it. Back walks up through the sub-pages and finally
 * calls [onClose].
 *
 * Every change tells the other screens albums changed (`DataKind.ALBUMS`) and passes the album as the server now has it
 * to [onChanged].
 *
 * @param onDeleted the album is gone (deleted, or the user left it): close its screen.
 * @param start the page to open: [AlbumOptionsPage.Menu] normally, [AlbumOptionsPage.Comments] to go straight to the
 *   comments (Back then leaves the panel).
 */
@Composable
fun AlbumOptionsPanel(
    album: AlbumItem,
    services: SessionServices,
    onClose: () -> Unit,
    onDeleted: () -> Unit,
    onChanged: (AlbumItem) -> Unit,
    start: AlbumOptionsPage = AlbumOptionsPage.Menu,
    media: MediaUrls = services.media,
) {
    val scope = rememberCoroutineScope()
    val gateway = remember(services) { ServicesGateway(services) }
    val currentOnChanged by rememberUpdatedState(onChanged)
    val currentOnDeleted by rememberUpdatedState(onDeleted)
    val model = remember(album.id) {
        AlbumOptionsModel(scope, gateway, album, start, onChanged = { currentOnChanged(it) }, onDeleted = { currentOnDeleted() })
    }
    AlbumOptionsContent(model, onClose) { albumId -> AlbumActivityPanel(albumId, services, media) }
}

/** The pages of the panel for [model]; [comments] draws the comments page of the album with the given id. */
@Composable
internal fun AlbumOptionsContent(model: AlbumOptionsModel, onClose: () -> Unit, comments: @Composable (albumId: String) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    BackHandler { if (!model.back()) onClose() }
    val album = state.album
    when (val page = state.page) {
        AlbumOptionsPage.Menu -> OptionsMenu(state, model)
        AlbumOptionsPage.Rename -> TextEditPage(
            title = stringResource(R.string.immich_change_name),
            label = stringResource(R.string.immich_album_name),
            initial = album.name,
            state = state,
            onSave = model::rename,
            onCancel = { model.back() },
        )
        AlbumOptionsPage.Description -> TextEditPage(
            title = stringResource(R.string.albums_edit_description),
            label = stringResource(R.string.immich_description),
            initial = album.description,
            state = state,
            onSave = model::setDescription,
            onCancel = { model.back() },
        )
        AlbumOptionsPage.People -> PeoplePage(state, model)
        is AlbumOptionsPage.Person -> PersonPage(state, model, page.userId)
        AlbumOptionsPage.AddPeople -> AddPeoplePage(state, model)
        AlbumOptionsPage.LinkForm -> LinkFormPage(state, model)
        is AlbumOptionsPage.LinkReady -> LinkReadyPage(state, page.link, model)
        AlbumOptionsPage.ConfirmDelete -> Box(Modifier.containFocus()) {
            ConfirmPanel(
                title = stringResource(R.string.immich_delete_album),
                message = confirmMessage(stringResource(R.string.immich_album_delete_confirmation, album.name), state.problem),
                confirmLabel = stringResource(R.string.immich_delete),
                onConfirm = model::delete,
                onCancel = { model.back() },
            )
        }
        AlbumOptionsPage.ConfirmLeave -> Box(Modifier.containFocus()) {
            ConfirmPanel(
                title = stringResource(R.string.albums_leave),
                message = confirmMessage(stringResource(R.string.albums_leave_confirm, album.name), state.problem),
                confirmLabel = stringResource(R.string.albums_leave),
                onConfirm = model::leave,
                onCancel = { model.back() },
                confirmIcon = AlbumIcons.ExitToApp,
            )
        }
        AlbumOptionsPage.Comments -> comments(album.id)
    }
}

@Composable
private fun confirmMessage(message: String, problem: AlbumProblem?): String =
    if (problem == null) message else message + "\n\n" + problem.text()

@Composable
internal fun AlbumProblem.text(): String = stringResource(
    when (this) {
        AlbumProblem.FAILED -> R.string.action_failed
        AlbumProblem.DELETE_FAILED -> R.string.immich_errors_unable_to_delete_album
    },
)

private class MenuEntry(
    val key: String,
    val icon: ImageVector,
    val label: String,
    val value: String? = null,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

/** The list of things to do with the album; which ones depends on whether the signed-in user owns it. */
@Composable
private fun OptionsMenu(state: AlbumOptionsModel.State, model: AlbumOptionsModel) {
    val album = state.album
    val isOwner = model.isOwner
    val on = stringResource(R.string.settings_on)
    val off = stringResource(R.string.settings_off)
    val newestFirst = stringResource(R.string.immich_newest_first)
    val oldestFirst = stringResource(R.string.immich_oldest_first)
    val entries = buildList {
        if (album.hasActivity) {
            add(MenuEntry("comments", AlbumIcons.Comment, stringResource(R.string.albums_comments)) { model.open(AlbumOptionsPage.Comments, "comments") })
        }
        if (isOwner) {
            add(MenuEntry("rename", AppIcons.Edit, stringResource(R.string.immich_change_name)) { model.open(AlbumOptionsPage.Rename, "rename") })
            add(MenuEntry("description", AlbumIcons.Description, stringResource(R.string.albums_edit_description)) { model.open(AlbumOptionsPage.Description, "description") })
            add(
                MenuEntry(
                    "order",
                    AlbumIcons.Sort,
                    stringResource(R.string.albums_photo_order),
                    value = if (album.order == AlbumAssetOrder.NEWEST_FIRST) newestFirst else oldestFirst,
                    onClick = model::toggleOrder,
                ),
            )
            if (album.shared) {
                add(
                    MenuEntry(
                        "activity",
                        AlbumIcons.Comment,
                        stringResource(R.string.albums_activity),
                        value = if (album.isActivityEnabled) on else off,
                        onClick = model::toggleActivity,
                    ),
                )
            }
            add(
                MenuEntry(
                    "people",
                    AppIcons.People,
                    stringResource(R.string.albums_share_with_people),
                    value = album.members.size.takeIf { it > 0 }?.toString(),
                ) { model.open(AlbumOptionsPage.People, "people") },
            )
            add(MenuEntry("link", AppIcons.Link, stringResource(R.string.albums_create_link)) { model.open(AlbumOptionsPage.LinkForm, "link") })
            add(
                MenuEntry("delete", AppIcons.Delete, stringResource(R.string.immich_delete_album), destructive = true) {
                    model.open(AlbumOptionsPage.ConfirmDelete, "delete")
                },
            )
        } else {
            add(MenuEntry("people", AppIcons.People, stringResource(R.string.immich_shared_with)) { model.open(AlbumOptionsPage.People, "people") })
            add(
                MenuEntry("leave", AlbumIcons.ExitToApp, stringResource(R.string.albums_leave), destructive = true) {
                    model.open(AlbumOptionsPage.ConfirmLeave, "leave")
                },
            )
        }
    }
    val focus = rememberPageFocus(state.restoreFocusKey, entries.first().key, entries.map { it.key })
    AlbumPanel(stringResource(R.string.immich_options)) {
        PanelNote(album.name.ifBlank { stringResource(R.string.immich_unnamed_album) }, maxLines = 1)
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            entries.forEach { entry ->
                // Keyed, so focus stays on the row when another one appears or goes away (the Comments entry does).
                key(entry.key) {
                    PanelRow(
                        label = entry.label,
                        icon = entry.icon,
                        value = entry.value,
                        destructive = entry.destructive,
                        onClick = entry.onClick,
                        modifier = focus.modifier(entry.key),
                    )
                }
            }
            state.problem?.let { PanelNote(it.text(), isError = true) }
        }
    }
}

/** One text field (Select opens the keyboard) with Save and Cancel; used for the name and the description. */
@Composable
private fun TextEditPage(
    title: String,
    label: String,
    initial: String,
    state: AlbumOptionsModel.State,
    onSave: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    val fieldFocus = rememberInitialFocus()
    val keyboard = LocalSoftwareKeyboardController.current
    AlbumPanel(title) {
        TvTextField(
            label = label,
            value = text,
            onValueChange = { text = it },
            imeAction = ImeAction.Done,
            onImeAction = {
                keyboard?.hide()
                onSave(text)
            },
            modifier = Modifier.padding(horizontal = 6.dp).focusRequester(fieldFocus),
        )
        state.problem?.let { PanelNote(it.text(), isError = true) }
        PanelRow(
            label = stringResource(R.string.immich_save),
            icon = AppIcons.Check,
            detail = if (state.busy) "…" else null,
            onClick = { onSave(text) },
        )
        PanelRow(label = stringResource(R.string.immich_cancel), icon = AppIcons.Close, onClick = onCancel)
    }
}
