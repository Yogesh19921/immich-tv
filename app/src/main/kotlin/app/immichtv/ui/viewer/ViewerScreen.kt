package app.immichtv.ui.viewer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background as bg
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.immichtv.core.data.AssetItem
import app.immichtv.core.data.AssetSource
import app.immichtv.core.media.ImageSize
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.LoadingState
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.launch

/**
 * Full-screen viewer: a pure black letterbox (Amazon Photos style) that pages through the assets of
 * [source]. Left/Right moves between items, Select plays a video, Back returns to the grid.
 */
@Composable
fun ViewerScreen(
    source: AssetSource,
    media: MediaUrls,
    startIndex: Int,
    fullQuality: Boolean,
    onIndexChanged: (Int) -> Unit,
    onPlayVideo: (assetId: String) -> Unit,
) {
    val snapshot by source.snapshot.collectAsStateWithLifecycle()
    val pagerState = rememberPagerState(initialPage = startIndex.coerceAtLeast(0)) { snapshot.total }
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    LaunchedEffect(pagerState, source) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            source.ensure(page - 4, page + 4)
            onIndexChanged(page)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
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
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        val item = snapshot.itemAt(page)
                        if (item?.isVideo == true) {
                            onPlayVideo(item.id)
                            true
                        } else {
                            false
                        }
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
            when {
                item == null -> LoadingState(Modifier.fillMaxSize())
                else -> AssetPage(item, media, if (fullQuality) ImageSize.FULLSIZE else ImageSize.PREVIEW)
            }
        }
    }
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
                modifier = Modifier.size(72.dp).bg(Color.Black.copy(alpha = 0.55f), CircleShape),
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
