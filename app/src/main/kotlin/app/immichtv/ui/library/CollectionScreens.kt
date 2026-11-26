package app.immichtv.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.immichtv.R
import app.immichtv.ui.albums.AlbumDetailOverlay
import app.immichtv.ui.albums.AlbumHeaderActions
import app.immichtv.ui.albums.rememberAlbumDetailHost
import app.immichtv.core.api.generated.AssetVisibility
import app.immichtv.core.data.AssetPage
import app.immichtv.core.data.AssetSource
import app.immichtv.core.data.ImmichRepository
import app.immichtv.core.data.PagedAssetSource
import app.immichtv.core.data.TagItem
import app.immichtv.core.data.TimelineFilter
import app.immichtv.core.data.TimelineSource
import app.immichtv.core.data.actions.AlbumAssetOrder
import app.immichtv.di.AssetSourceRegistry
import app.immichtv.di.SessionServices
import app.immichtv.ui.common.DetailScaffold
import app.immichtv.ui.common.HeaderAction
import app.immichtv.ui.common.Load
import app.immichtv.ui.common.LoadContent
import app.immichtv.ui.common.countLabel
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.FocusGrid
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.photos.AssetGridContent
import kotlinx.coroutines.CoroutineScope

/** Identifies a photo collection: a library entry, a tag, a folder, an album, a person or a place. */
object Collections {
    const val FAVORITES = "favorites"
    const val RECENT = "recent"
    const val ARCHIVE = "archive"
    const val TRASH = "trash"
    const val TAG = "tag:"
    const val FOLDER = "folder:"
    const val ALBUM = "album:"
    const val PERSON = "person:"
    const val PLACE = "place:"
    const val AREA = "area:"

    /** Builds the [AssetSource] behind [kind] (one of the constants above, with its id appended). */
    fun source(kind: String, repo: ImmichRepository, scope: CoroutineScope): AssetSource {
        val key = "collection:$kind"
        return when {
            kind == FAVORITES -> repo.timeline(key, TimelineFilter.favorites(), scope)
            kind == RECENT -> repo.timeline(key, TimelineFilter.recentlyAdded(), scope)
            kind == ARCHIVE -> repo.timeline(key, TimelineFilter.archive(), scope)
            kind == TRASH -> repo.timeline(key, TimelineFilter.trash(), scope)
            kind.startsWith(TAG) -> repo.timeline(key, TimelineFilter.tag(kind.removePrefix(TAG)), scope)
            kind.startsWith(ALBUM) -> repo.timeline(key, TimelineFilter.album(kind.removePrefix(ALBUM)), scope)
            kind.startsWith(PERSON) -> repo.timeline(key, TimelineFilter.person(kind.removePrefix(PERSON)), scope)
            kind.startsWith(AREA) -> repo.timeline(key, TimelineFilter.area(kind.removePrefix(AREA)), scope)
            kind.startsWith(PLACE) -> repo.assetsInCity(key, kind.removePrefix(PLACE), scope)
            kind.startsWith(FOLDER) -> {
                val path = kind.removePrefix(FOLDER)
                PagedAssetSource(key, scope) { AssetPage(repo.assetsInFolder(path), hasNext = false) }
            }
            else -> error("Unknown collection $kind")
        }
    }
}

/** A titled photo grid for a [Collections] kind (album, person, place, favorites, ...). */
@Composable
fun CollectionScreen(
    title: String,
    emptyText: String,
    source: AssetSource,
    onRetry: () -> Unit,
    services: SessionServices,
    registry: AssetSourceRegistry,
    columns: Int,
    onOpenViewer: (sourceKey: String, index: Int) -> Unit,
    subtitleFallback: String? = null,
    onSlideshow: (() -> Unit)? = null,
    /** The id of the album this screen shows, if it shows one: adds the album's Comments and Options. */
    albumId: String? = null,
    /** The album was deleted (or left): leave the screen. */
    onAlbumGone: () -> Unit = {},
    /** Extra actions at the start of the header row (a person's face and Options, ...). */
    headerActions: (@Composable () -> Unit)? = null,
) {
    val snapshot by source.snapshot.collectAsStateWithLifecycle()
    val album = albumId?.let { rememberAlbumDetailHost(it, services) }
    val loadedAlbum = album?.album?.collectAsStateWithLifecycle()?.value
    // The grid lists the photos the way the album is set up (and follows a change made in its Options).
    val albumOrder = loadedAlbum?.order
    LaunchedEffect(source, albumOrder) {
        if (albumOrder != null) (source as? TimelineSource)?.setNewestFirst(albumOrder == AlbumAssetOrder.NEWEST_FIRST)
    }
    val showSlideshow = onSlideshow != null && snapshot.total > 0
    Box(Modifier.fillMaxSize()) {
        DetailScaffold(
            title = loadedAlbum?.name ?: title,
            subtitle = if (snapshot.total > 0) countLabel(R.plurals.immich_items_count, snapshot.total, snapshot.hasMore) else subtitleFallback,
            actions = if (showSlideshow || album != null || headerActions != null) {
                {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        headerActions?.invoke()
                        if (showSlideshow) HeaderAction(AppIcons.Slideshow, stringResource(R.string.immich_slideshow), onSlideshow!!)
                        if (album != null) AlbumHeaderActions(album)
                    }
                }
            } else {
                null
            },
        ) {
            AssetGridContent(
                source = source,
                media = services.media,
                registry = registry,
                columns = columns,
                onOpenViewer = onOpenViewer,
                onRetry = onRetry,
                emptyText = emptyText,
                services = services,
            )
        }
        if (album != null) AlbumDetailOverlay(album, services, onDeleted = onAlbumGone)
    }
}

