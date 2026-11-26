package app.immichtv.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors
import coil3.compose.AsyncImage

/** What a grid cell needs to draw an asset. */
@Immutable
data class TileUi(
    val id: String,
    val imageUrl: String?,
    val thumbHash: String?,
    val isVideo: Boolean = false,
    val durationText: String? = null,
    val isFavorite: Boolean = false,
)

/**
 * One cell of the photo grid: a uniform 4:3, square-cornered, caption-less tile (the Amazon Photos
 * look) that shows the ThumbHash preview first and the real thumbnail once loaded. A null [tile]
 * is a placeholder for an item whose page has not been fetched yet.
 *
 * [selected] is null outside selection mode; in selection mode it draws a check circle (filled when picked).
 * Holding OK calls [onLongPress] (and the click that follows the release is swallowed).
 */
@Composable
fun PhotoTile(
    tile: TileUi?,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    onFocused: () -> Unit = {},
    onLongPress: (() -> Unit)? = null,
    onClick: () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    // Once the real thumbnail is on screen the ThumbHash underneath is dead weight (overdraw).
    var imageLoaded by remember(tile?.imageUrl) { mutableStateOf(false) }
    val longPressed = remember { booleanArrayOf(false) }
    Box(
        modifier = modifier
            .aspectRatio(Dimens.PhotoTileAspect)
            .focusFrame(focused, shape = RectangleShape)
            .background(ImmichColors.SurfaceVariant)
            .onFocusChanged {
                if (it.isFocused != focused) {
                    focused = it.isFocused
                    if (focused) onFocused()
                }
            }
            .then(
                if (onLongPress == null) {
                    Modifier
                } else {
                    Modifier.onPreviewKeyEvent { event ->
                        val isOk = event.key == Key.DirectionCenter || event.key == Key.Enter
                        if (isOk && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 1) {
                            longPressed[0] = true
                            onLongPress()
                            true
                        } else {
                            false
                        }
                    }
                },
            )
            .clickable(interactionSource = null, indication = null) {
                if (longPressed[0]) longPressed[0] = false else onClick()
            },
    ) {
        if (tile != null) {
            if (!imageLoaded) ThumbHashBackground(tile.thumbHash, Modifier.fillMaxSize())
            if (tile.imageUrl != null) {
                AsyncImage(
                    model = tile.imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    onSuccess = { imageLoaded = true },
                )
            }
            if (tile.isVideo) VideoBadge(tile.durationText, Modifier.align(Alignment.BottomEnd).padding(4.dp))
            if (tile.isFavorite && selected == null) {
                Image(
                    imageVector = AppIcons.Favorite,
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(Color.White),
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(14.dp),
                )
            }
            if (selected != null) SelectionMark(selected, Modifier.align(Alignment.TopStart).padding(5.dp))
        }
    }
}

/** The check circle of selection mode: an empty ring while not picked, a filled primary circle with a check when picked. */
@Composable
private fun SelectionMark(selected: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(20.dp)
            .background(if (selected) ImmichColors.Primary else Color.Black.copy(alpha = 0.35f), CircleShape)
            .border(2.dp, if (selected) ImmichColors.Primary else Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Image(
                imageVector = AppIcons.Check,
                contentDescription = null,
                colorFilter = ColorFilter.tint(ImmichColors.OnPrimary),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun VideoBadge(durationText: String?, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(3.dp))
            .padding(horizontal = 4.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Image(
            imageVector = AppIcons.PlayArrow,
            contentDescription = null,
            colorFilter = ColorFilter.tint(Color.White),
            modifier = Modifier.size(12.dp),
        )
        if (durationText != null) {
            Text(text = durationText, color = Color.White, fontSize = 10.sp)
        }
    }
}
