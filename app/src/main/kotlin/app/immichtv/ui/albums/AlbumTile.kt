package app.immichtv.ui.albums

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.media.ImageSize
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.common.countLabel
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.FocusCard
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors
import coil3.compose.AsyncImage

/**
 * An album in the grid: cover, name and item count, like `AlbumCard`, plus a badge on the cover when the album is shared
 * and, for an album somebody else shared with the signed-in user ([userId]), who shared it.
 */
@Composable
fun AlbumTile(
    album: AlbumItem,
    media: MediaUrls,
    userId: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 164.dp,
) {
    val owner = album.ownerName?.takeIf { userId != null && album.ownerId != null && album.ownerId != userId }
    val name = album.name.ifBlank { stringResource(R.string.immich_unnamed_album) }
    Column(modifier = modifier.width(width), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FocusCard(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(Dimens.PhotoTileAspect)
                .background(ImmichColors.SurfaceVariant)
                .semantics { contentDescription = name },
        ) {
            album.coverAssetId?.let {
                AsyncImage(
                    model = media.thumbnail(it, ImageSize.THUMBNAIL),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (album.shared) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                ) {
                    Image(AppIcons.People, contentDescription = null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(14.dp))
                }
            }
        }
        Text(
            name,
            fontSize = 15.sp,
            color = ImmichColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(countLabel(R.plurals.immich_items_count, album.assetCount), fontSize = 12.sp, color = ImmichColors.TextSecondary, maxLines = 1)
        if (owner != null) {
            Text(
                stringResource(R.string.immich_shared_by_user, owner),
                fontSize = 12.sp,
                color = ImmichColors.Primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
