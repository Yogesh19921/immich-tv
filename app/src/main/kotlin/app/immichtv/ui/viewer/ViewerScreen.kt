package app.immichtv.ui.viewer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.immichtv.BuildConfig
import app.immichtv.R
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.AssetItem
import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.TagItem
import app.immichtv.core.media.ImageSize
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.common.Formatters
import app.immichtv.ui.albums.AlbumIcons
import app.immichtv.ui.albums.AssetActivityPanel
import app.immichtv.ui.people.FaceEditorHost
import app.immichtv.ui.people.PeopleIcons
import app.immichtv.ui.people.PersonPhotoPanel
import app.immichtv.ui.people.personIdOfSourceKey
import app.immichtv.ui.components.ActionListPanel
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.ConfirmPanel
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.PanelAction
import app.immichtv.ui.components.requestFocusWhenReady
import app.immichtv.ui.theme.ImmichColors
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val CHROME_HIDE_MS = 3_500L
private const val TOAST_MS = 2_600L

/**
 * Full-screen viewer (Amazon Photos style): a pure black letterbox that pages through the assets of
 * the view model's source. Left/Right pages, Select plays a video or zooms a photo (2x, 3x, back to fit; the
 * arrows then pan), Up (or Menu) opens the Options panel, Down opens the Info panel, Back resets the zoom, closes
 * a panel and then the viewer.
 */
