package app.immichtv.ui.albums

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.immichtv.R
import app.immichtv.core.data.AlbumItem
import app.immichtv.di.SessionServices
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.PanelRow
import app.immichtv.ui.components.TvTextField
import app.immichtv.ui.components.rememberInitialFocus

/**
 * "Create album" as a side panel: a name and an optional description (Select on a field opens the keyboard), then
 * Create or Cancel. The new album goes to [onCreated] (open it from there); other screens are told albums changed.
 * A blank name creates "Unnamed Album", which can be renamed from the album's options.
 */
@Composable
fun CreateAlbumPanel(services: SessionServices, onCreated: (AlbumItem) -> Unit, onCancel: () -> Unit) {
    val scope = rememberCoroutineScope()
    val currentOnCreated by rememberUpdatedState(onCreated)
    val model = remember(services) { CreateAlbumModel(scope, ServicesGateway(services)) { currentOnCreated(it) } }
    CreateAlbumContent(model, onCancel)
}

@Composable
internal fun CreateAlbumContent(model: CreateAlbumModel, onCancel: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val fallbackName = stringResource(R.string.immich_unnamed_album)
    val nameFocus = rememberInitialFocus()
    val descriptionFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    AlbumPanel(stringResource(R.string.immich_create_album)) {
        TvTextField(
            label = stringResource(R.string.immich_album_name),
            value = state.name,
            onValueChange = model::setName,
            placeholder = fallbackName,
            imeAction = ImeAction.Next,
            onImeAction = { descriptionFocus.requestFocus() },
            modifier = Modifier.padding(horizontal = 6.dp).focusRequester(nameFocus),
        )
        TvTextField(
            label = stringResource(R.string.immich_description),
            value = state.description,
            onValueChange = model::setDescription,
            imeAction = ImeAction.Done,
            onImeAction = {
                keyboard?.hide()
                model.create(fallbackName)
            },
            modifier = Modifier.padding(horizontal = 6.dp).focusRequester(descriptionFocus),
        )
        if (state.failed) PanelNote(stringResource(R.string.immich_errors_failed_to_create_album), isError = true)
        PanelRow(
            label = stringResource(R.string.immich_create_album),
            icon = AppIcons.Check,
            detail = if (state.busy) stringResource(R.string.albums_creating) else null,
            onClick = { model.create(fallbackName) },
        )
        PanelRow(label = stringResource(R.string.immich_cancel), icon = AppIcons.Close, onClick = onCancel)
    }
}
