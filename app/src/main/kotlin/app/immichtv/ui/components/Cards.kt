package app.immichtv.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors
import coil3.compose.AsyncImage

/** A D-pad focusable surface with the app's focus treatment (scale + outline) and a click action. */
@Composable
fun FocusCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Dimens.CardCorner),
    onFocus: () -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .focusFrame(focused, shape, focusedScale = 1.05f)
            .onFocusChanged {
                if (it.isFocused != focused) {
                    focused = it.isFocused
                    if (focused) onFocus()
                }
            }
            .clickable(interactionSource = null, indication = null, onClick = onClick),
        content = content,
    )
}

/**
 * A picture card with an optional caption over a bottom scrim (used for memories, places and
 * similar). [aspect] is width / height.
 */
@Composable
fun ImageCard(
    imageUrl: String?,
    thumbHash: String?,
    width: Dp,
    aspect: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    caption: String? = null,
    captionSize: Int = 16,
    subCaption: String? = null,
    onFocus: () -> Unit = {},
) {
    FocusCard(
        onClick = onClick,
        onFocus = onFocus,
        modifier = modifier.width(width).aspectRatio(aspect).background(ImmichColors.SurfaceVariant),
    ) {
        ThumbHashBackground(thumbHash, Modifier.fillMaxSize())
        if (imageUrl != null) {
            AsyncImage(model = imageUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (caption != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .fillMaxHeight(0.55f)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))),
            )
            Column(modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(
                    text = caption,
                    fontSize = captionSize.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subCaption != null) {
                    Text(text = subCaption, fontSize = 12.sp, color = Color.White.copy(alpha = 0.8f), maxLines = 1)
                }
            }
        }
    }
}

/** An album: cover picture, then name and item count underneath. */
@Composable
fun AlbumCard(
    coverUrl: String?,
    name: String,
    countText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 168.dp,
    onFocus: () -> Unit = {},
) {
    Column(modifier = modifier.width(width), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FocusCard(
            onClick = onClick,
            onFocus = onFocus,
            modifier = Modifier.fillMaxWidth().aspectRatio(Dimens.PhotoTileAspect).background(ImmichColors.SurfaceVariant),
        ) {
            if (coverUrl != null) {
                AsyncImage(model = coverUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Text(name, fontSize = 15.sp, color = ImmichColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(countText, fontSize = 12.sp, color = ImmichColors.TextSecondary, maxLines = 1)
    }
}

/** A person: round face thumbnail with the name underneath. */
@Composable
fun PersonCard(
    faceUrl: String,
    name: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
    subtitle: String? = null,
    onFocus: () -> Unit = {},
) {
    Column(
        modifier = modifier.width(size + 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FocusCard(
            onClick = onClick,
            onFocus = onFocus,
            shape = CircleShape,
            modifier = Modifier.size(size).background(ImmichColors.SurfaceVariant, CircleShape),
        ) {
            AsyncImage(
                model = faceUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
        }
        Text(name, fontSize = 14.sp, color = ImmichColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (subtitle != null) {
            Text(subtitle, fontSize = 11.sp, color = ImmichColors.TextSecondary, maxLines = 1)
        }
    }
}

/** The "View All · N items" lead tile of a row. */
@Composable
fun ViewAllCard(
    label: String,
    detail: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp,
    aspect: Float,
    onFocus: () -> Unit = {},
) {
    FocusCard(
        onClick = onClick,
        onFocus = onFocus,
        modifier = modifier
            .width(width)
            .aspectRatio(aspect)
            .background(Brush.linearGradient(listOf(Color(0xFF3A4A78), Color(0xFF1F2A47)))),
    ) {
        Column(modifier = Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            if (detail != null) Text(detail, fontSize = 12.sp, color = Color.White.copy(alpha = 0.75f))
        }
    }
}

/** A titled horizontally scrolling row. */
@Composable
fun ContentRow(
    title: String,
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit,
) {
    Column(modifier = modifier) {
        Text(
            text = title,
            fontSize = 18.sp,
            color = ImmichColors.TextPrimary.copy(alpha = 0.9f),
            modifier = Modifier.padding(start = Dimens.ScreenPaddingHorizontal, bottom = 6.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

/**
 * A large faded picture behind the content (Amazon Photos home): the focused item's image fades in at
 * the top right and dissolves into the background on the left and bottom.
 */
@Composable
fun HeroBackdrop(url: String?, modifier: Modifier = Modifier) {
    Crossfade(targetState = url, animationSpec = tween(400), modifier = modifier.fillMaxSize(), label = "hero") { current ->
        Box(modifier = Modifier.fillMaxSize()) {
            if (current != null) {
                Box(modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.78f).fillMaxHeight(0.66f)) {
                    AsyncImage(
                        model = current,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alpha = 0.55f,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.horizontalGradient(listOf(ImmichColors.BackgroundTop, Color.Transparent), endX = 700f),
                        ),
                    )
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(listOf(Color.Transparent, ImmichColors.Background), startY = 120f),
                        ),
                    )
                    // Keeps the tab bar legible over bright pictures.
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                0f to ImmichColors.BackgroundTop.copy(alpha = 0.94f),
                                0.5f to ImmichColors.BackgroundTop.copy(alpha = 0.78f),
                                1f to Color.Transparent,
                                endY = 300f,
                            ),
                        ),
                    )
                }
            }
        }
    }
}
