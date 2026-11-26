package app.immichtv.ui.albums

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.immichtv.R
import app.immichtv.core.data.AlbumItem
import app.immichtv.di.SessionServices
import app.immichtv.ui.common.HeaderAction
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.PanelOverlay
import kotlinx.coroutines.CancellationException

/**
 * What an album's detail screen needs to host the album panels: the loaded album ([album], for the title) and the two
 * focus targets the panels hand focus back to. Get one with [rememberAlbumDetailHost], put [AlbumHeaderActions] in the
 * screen's header and [AlbumDetailOverlay] over the screen.
 */
@Stable
class AlbumDetailHost internal constructor(
    internal val viewModel: AlbumDetailViewModel,
    internal val commentsFocus: FocusRequester,
    internal val optionsFocus: FocusRequester,
) {
    /** Null until the album has been read from the server; follows renames made in the options panel. */
    val album get() = viewModel.album
}

/** The host of the album with [albumId]; it lives as long as the screen's back stack entry. */
@Composable
fun rememberAlbumDetailHost(albumId: String, services: SessionServices): AlbumDetailHost {
    val viewModel: AlbumDetailViewModel = viewModel(
        key = "album-detail:$albumId",
        factory = viewModelFactory { initializer { AlbumDetailViewModel(albumId, ServicesGateway(services)) } },
    )
    return remember(viewModel) { AlbumDetailHost(viewModel, FocusRequester(), FocusRequester()) }
}

/** The "Comments" (when the album has them) and "Options" actions for the header of an album's detail screen. */
@Composable
fun AlbumHeaderActions(host: AlbumDetailHost, modifier: Modifier = Modifier) {
    val album by host.viewModel.album.collectAsStateWithLifecycle()
    val loaded = album ?: return
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (loaded.hasActivity) {
            HeaderAction(
                icon = AlbumIcons.Comment,
                label = stringResource(R.string.albums_comments),
                onClick = { host.viewModel.open(AlbumDetailPanel.COMMENTS) },
                modifier = Modifier.focusRequester(host.commentsFocus),
            )
        }
        HeaderAction(
            icon = AppIcons.MoreVert,
            label = stringResource(R.string.immich_options),
            onClick = { host.viewModel.open(AlbumDetailPanel.OPTIONS) },
            modifier = Modifier.focusRequester(host.optionsFocus),
        )
    }
}

/**
 * The options and comments panels of an album, sliding in over its screen (put it last in a `Box` that fills the
 * screen). Back closes them and focus returns to the header action that opened them.
 *
 * @param onDeleted the album was deleted or left: close the screen.
 */
@Composable
fun AlbumDetailOverlay(host: AlbumDetailHost, services: SessionServices, onDeleted: () -> Unit) {
    AlbumDetailOverlayContent(host) { album, start, onClose, onAlbumGone, onChanged ->
        AlbumOptionsPanel(
            album = album,
            services = services,
            onClose = onClose,
            onDeleted = {
                onAlbumGone()
                onDeleted()
            },
            onChanged = onChanged,
            start = start,
        )
    }
}

/** The overlay without its dependency on the session: [panel] draws the options panel for the loaded album. */
@Composable
internal fun AlbumDetailOverlayContent(
    host: AlbumDetailHost,
    panel: @Composable (
        album: AlbumItem,
        start: AlbumOptionsPage,
        onClose: () -> Unit,
        onAlbumGone: () -> Unit,
        onChanged: (AlbumItem) -> Unit,
    ) -> Unit,
) {
    val viewModel = host.viewModel
    val open by viewModel.panel.collectAsStateWithLifecycle()
    val album by viewModel.album.collectAsStateWithLifecycle()
    // The panel sliding out keeps its content, and focus goes back to the action that opened it.
    var shown by remember { mutableStateOf(AlbumDetailPanel.OPTIONS) }
    if (open != AlbumDetailPanel.NONE) shown = open
    PanelOverlay(
        visible = open != AlbumDetailPanel.NONE && album != null,
        onDismiss = viewModel::closePanel,
        returnFocusTo = if (shown == AlbumDetailPanel.COMMENTS) host.commentsFocus else host.optionsFocus,
    ) {
        album?.let { current ->
            panel(
                current,
                if (shown == AlbumDetailPanel.COMMENTS) AlbumOptionsPage.Comments else AlbumOptionsPage.Menu,
                viewModel::closePanel,
                viewModel::closePanel,
                viewModel::onAlbumChanged,
            )
        }
    }
}

/** What the viewer may offer for photos shown inside an album the user looks at. */
@Immutable
data class AlbumViewerOptions(
    /** Comments and likes work on this album (it is shared and its owner switched them on). */
    val comments: Boolean = false,
    /** The user owns the album and may therefore choose its cover. */
    val setCover: Boolean = false,
) {
    companion object {
        fun of(album: AlbumItem, userId: String) = AlbumViewerOptions(comments = album.hasActivity, setCover = album.ownerId == userId)
    }
}

/**
 * What the viewer can offer for photos of [albumId] (null outside an album: nothing). It is read from the server once;
 * until then nothing is offered.
 */
@Composable
fun rememberAlbumViewerOptions(albumId: String?, services: SessionServices): AlbumViewerOptions {
    var options by remember(albumId) { mutableStateOf(AlbumViewerOptions()) }
    LaunchedEffect(albumId, services) {
        if (albumId == null) return@LaunchedEffect
        try {
            options = AlbumViewerOptions.of(services.repository.album(albumId), services.client.session.userId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Nothing is offered when the album cannot be read.
        }
    }
    return options
}
