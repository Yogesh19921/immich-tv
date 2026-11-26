package app.immichtv.ui.home

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.immichtv.R
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.PlaceItem
import app.immichtv.core.data.StaticAssetSource
import app.immichtv.core.data.MemoryItem
import app.immichtv.core.media.ImageSize
import app.immichtv.di.AssetSourceRegistry
import app.immichtv.di.SessionServices
import app.immichtv.ui.components.AlbumCard
import app.immichtv.ui.components.ContentRow
import app.immichtv.ui.components.HeroBackdrop
import app.immichtv.ui.components.ImageCard
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.components.PersonCard
import app.immichtv.ui.components.TopLevelScaffold
import app.immichtv.ui.components.TopTab
import app.immichtv.ui.components.ViewAllCard
import app.immichtv.ui.components.requestFocusWhenReady
import kotlinx.coroutines.delay

private const val PHOTO_W = 150
private const val MEMORY_W = 236

/**
 * The home screen (Amazon Photos style): a faded hero picture of whatever is focused, then rows —
 * Memories, Photos, Albums, People, Places and Favorites — each with a "View All" lead card where it
 * makes sense. Focus returns to the card you left when you come back.
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    services: SessionServices,
    registry: AssetSourceRegistry,
    onTab: (TopTab) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onOpenViewer: (sourceKey: String, index: Int) -> Unit,
    onPlayMemory: (sourceKey: String) -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
    onOpenPerson: (PersonItem) -> Unit,
    onOpenPlace: (PlaceItem) -> Unit,
    onSlideshow: (() -> Unit)? = null,
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val timeline by services.mainTimeline.timeline.collectAsStateWithLifecycle()
    val media = services.media
    val memory = viewModel.focusMemory

    LaunchedEffect(timeline.total) {
        if (timeline.total > 0) services.mainTimeline.ensure(0, HomeViewModel.ROW_ITEMS)
    }

    // The hero follows focus, debounced so scrolling through a row does not thrash image loads.
    var pendingHero by remember { mutableStateOf<String?>(null) }
    var heroUrl by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingHero) {
        delay(220)
        heroUrl = pendingHero
    }

    // Focus: restore the previously focused card, else start on the first row.
    val restoreFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val hasMemories = ui.memories.isNotEmpty()
    // Nothing to show at all: the server is unreachable, still loading, or the library is empty.
    val nothingToShow = !hasMemories && timeline.total == 0 && ui.albums.isEmpty() && ui.people.isEmpty() &&
        ui.places.isEmpty() && ui.favorites.isEmpty()
    LaunchedEffect(Unit) {
        delay(450)
        val target = if (memory.rowId != null) restoreFocus else firstFocus
        runCatching { target.requestFocus() }
    }
    LaunchedEffect(nothingToShow, timeline.error) {
        if (nothingToShow && timeline.error != null) retryFocus.requestFocusWhenReady()
    }

    fun focusModifier(rowId: String, key: String, isFirstRow: Boolean, isFirstItem: Boolean): Modifier = when {
        memory.rowId == rowId && memory.key == key -> Modifier.focusRequester(restoreFocus)
        isFirstRow && isFirstItem -> Modifier.focusRequester(firstFocus)
        else -> Modifier
    }

    fun noteFocus(rowId: String, key: String, hero: String?) {
        memory.rowId = rowId
        memory.key = key
        if (hero != null) pendingHero = hero
    }

    TopLevelScaffold(
        selected = TopTab.Home,
        onTab = onTab,
        onSearch = onSearch,
        onSettings = onSettings,
        onSlideshow = onSlideshow,
        background = { HeroBackdrop(heroUrl) },
    ) {
        if (nothingToShow) {
            when {
                timeline.error != null -> MessageState(
                    message = stringResource(R.string.error_loading),
                    modifier = Modifier.fillMaxSize(),
                    actionLabel = stringResource(R.string.retry),
                    onAction = {
                        services.refreshTimeline()
                        viewModel.load()
                    },
                    actionFocus = retryFocus,
                )
                timeline.loading -> LoadingState(Modifier.fillMaxSize())
                else -> MessageState(stringResource(R.string.photos_empty), Modifier.fillMaxSize())
            }
            return@TopLevelScaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (hasMemories) {
                item(key = "memories") {
                    ContentRow(title = stringResource(R.string.immich_memories)) {
                        items(ui.memories, key = { it.id }) { memoryItem ->
                            val cover = memoryItem.assets.first()
                            val url = media.thumbnail(cover.id, ImageSize.THUMBNAIL)
                            ImageCard(
                                imageUrl = url,
                                thumbHash = cover.thumbHash,
                                width = MEMORY_W.dp,
                                aspect = 16f / 9f,
                                caption = memoryItem.year.toString(),
                                captionSize = 26,
                                modifier = focusModifier("memories", memoryItem.id, isFirstRow = true, isFirstItem = memoryItem.id == ui.memories.first().id),
                                onFocus = { noteFocus("memories", memoryItem.id, url) },
                                onClick = { playMemory(memoryItem, viewModel, registry, onPlayMemory) },
                            )
                        }
                    }
                }
            }

            if (timeline.total > 0) {
                item(key = "photos") {
                    val shown = minOf(timeline.total, HomeViewModel.ROW_ITEMS)
                    ContentRow(title = stringResource(R.string.immich_photos)) {
                        item(key = "view-all") {
                            ViewAllCard(
                                label = stringResource(R.string.immich_view_all),
                                detail = pluralStringResource(R.plurals.immich_items_count, timeline.total, timeline.total),
                                width = PHOTO_W.dp,
                                aspect = 4f / 3f,
                                modifier = focusModifier("photos", "view-all", isFirstRow = !hasMemories, isFirstItem = true),
                                onFocus = { noteFocus("photos", "view-all", null) },
                                onClick = { onTab(TopTab.Photos) },
                            )
                        }
                        items(shown, key = { "p$it" }) { index ->
                            val asset = timeline.itemAt(index)
                            val url = asset?.let { media.thumbnail(it.id, ImageSize.THUMBNAIL) }
                            ImageCard(
                                imageUrl = url,
                                thumbHash = asset?.thumbHash,
                                width = PHOTO_W.dp,
                                aspect = 4f / 3f,
                                modifier = focusModifier("photos", "p$index", isFirstRow = false, isFirstItem = false),
                                onFocus = { noteFocus("photos", "p$index", url) },
                                onClick = { onOpenViewer(services.mainTimeline.key, index) },
                            )
                        }
                    }
                }
            }

            if (ui.albums.isNotEmpty()) {
                item(key = "albums") {
                    ContentRow(title = stringResource(R.string.immich_albums)) {
                        item(key = "view-all") {
                            ViewAllCard(
                                label = stringResource(R.string.immich_view_all),
                                detail = pluralStringResource(R.plurals.immich_albums_count, ui.albums.size, ui.albums.size),
                                width = 168.dp,
                                aspect = 4f / 3f,
                                modifier = focusModifier("albums", "view-all", false, false),
                                onFocus = { noteFocus("albums", "view-all", null) },
                                onClick = { onTab(TopTab.Albums) },
                            )
                        }
                        items(ui.albums.take(30), key = { it.id }) { album ->
                            val cover = album.coverAssetId?.let { media.thumbnail(it, ImageSize.THUMBNAIL) }
                            AlbumCard(
                                coverUrl = cover,
                                name = album.name,
                                countText = pluralStringResource(R.plurals.immich_items_count, album.assetCount, album.assetCount),
                                modifier = focusModifier("albums", album.id, false, false),
                                onFocus = { noteFocus("albums", album.id, cover) },
                                onClick = { onOpenAlbum(album) },
                            )
                        }
                    }
                }
            }

            if (ui.people.isNotEmpty()) {
                item(key = "people") {
                    ContentRow(title = stringResource(R.string.immich_people)) {
                        items(ui.people, key = { it.id }) { person ->
                            PersonCard(
                                faceUrl = media.personThumbnail(person.id),
                                name = person.name.ifBlank { stringResource(R.string.immich_unknown) },
                                modifier = focusModifier("people", person.id, false, false),
                                onFocus = { noteFocus("people", person.id, null) },
                                onClick = { onOpenPerson(person) },
                            )
                        }
                    }
                }
            }

            if (ui.places.isNotEmpty()) {
                item(key = "places") {
                    ContentRow(title = stringResource(R.string.immich_places)) {
                        items(ui.places, key = { it.city }) { place ->
                            val url = media.thumbnail(place.cover.id, ImageSize.THUMBNAIL)
                            ImageCard(
                                imageUrl = url,
                                thumbHash = place.cover.thumbHash,
                                width = 170.dp,
                                aspect = 4f / 3f,
                                caption = place.city,
                                subCaption = place.country,
                                modifier = focusModifier("places", place.city, false, false),
                                onFocus = { noteFocus("places", place.city, url) },
                                onClick = { onOpenPlace(place) },
                            )
                        }
                    }
                }
            }

            if (ui.favorites.isNotEmpty()) {
                item(key = "favorites") {
                    ContentRow(title = stringResource(R.string.immich_favorites)) {
                        items(ui.favorites.size, key = { "f$it" }) { index ->
                            val asset = ui.favorites[index]
                            val url = media.thumbnail(asset.id, ImageSize.THUMBNAIL)
                            ImageCard(
                                imageUrl = url,
                                thumbHash = asset.thumbHash,
                                width = PHOTO_W.dp,
                                aspect = 4f / 3f,
                                modifier = focusModifier("favorites", "f$index", false, false),
                                onFocus = { noteFocus("favorites", "f$index", url) },
                                onClick = {
                                    registry.put(StaticAssetSource(FAVORITES_KEY, ui.favorites))
                                    onOpenViewer(FAVORITES_KEY, index)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val FAVORITES_KEY = "home:favorites"

/** Plays a memory as an auto-advancing story (the slideshow over the memory's photos) and marks it as seen. */
private fun playMemory(
    memory: MemoryItem,
    viewModel: HomeViewModel,
    registry: AssetSourceRegistry,
    onPlayMemory: (sourceKey: String) -> Unit,
) {
    val key = "memory:${memory.id}"
    registry.put(StaticAssetSource(key, memory.assets))
    viewModel.markMemorySeen(memory.id)
    onPlayMemory(key)
}