@Composable
fun ViewerScreen(
    viewModel: ViewerViewModel,
    media: MediaUrls,
    startIndex: Int,
    fullQuality: Boolean,
    onIndexChanged: (Int) -> Unit,
    /** Plays a video; [vertical] tells the player the video is taller than wide (it then draws into a TextureView). */
    onPlayVideo: (assetId: String, vertical: Boolean) -> Unit,
    onOpenPerson: (PersonItem) -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
    onClose: () -> Unit,
    onStartSlideshow: ((index: Int) -> Unit)? = null,
    onOpenSource: (sourceKey: String, index: Int) -> Unit = { _, _ -> },
    onShowOnMap: ((latitude: Double, longitude: Double) -> Unit)? = null,
) {
    val source = viewModel.source
    val snapshot by source.snapshot.collectAsStateWithLifecycle()
    val panel by viewModel.panel.collectAsStateWithLifecycle()
    val info by viewModel.info.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val pagerState = rememberPagerState(initialPage = startIndex.coerceIn(0, (snapshot.total - 1).coerceAtLeast(0))) { snapshot.total }
    val rootFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    var chromeVisible by remember { mutableStateOf(true) }
    var chromeTick by remember { mutableIntStateOf(0) }
    var toast by remember { mutableStateOf<UiText?>(null) }
    // The panel being animated out must keep its content, so remember the last one that was open.
    var shownPanel by remember { mutableStateOf<ViewerPanel>(ViewerPanel.None) }
    if (panel != ViewerPanel.None) shownPanel = panel

    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(0f to 0f) }
    val zoomed = zoom > 1f

    val current = snapshot.itemAt(pagerState.currentPage)

    LaunchedEffect(pagerState, source) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            source.ensure(page - 4, page + 4)
            onIndexChanged(page)
            // A new photo starts fitted, and its date and place show for a moment.
            zoom = 1f
            pan = 0f to 0f
            chromeVisible = true
            chromeTick++
        }
    }
    LaunchedEffect(snapshot.total, snapshot.loading) {
        if (snapshot.total == 0 && !snapshot.loading) onClose()
    }
    LaunchedEffect(chromeVisible, chromeTick, panel) {
        if (chromeVisible && panel == ViewerPanel.None) {
            delay(CHROME_HIDE_MS)
            chromeVisible = false
        }
    }
    LaunchedEffect(panel) {
        if (panel == ViewerPanel.None) rootFocus.requestFocusWhenReady()
    }
    LaunchedEffect(viewModel) {
        viewModel.messages.collectLatest {
            toast = it
            delay(TOAST_MS)
            toast = null
        }
    }

    // Photos from the locked folder must not stay on screen once the app goes to the background (it locks itself then).
    if (viewModel.context == ViewerContext.Locked) {
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { onClose() }
    }

    BackHandler(enabled = panel != ViewerPanel.None || zoomed) {
        when {
            panel == ViewerPanel.NewAlbum -> viewModel.showPanel(ViewerPanel.AlbumPicker)
            panel == ViewerPanel.NewTag -> viewModel.showPanel(ViewerPanel.Tags)
            panel != ViewerPanel.None -> viewModel.closePanel()
            else -> {
                zoom = 1f
                pan = 0f to 0f
            }
        }
    }

    fun openInfo(item: AssetItem) {
        viewModel.loadInfo(item.id)
        viewModel.showPanel(ViewerPanel.Info)
    }

    fun zoomStep(item: AssetItem) {
        val next = ZoomMath.nextLevel(zoom)
        zoom = next
        val limit = ZoomMath.maxOffset(viewport.width.toFloat(), viewport.height.toFloat(), item.ratio, next)
        pan = ZoomMath.pan(pan, 0f, 0f, limit)
        if (next > 1f && zoom == next && !zoomed) {
            toast = UiText(R.string.viewer_zoom_hint)
            scope.launch {
                delay(TOAST_MS)
                toast = null
            }
        }
    }

    fun panBy(item: AssetItem, dx: Float, dy: Float) {
        val limit = ZoomMath.maxOffset(viewport.width.toFloat(), viewport.height.toFloat(), item.ratio, zoom)
        pan = ZoomMath.pan(pan, dx, dy, limit)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { viewport = it }
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (panel != ViewerPanel.None || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val page = pagerState.currentPage
                if (zoomed && current != null) {
                    val stepX = ZoomMath.step(viewport.width.toFloat())
                    val stepY = ZoomMath.step(viewport.height.toFloat())
                    when (event.key) {
                        Key.DirectionLeft -> { panBy(current, stepX, 0f); return@onPreviewKeyEvent true }
                        Key.DirectionRight -> { panBy(current, -stepX, 0f); return@onPreviewKeyEvent true }
                        Key.DirectionUp -> { panBy(current, 0f, stepY); return@onPreviewKeyEvent true }
                        Key.DirectionDown -> { panBy(current, 0f, -stepY); return@onPreviewKeyEvent true }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { zoomStep(current); return@onPreviewKeyEvent true }
                        else -> Unit
                    }
                }
                when (event.key) {
                    Key.DirectionLeft -> {
                        if (page > 0) scope.launch { pagerState.animateScrollToPage(page - 1) }
                        true
                    }
                    Key.DirectionRight -> {
                        if (page < snapshot.total - 1) scope.launch { pagerState.animateScrollToPage(page + 1) }
                        true
                    }
                    Key.DirectionUp, Key.Menu -> {
                        if (current != null) viewModel.showPanel(ViewerPanel.Options)
                        true
                    }
                    Key.DirectionDown -> {
                        if (current != null) openInfo(current)
                        true
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        when {
                            current == null -> Unit
                            current.isVideo -> onPlayVideo(current.id, current.isVertical)
                            else -> zoomStep(current)
                        }
                        true
                    }
                    Key.MediaPlayPause, Key.MediaPlay -> {
                        when {
                            current?.isVideo == true -> onPlayVideo(current.id, current.isVertical)
                            onStartSlideshow != null -> onStartSlideshow(page)
                            else -> return@onPreviewKeyEvent false
                        }
                        true
                    }
                    else -> false
                }
            },
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
            key = { it },
        ) { page ->
            val item = snapshot.itemAt(page)
            if (item == null) {
                LoadingState(Modifier.fillMaxSize())
            } else {
                val isCurrent = page == pagerState.currentPage
                AssetPage(
                    item = item,
                    media = media,
                    size = if (fullQuality || (isCurrent && zoomed)) ImageSize.FULLSIZE else ImageSize.PREVIEW,
                    zoom = if (isCurrent) zoom else 1f,
                    pan = if (isCurrent) pan else (0f to 0f),
                )
            }
        }

        AnimatedVisibility(
            visible = chromeVisible && panel == ViewerPanel.None && current != null && !zoomed,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(240)),
            modifier = Modifier.align(Alignment.TopStart),
        ) {
            if (current != null) TopChrome(current, pagerState.currentPage, snapshot.total, snapshot.hasMore)
        }

        AnimatedVisibility(
            visible = panel != ViewerPanel.None && panel != ViewerPanel.EditFaces,
            enter = slideInHorizontally(tween(180)) { it / 2 } + fadeIn(tween(180)),
            exit = slideOutHorizontally(tween(140)) { it / 2 } + fadeOut(tween(140)),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            PanelHost(
                panel = shownPanel,
                item = current,
                viewModel = viewModel,
                media = media,
                info = info,
                albums = albums,
                tags = tags,
                onOpenInfo = ::openInfo,
                onPlayVideo = onPlayVideo,
                onOpenPerson = onOpenPerson,
                onOpenAlbum = onOpenAlbum,
                onStartSlideshow = onStartSlideshow?.let { start -> { start(pagerState.currentPage) } },
                onViewStack = { item -> viewModel.viewStack(item) { key -> onOpenSource(key, 0) } },
                onShowOnMap = onShowOnMap,
            )
        }

        // The face editor uses the whole screen (it draws the face frames over the photo), so it is not a side panel.
        if (panel == ViewerPanel.EditFaces && current != null) {
            FaceEditorHost(current.id, viewModel.services, onClose = viewModel::closePanel, modifier = Modifier.fillMaxSize())
        }

        toast?.let { message ->
            Box(modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp)) {
                Text(
                    text = message.resolve(),
                    fontSize = 16.sp,
                    color = ImmichColors.TextPrimary,
                    modifier = Modifier
                        .background(Color(0xE61A2130), RoundedCornerShape(24.dp))
                        .padding(horizontal = 22.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun PanelHost(
    panel: ViewerPanel,
    item: AssetItem?,
    viewModel: ViewerViewModel,
    media: MediaUrls,
    info: app.immichtv.ui.common.Load<ViewerViewModel.InfoState>,
    albums: app.immichtv.ui.common.Load<List<AlbumItem>>,
    tags: app.immichtv.ui.common.Load<List<TagItem>>,
    onOpenInfo: (AssetItem) -> Unit,
    onPlayVideo: (String, Boolean) -> Unit,
    onOpenPerson: (PersonItem) -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
    onStartSlideshow: (() -> Unit)?,
    onViewStack: (AssetItem) -> Unit,
    onShowOnMap: ((latitude: Double, longitude: Double) -> Unit)?,
) {
    if (item == null) return
    val loadedInfo = (info as? app.immichtv.ui.common.Load.Loaded)?.value
    when (panel) {
        ViewerPanel.None -> Unit
        ViewerPanel.Options -> ActionListPanel(
            title = stringResource(R.string.viewer_options),
            actions = buildOptions(item, viewModel, onOpenInfo, onPlayVideo, onStartSlideshow, onViewStack),
        )
        ViewerPanel.Info -> InfoPanel(
            state = info,
            media = media,
            onRetry = { viewModel.loadInfo(item.id) },
            onOpenPerson = onOpenPerson,
            onOpenAlbum = onOpenAlbum,
            onShowOnMap = onShowOnMap,
            onEditFaces = if (BuildConfig.MANAGE_ENABLED && viewModel.services.capabilities.value.facialRecognition && !item.isVideo) {
                { viewModel.showPanel(ViewerPanel.EditFaces) }
            } else {
                null
            },
        )
        ViewerPanel.AlbumPicker -> {
            LaunchedEffect(Unit) { viewModel.loadAlbums() }
            AlbumPickerPanel(
                state = albums,
                media = media,
                onPick = { viewModel.addToAlbum(item, it) },
                onNewAlbum = { viewModel.showPanel(ViewerPanel.NewAlbum) },
                onRetry = viewModel::loadAlbums,
            )
        }
        ViewerPanel.NewAlbum -> NewAlbumPanel(
            onCreate = { viewModel.addToNewAlbum(item, it) },
            onCancel = { viewModel.showPanel(ViewerPanel.AlbumPicker) },
        )
        ViewerPanel.Tags -> TagsPanel(
            allTags = tags,
            photoTags = loadedInfo?.details?.tags.orEmpty(),
            onToggle = { tag, tagged -> viewModel.toggleTag(item, tag, tagged) },
            onNewTag = { viewModel.showPanel(ViewerPanel.NewTag) },
            onRetry = viewModel::loadTags,
        )
        ViewerPanel.NewTag -> NewTagPanel(
            onCreate = { viewModel.addNewTag(item, it) },
            onCancel = { viewModel.showPanel(ViewerPanel.Tags) },
        )
        ViewerPanel.Description -> {
            // Re-created when the details arrive so the field starts with the current description.
            androidx.compose.runtime.key(loadedInfo?.details?.description) {
                DescriptionPanel(
                    initial = loadedInfo?.details?.description.orEmpty(),
                    onSave = { viewModel.saveDescription(item, it) },
                    onCancel = viewModel::closePanel,
                )
            }
        }
        ViewerPanel.Comments -> (viewModel.context as? ViewerContext.Album)?.let {
            AssetActivityPanel(it.albumId, item.id, viewModel.services)
        }
        ViewerPanel.EditFaces -> Unit
        ViewerPanel.PersonPhoto -> PersonPhotoPanel(
            assetId = item.id,
            services = viewModel.services,
            onClose = viewModel::closePanel,
            preferredPersonId = personIdOfSourceKey(viewModel.sourceKey),
        )
        is ViewerPanel.Confirm -> {
            val (message, label) = when (panel.action) {
                ConfirmAction.TRASH -> stringResource(if (viewModel.trashEnabled) R.string.viewer_confirm_trash else R.string.viewer_confirm_trash_permanent) to stringResource(R.string.immich_delete)
                ConfirmAction.DELETE_PERMANENTLY -> stringResource(R.string.viewer_confirm_delete_permanent) to stringResource(R.string.immich_delete_permanently)
                ConfirmAction.REMOVE_FROM_ALBUM -> stringResource(R.string.viewer_confirm_remove_from_album) to stringResource(R.string.immich_remove_from_album)
                ConfirmAction.UNSTACK -> stringResource(R.string.viewer_confirm_unstack) to stringResource(R.string.viewer_unstack)
            }
            ConfirmPanel(
                title = label,
                message = message,
                confirmLabel = label,
                onConfirm = {
                    when (panel.action) {
                        ConfirmAction.TRASH -> viewModel.trash(item)
                        ConfirmAction.DELETE_PERMANENTLY -> viewModel.deletePermanently(item)
                        ConfirmAction.REMOVE_FROM_ALBUM -> viewModel.removeFromAlbum(item)
                        ConfirmAction.UNSTACK -> viewModel.unstack(item)
                    }
                },
                onCancel = viewModel::closePanel,
            )
        }
    }
}

/** The Options list for [item]; what is offered depends on where the photo is being viewed from. */
@Composable
private fun buildOptions(
    item: AssetItem,
    viewModel: ViewerViewModel,
    onOpenInfo: (AssetItem) -> Unit,
    onPlayVideo: (String, Boolean) -> Unit,
    onStartSlideshow: (() -> Unit)?,
    onViewStack: (AssetItem) -> Unit,
): List<PanelAction> {
    val context = viewModel.context
    return buildList {
        if (item.isVideo) {
            add(PanelAction(AppIcons.PlayArrow, stringResource(R.string.viewer_play_video)) { viewModel.closePanel(); onPlayVideo(item.id, item.isVertical) })
        } else if (item.livePhotoVideoId != null) {
            val liveId = item.livePhotoVideoId!!
            add(PanelAction(AppIcons.PlayArrow, stringResource(R.string.viewer_play_motion)) { viewModel.closePanel(); onPlayVideo(liveId, item.isVertical) })
        }
        if (onStartSlideshow != null && context != ViewerContext.Trash) {
            add(PanelAction(AppIcons.Slideshow, stringResource(R.string.immich_slideshow)) { viewModel.closePanel(); onStartSlideshow() })
        }
        if (context == ViewerContext.Trash) {
            add(PanelAction(AppIcons.Info, stringResource(R.string.immich_info)) { onOpenInfo(item) })
            if (BuildConfig.MANAGE_ENABLED) {
                add(PanelAction(AppIcons.Restore, stringResource(R.string.immich_restore)) { viewModel.restore(item) })
                add(
                    PanelAction(AppIcons.Delete, stringResource(R.string.immich_delete_permanently), destructive = true) {
                        viewModel.showPanel(ViewerPanel.Confirm(ConfirmAction.DELETE_PERMANENTLY))
                    },
                )
            }
        } else {
            // Everything that changes the photo is only offered by the build that can change things; the view-only
            // build keeps Play, Slideshow, Info and View stack.
            if (BuildConfig.MANAGE_ENABLED) {
                add(
                    PanelAction(
                        AppIcons.Favorite,
                        stringResource(if (item.isFavorite) R.string.immich_unfavorite else R.string.immich_favorite),
                    ) { viewModel.toggleFavorite(item) },
                )
            }
            add(PanelAction(AppIcons.Info, stringResource(R.string.immich_info)) { onOpenInfo(item) })
            if (BuildConfig.MANAGE_ENABLED) {
                if (!item.isVideo && personIdOfSourceKey(viewModel.sourceKey) != null && viewModel.services.capabilities.value.facialRecognition) {
                    add(PanelAction(PeopleIcons.Face, stringResource(R.string.people_use_as_photo)) { viewModel.showPanel(ViewerPanel.PersonPhoto) })
                }
                if (context != ViewerContext.Locked) {
                    add(PanelAction(AppIcons.PhotoLibrary, stringResource(R.string.immich_add_to_album)) { viewModel.showPanel(ViewerPanel.AlbumPicker) })
                }
                if (context is ViewerContext.Album) {
                    val albumOptions by viewModel.albumOptions.collectAsStateWithLifecycle()
                    if (albumOptions.comments) {
                        add(PanelAction(AlbumIcons.Comment, stringResource(R.string.albums_comments)) { viewModel.showPanel(ViewerPanel.Comments) })
                    }
                    if (albumOptions.setCover) {
                        add(PanelAction(AppIcons.Photo, stringResource(R.string.immich_set_as_album_cover)) { viewModel.setAlbumCover(item) })
                    }
                    add(
                        PanelAction(AppIcons.Close, stringResource(R.string.immich_remove_from_album)) {
                            viewModel.showPanel(ViewerPanel.Confirm(ConfirmAction.REMOVE_FROM_ALBUM))
                        },
                    )
                }
                add(
                    PanelAction(AppIcons.Label, stringResource(R.string.immich_tags)) {
                        viewModel.loadTags()
                        viewModel.loadInfo(item.id)
                        viewModel.showPanel(ViewerPanel.Tags)
                    },
                )
                add(
                    PanelAction(AppIcons.Edit, stringResource(R.string.viewer_edit_description)) {
                        viewModel.loadInfo(item.id)
                        viewModel.showPanel(ViewerPanel.Description)
                    },
                )
            }
            if (item.stackId != null && item.stackCount > 1) {
                add(PanelAction(AppIcons.Layers, stringResource(R.string.viewer_view_stack)) { onViewStack(item) })
                if (BuildConfig.MANAGE_ENABLED) {
                    add(PanelAction(AppIcons.Layers, stringResource(R.string.viewer_unstack)) { viewModel.showPanel(ViewerPanel.Confirm(ConfirmAction.UNSTACK)) })
                }
            }
            if (BuildConfig.MANAGE_ENABLED) {
                if (context == ViewerContext.Locked) {
                    add(PanelAction(AppIcons.Lock, stringResource(R.string.immich_remove_from_locked_folder)) { viewModel.removeFromLockedFolder(item) })
                } else {
                    val archived = context == ViewerContext.Archive
                    add(
                        PanelAction(
                            AppIcons.Archive,
                            stringResource(if (archived) R.string.immich_unarchive else R.string.immich_archive),
                        ) { viewModel.setArchived(item, archived = !archived) },
                    )
                    add(PanelAction(AppIcons.Lock, stringResource(R.string.immich_move_to_locked_folder)) { viewModel.moveToLockedFolder(item) })
                }
                add(
                    PanelAction(AppIcons.Delete, stringResource(R.string.immich_delete), destructive = true) {
                        viewModel.showPanel(ViewerPanel.Confirm(ConfirmAction.TRASH))
                    },
                )
            }
        }
    }
}

/** The auto-hiding overlay: when and where the photo was taken, plus the keys that open the panels. */
@Composable
private fun TopChrome(item: AssetItem, index: Int, total: Int, hasMore: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp)
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent))),
    ) {
        Column(modifier = Modifier.padding(start = 48.dp, top = 26.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    Formatters.dateTime(item.takenAt) ?: "",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ImmichColors.TextPrimary,
                )
                if (item.isFavorite) {
                    Image(AppIcons.Favorite, contentDescription = null, colorFilter = ColorFilter.tint(ImmichColors.Primary), modifier = Modifier.size(18.dp))
                }
                if (item.isLivePhoto) Badge(stringResource(R.string.immich_live))
            }
            val place = listOfNotNull(item.city, item.country).joinToString(", ")
            if (place.isNotEmpty()) Text(place, fontSize = 15.sp, color = ImmichColors.TextSecondary)
        }
        Row(
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 48.dp, top = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("${index + 1} / $total${if (hasMore) "+" else ""}", fontSize = 14.sp, color = ImmichColors.TextSecondary)
            Hint("▲", stringResource(R.string.viewer_hint_options))
            Hint("▼", stringResource(R.string.viewer_hint_info))
        }
    }
}

