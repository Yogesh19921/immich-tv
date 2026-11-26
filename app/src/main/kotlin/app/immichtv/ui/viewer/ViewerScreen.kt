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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.AssetItem
import app.immichtv.core.data.PersonItem
import app.immichtv.core.media.ImageSize
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.common.Formatters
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
 * the view model's source. Left/Right pages, Select plays a video or shows/hides the date overlay,
 * Up (or Menu) opens the Options panel, Down opens the Info panel, Back closes a panel and then the viewer.
 */
@Composable
fun ViewerScreen(
    viewModel: ViewerViewModel,
    media: MediaUrls,
    startIndex: Int,
    fullQuality: Boolean,
    onIndexChanged: (Int) -> Unit,
    onPlayVideo: (assetId: String) -> Unit,
    onOpenPerson: (PersonItem) -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
    onClose: () -> Unit,
    onStartSlideshow: ((index: Int) -> Unit)? = null,
) {
    val source = viewModel.source
    val snapshot by source.snapshot.collectAsStateWithLifecycle()
    val panel by viewModel.panel.collectAsStateWithLifecycle()
    val info by viewModel.info.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val pagerState = rememberPagerState(initialPage = startIndex.coerceIn(0, (snapshot.total - 1).coerceAtLeast(0))) { snapshot.total }
    val rootFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    var chromeVisible by remember { mutableStateOf(true) }
    var chromeTick by remember { mutableIntStateOf(0) }
    var toast by remember { mutableStateOf<UiText?>(null) }
    // The panel being animated out must keep its content, so remember the last one that was open.
    var shownPanel by remember { mutableStateOf<ViewerPanel>(ViewerPanel.None) }
    if (panel != ViewerPanel.None) shownPanel = panel

    val current = snapshot.itemAt(pagerState.currentPage)

    LaunchedEffect(pagerState, source) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            source.ensure(page - 4, page + 4)
            onIndexChanged(page)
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

    BackHandler(enabled = panel != ViewerPanel.None) {
        if (panel == ViewerPanel.NewAlbum) viewModel.showPanel(ViewerPanel.AlbumPicker) else viewModel.closePanel()
    }

    fun openInfo(item: AssetItem) {
        viewModel.loadInfo(item.id)
        viewModel.showPanel(ViewerPanel.Info)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (panel != ViewerPanel.None || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val page = pagerState.currentPage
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
                        if (current?.isVideo == true) {
                            onPlayVideo(current.id)
                        } else {
                            chromeVisible = !chromeVisible
                            chromeTick++
                        }
                        true
                    }
                    Key.MediaPlayPause, Key.MediaPlay -> {
                        when {
                            current?.isVideo == true -> onPlayVideo(current.id)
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
                AssetPage(item, media, if (fullQuality) ImageSize.FULLSIZE else ImageSize.PREVIEW)
            }
        }

        AnimatedVisibility(
            visible = chromeVisible && panel == ViewerPanel.None && current != null,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(240)),
            modifier = Modifier.align(Alignment.TopStart),
        ) {
            if (current != null) TopChrome(current, pagerState.currentPage, snapshot.total, snapshot.hasMore)
        }

        AnimatedVisibility(
            visible = panel != ViewerPanel.None,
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
                onOpenInfo = ::openInfo,
                onPlayVideo = onPlayVideo,
                onOpenPerson = onOpenPerson,
                onOpenAlbum = onOpenAlbum,
                onStartSlideshow = onStartSlideshow?.let { start -> { start(pagerState.currentPage) } },
            )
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
    onOpenInfo: (AssetItem) -> Unit,
    onPlayVideo: (String) -> Unit,
    onOpenPerson: (PersonItem) -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
    onStartSlideshow: (() -> Unit)?,
) {
    if (item == null) return
    when (panel) {
        ViewerPanel.None -> Unit
        ViewerPanel.Options -> ActionListPanel(
            title = stringResource(R.string.viewer_options),
            actions = buildOptions(item, viewModel, onOpenInfo, onPlayVideo, onStartSlideshow),
        )
        ViewerPanel.Info -> InfoPanel(
            state = info,
            media = media,
            onRetry = { viewModel.loadInfo(item.id) },
            onOpenPerson = onOpenPerson,
            onOpenAlbum = onOpenAlbum,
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
        is ViewerPanel.Confirm -> {
            val (message, label) = when (panel.action) {
                ConfirmAction.TRASH -> stringResource(if (viewModel.trashEnabled) R.string.viewer_confirm_trash else R.string.viewer_confirm_trash_permanent) to stringResource(R.string.immich_delete)
                ConfirmAction.DELETE_PERMANENTLY -> stringResource(R.string.viewer_confirm_delete_permanent) to stringResource(R.string.immich_delete_permanently)
                ConfirmAction.REMOVE_FROM_ALBUM -> stringResource(R.string.viewer_confirm_remove_from_album) to stringResource(R.string.immich_remove_from_album)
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
    onPlayVideo: (String) -> Unit,
    onStartSlideshow: (() -> Unit)?,
): List<PanelAction> {
    val context = viewModel.context
    return buildList {
        if (item.isVideo) {
            add(PanelAction(AppIcons.PlayArrow, stringResource(R.string.viewer_play_video)) { viewModel.closePanel(); onPlayVideo(item.id) })
        } else if (item.livePhotoVideoId != null) {
            val liveId = item.livePhotoVideoId!!
            add(PanelAction(AppIcons.PlayArrow, stringResource(R.string.viewer_play_motion)) { viewModel.closePanel(); onPlayVideo(liveId) })
        }
        if (onStartSlideshow != null && context != ViewerContext.Trash) {
            add(PanelAction(AppIcons.Slideshow, stringResource(R.string.immich_slideshow)) { viewModel.closePanel(); onStartSlideshow() })
        }
        if (context == ViewerContext.Trash) {
            add(PanelAction(AppIcons.Info, stringResource(R.string.immich_info)) { onOpenInfo(item) })
            add(PanelAction(AppIcons.Restore, stringResource(R.string.immich_restore)) { viewModel.restore(item) })
            add(
                PanelAction(AppIcons.Delete, stringResource(R.string.immich_delete_permanently), destructive = true) {
                    viewModel.showPanel(ViewerPanel.Confirm(ConfirmAction.DELETE_PERMANENTLY))
                },
            )
        } else {
            add(
                PanelAction(
                    AppIcons.Favorite,
                    stringResource(if (item.isFavorite) R.string.immich_unfavorite else R.string.immich_favorite),
                ) { viewModel.toggleFavorite(item) },
            )
            add(PanelAction(AppIcons.Info, stringResource(R.string.immich_info)) { onOpenInfo(item) })
            add(PanelAction(AppIcons.PhotoLibrary, stringResource(R.string.immich_add_to_album)) { viewModel.showPanel(ViewerPanel.AlbumPicker) })
            if (context is ViewerContext.Album) {
                add(
                    PanelAction(AppIcons.Close, stringResource(R.string.immich_remove_from_album)) {
                        viewModel.showPanel(ViewerPanel.Confirm(ConfirmAction.REMOVE_FROM_ALBUM))
                    },
                )
            }
            val archived = context == ViewerContext.Archive
            add(
                PanelAction(
                    AppIcons.Archive,
                    stringResource(if (archived) R.string.immich_unarchive else R.string.immich_archive),
                ) { viewModel.setArchived(item, archived = !archived) },
            )
            add(
                PanelAction(AppIcons.Delete, stringResource(R.string.immich_delete), destructive = true) {
                    viewModel.showPanel(ViewerPanel.Confirm(ConfirmAction.TRASH))
                },
            )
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
private fun AssetPage(item: AssetItem, media: MediaUrls, size: ImageSize) {
    val context = LocalContext.current
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // The grid thumbnail is usually cached, so it appears instantly while the sharper preview loads.
        AsyncImage(
            model = media.thumbnail(item.id, ImageSize.THUMBNAIL),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(media.thumbnail(item.id, size))
                .crossfade(200)
                .build(),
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
