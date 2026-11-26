package app.immichtv.ui.albums

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.immichtv.R
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.media.MediaUrls
import app.immichtv.di.SessionServices
import app.immichtv.ui.common.Load
import app.immichtv.ui.common.LoadContent
import app.immichtv.ui.common.countLabel
import app.immichtv.ui.components.FocusGrid
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.components.PanelOverlay
import app.immichtv.ui.components.TopLevelScaffold
import app.immichtv.ui.components.TopTab
import app.immichtv.ui.components.requestFocusWhenReady
import app.immichtv.ui.theme.Dimens

private enum class AlbumsPanel { NONE, CREATE, SORT }

/**
 * The Albums tab: a row of controls (create an album, filter all / mine / shared with me, sort) over a grid of album
 * covers. The grid takes focus first (or gives it back to the album the user came from); the controls are one Up away.
 *
 * @param state the albums as loaded (unsorted: sorting and filtering happen here, remembered in [preferences]).
 * @param services lets the user create albums and tells which albums are theirs (filter, "shared by" labels). Without
 *   it the tab can only sort.
 * @param onAlbumCreated receives the album the Create panel made; open it from there.
 */
@Composable
fun AlbumsScreen(
    state: Load<List<AlbumItem>>,
    media: MediaUrls,
    onRetry: () -> Unit,
    onTab: (TopTab) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
    services: SessionServices? = null,
    onAlbumCreated: (AlbumItem) -> Unit = {},
    preferences: AlbumListPreferences = rememberAlbumListPreferences(),
    /** False in the view-only build: no Create button (the album filter and "shared by" labels stay). */
    canCreate: Boolean = true,
) {
    AlbumsContent(
        state = state,
        media = media,
        userId = services?.client?.session?.userId,
        onRetry = onRetry,
        onTab = onTab,
        onSearch = onSearch,
        onSettings = onSettings,
        onOpenAlbum = onOpenAlbum,
        preferences = preferences,
        createPanel = services?.takeIf { canCreate }?.let { s ->
            { onCreated, onCancel -> CreateAlbumPanel(s, onCreated, onCancel) }
        },
        onAlbumCreated = onAlbumCreated,
    )
}

/**
 * The Albums tab without its dependencies on the session: [userId] says which albums are the user's (null: unknown, so
 * no filter and no "shared by" labels) and [createPanel] draws the Create panel (null: albums cannot be created).
 */
@Composable
internal fun AlbumsContent(
    state: Load<List<AlbumItem>>,
    media: MediaUrls,
    userId: String?,
    onRetry: () -> Unit,
    onTab: (TopTab) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
    preferences: AlbumListPreferences,
    createPanel: (@Composable (onCreated: (AlbumItem) -> Unit, onCancel: () -> Unit) -> Unit)?,
    onAlbumCreated: (AlbumItem) -> Unit,
) {
    val sort by preferences.sort.collectAsStateWithLifecycle()
    val storedFilter by preferences.filter.collectAsStateWithLifecycle()
    val filter = if (userId == null) AlbumFilter.ALL else storedFilter
    val albums = (state as? Load.Loaded)?.value
    val visible = remember(albums, sort, filter, userId) { albums?.let { AlbumListOptions.apply(it, filter, sort, userId.orEmpty()) } }

    var panel by remember { mutableStateOf(AlbumsPanel.NONE) }
    // The panel sliding out keeps its content, and focus goes back to the control that opened it.
    var shownPanel by remember { mutableStateOf(AlbumsPanel.SORT) }
    if (panel != AlbumsPanel.NONE) shownPanel = panel
    val createFocus = remember { FocusRequester() }
    val sortFocus = remember { FocusRequester() }

    Box(Modifier.fillMaxSize()) {
        TopLevelScaffold(
            selected = TopTab.Albums,
            onTab = onTab,
            onSearch = onSearch,
            onSettings = onSettings,
            trailingText = visible?.takeIf { it.isNotEmpty() }?.let { countLabel(R.plurals.immich_albums_count, it.size) },
        ) {
            if (albums != null) {
                AlbumControls(
                    filter = filter,
                    sort = sort,
                    canCreate = createPanel != null,
                    canFilter = userId != null,
                    onFilter = preferences::setFilter,
                    onCreate = { panel = AlbumsPanel.CREATE },
                    onSort = { panel = AlbumsPanel.SORT },
                    createFocus = createFocus,
                    sortFocus = sortFocus,
                )
            }
            LoadContent(state, onRetry, stringResource(R.string.error_loading), stringResource(R.string.retry)) { list ->
                if (list.isEmpty()) {
                    // Nothing to focus but the way to make the first album.
                    if (createPanel != null) LaunchedEffect(Unit) { createFocus.requestFocusWhenReady() }
                    MessageState(stringResource(R.string.immich_no_albums_yet), Modifier.fillMaxSize())
                } else {
                    // The grid stays composed when a filter leaves nothing, so that it does not take focus back from the
                    // filter the user just picked when the list reappears.
                    Box(Modifier.fillMaxSize()) {
                        FocusGrid(
                            items = visible.orEmpty(),
                            keyOf = { it.id },
                            columns = 5,
                            verticalSpacing = 12.dp,
                            contentPadding = PaddingValues(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 10.dp),
                        ) { album, focus ->
                            AlbumTile(album = album, media = media, userId = userId, onClick = { onOpenAlbum(album) }, modifier = focus)
                        }
                        if (visible.isNullOrEmpty()) MessageState(stringResource(R.string.immich_no_albums_found), Modifier.fillMaxSize())
                    }
                }
            }
        }

        PanelOverlay(
            visible = panel != AlbumsPanel.NONE,
            onDismiss = { panel = AlbumsPanel.NONE },
            returnFocusTo = if (shownPanel == AlbumsPanel.CREATE) createFocus else sortFocus,
        ) {
            when (shownPanel) {
                AlbumsPanel.CREATE -> createPanel?.invoke(
                    { created ->
                        panel = AlbumsPanel.NONE
                        onAlbumCreated(created)
                    },
                    { panel = AlbumsPanel.NONE },
                )
                AlbumsPanel.SORT -> SortPanel(sort = sort, onSelect = preferences::setSort, onClose = { panel = AlbumsPanel.NONE })
                AlbumsPanel.NONE -> Unit
            }
        }
    }
}