@Composable
private fun Hint(glyph: String, label: String) {
    Row(
        modifier = Modifier.background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(glyph, fontSize = 12.sp, color = ImmichColors.Primary)
        Text(label, fontSize = 13.sp, color = ImmichColors.TextPrimary)
    }
}

@Composable
private fun Badge(text: String) {
    Text(
        text.uppercase(),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        color = ImmichColors.OnPrimary,
        modifier = Modifier.background(ImmichColors.Primary, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun AssetPage(
    item: AssetItem,
    media: MediaUrls,
    size: ImageSize,
    zoom: Float = 1f,
    pan: Pair<Float, Float> = 0f to 0f,
) {
    val context = LocalContext.current
    // Zooming scales the already laid-out picture on the GPU; the big rendition is capped so that a zoomed 12 MP
    // photo cannot eat the 192 MB heap of the Fire TV Stick.
    val request = remember(item.id, size) {
        ImageRequest.Builder(context)
            .data(media.thumbnail(item.id, size))
            .apply { if (size == ImageSize.FULLSIZE) size(MAX_ZOOMED_PIXELS, MAX_ZOOMED_PIXELS) }
            .crossfade(200)
            .build()
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (zoom == 1f && pan == 0f to 0f) {
                    Modifier
                } else {
                    Modifier.graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = pan.first
                        translationY = pan.second
                    }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        // The grid thumbnail is usually cached, so it appears instantly while the sharper preview loads.
        AsyncImage(
            model = media.thumbnail(item.id, ImageSize.THUMBNAIL),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        if (item.isVideo) {
            Box(
                modifier = Modifier.size(72.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    imageVector = AppIcons.PlayArrow,
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(Color.White),
                    modifier = Modifier.size(44.dp),
                )
            }
        }
    }
}

private const val MAX_ZOOMED_PIXELS = 3000