/** The tag list: one tile per tag. */
@Composable
fun TagsScreen(state: Load<List<TagItem>>, onRetry: () -> Unit, onOpenTag: (TagItem) -> Unit) {
    DetailScaffold(title = stringResource(R.string.immich_tags)) {
        LoadContent(state, onRetry, stringResource(R.string.error_loading), stringResource(R.string.retry)) { tags ->
            if (tags.isEmpty()) {
                MessageState(stringResource(R.string.immich_nothing_here_yet), Modifier)
            } else {
                FocusGrid(items = tags, keyOf = { it.id }, columns = 4) { tag, focus ->
                    NavTile(label = tag.value, icon = AppIcons.Label, modifier = focus, onClick = { onOpenTag(tag) })
                }
            }
        }
    }
}

private data class FolderEntry(val key: String, val label: String, val isPhotosHere: Boolean)

/**
 * Folder browser: the library's folder paths form a tree; this shows the sub-folders of [path]
 * (empty = the root) plus a tile that opens the photos stored directly in [path].
 */
@Composable
fun FoldersScreen(
    path: String,
    state: Load<List<String>>,
    onRetry: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenFolderPhotos: (String) -> Unit,
) {
    val title = path.trimEnd('/').substringAfterLast('/').ifEmpty { stringResource(R.string.immich_folders) }
    val photosLabel = stringResource(R.string.immich_photos)
    DetailScaffold(title = title, subtitle = path.ifEmpty { null }) {
        LoadContent(state, onRetry, stringResource(R.string.error_loading), stringResource(R.string.retry)) { all ->
            val entries = remember(all, path, photosLabel) {
                val folders = FolderTree.children(all, path).map { FolderEntry(it, it, isPhotosHere = false) }
                if (path.isEmpty()) folders else listOf(FolderEntry("", photosLabel, isPhotosHere = true)) + folders
            }
            if (entries.isEmpty()) {
                MessageState(stringResource(R.string.immich_nothing_here_yet), Modifier)
            } else {
                FocusGrid(items = entries, keyOf = { if (it.isPhotosHere) "\u0000photos" else it.key }, columns = 4) { entry, focus ->
                    NavTile(
                        label = entry.label,
                        icon = if (entry.isPhotosHere) AppIcons.Photo else AppIcons.Folder,
                        modifier = focus,
                        onClick = {
                            when {
                                entry.isPhotosHere -> onOpenFolderPhotos(path)
                                path.isEmpty() -> onOpenFolder(entry.key)
                                else -> onOpenFolder("$path/${entry.key}")
                            }
                        },
                    )
                }
            }
        }
    }
}

/** Pure helper turning Immich's flat list of folder paths into one tree level at a time. */
object FolderTree {
    /**
     * Names of the direct sub-folders of [parent] ("" = root), sorted case-insensitively. Folders that differ only
     * by case are different folders on the server, so both are listed (the case-sensitive order breaks the tie).
     */
    fun children(allPaths: List<String>, parent: String): List<String> {
        val parentSegments = parent.split('/').filter { it.isNotEmpty() }
        val result = java.util.TreeSet<String>(
            Comparator { a, b -> String.CASE_INSENSITIVE_ORDER.compare(a, b).takeIf { it != 0 } ?: a.compareTo(b) },
        )
        for (p in allPaths) {
            val segments = p.split('/').filter { it.isNotEmpty() }
            if (segments.size <= parentSegments.size) continue
            var matches = true
            for (i in parentSegments.indices) {
                if (segments[i] != parentSegments[i]) {
                    matches = false
                    break
                }
            }
            if (matches) result.add(segments[parentSegments.size])
        }
        return result.toList()
    }
}
