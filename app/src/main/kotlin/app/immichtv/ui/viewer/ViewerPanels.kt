package app.immichtv.ui.viewer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.AssetDetails
import app.immichtv.core.data.PersonItem
import app.immichtv.core.media.ImageSize
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.common.Formatters
import app.immichtv.ui.common.Load
import app.immichtv.ui.common.countLabel
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.components.PersonCard
import app.immichtv.ui.components.TvTextField
import app.immichtv.ui.components.rememberInitialFocus
import app.immichtv.ui.theme.ImmichColors
import coil3.compose.AsyncImage
import java.util.Locale

private val PanelWidth = 340.dp

/** The dark column that slides in from the right of the viewer: a title over [content]. */
@Composable
fun SidePanel(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(PanelWidth)
            .background(ImmichColors.Surface.copy(alpha = 0.97f))
            .padding(start = 16.dp, end = 12.dp, top = 24.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, color = ImmichColors.TextPrimary, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))
        content()
    }
}

/** One focusable line of a panel: optional icon, label and a small detail underneath. */
@Composable
fun PanelRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    detail: String? = null,
    destructive: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.Transparent, shape)
            .then(if (focused) Modifier.border(2.dp, ImmichColors.FocusOutline, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (icon != null) {
            Image(
                imageVector = icon,
                contentDescription = null,
                colorFilter = ColorFilter.tint(if (destructive) ImmichColors.Error else ImmichColors.Primary),
                modifier = Modifier.size(24.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label,
                fontSize = 17.sp,
                color = if (destructive) ImmichColors.Error else ImmichColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail != null) Text(detail, fontSize = 12.sp, color = ImmichColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** An entry of the Options panel. */
data class PanelAction(val icon: ImageVector, val label: String, val destructive: Boolean = false, val onClick: () -> Unit)

/** The Options panel: a list of actions, the first one focused. */
@Composable
fun ActionListPanel(title: String, actions: List<PanelAction>) {
    val firstFocus = rememberInitialFocus()
    SidePanel(title) {
        actions.forEachIndexed { index, action ->
            PanelRow(
                label = action.label,
                icon = action.icon,
                destructive = action.destructive,
                onClick = action.onClick,
                modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
            )
        }
    }
}

/** "Are you sure?" with the safe choice (cancel) focused. */
@Composable
fun ConfirmPanel(title: String, message: String, confirmLabel: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val cancelFocus = rememberInitialFocus()
    SidePanel(title) {
        Text(message, fontSize = 15.sp, color = ImmichColors.TextSecondary, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
        PanelRow(stringResource(R.string.immich_cancel), onClick = onCancel, icon = AppIcons.Close, modifier = Modifier.focusRequester(cancelFocus))
        PanelRow(confirmLabel, onClick = onConfirm, icon = AppIcons.Delete, destructive = true)
    }
}

/** Pick one of the albums the user can add to, or start a new one. */
@Composable
fun AlbumPickerPanel(
    state: Load<List<AlbumItem>>,
    media: MediaUrls,
    onPick: (AlbumItem) -> Unit,
    onNewAlbum: () -> Unit,
    onRetry: () -> Unit,
) {
    val firstFocus = rememberInitialFocus()
    SidePanel(stringResource(R.string.immich_add_to_album)) {
        PanelRow(
            label = stringResource(R.string.viewer_new_album),
            icon = AppIcons.Add,
            onClick = onNewAlbum,
            modifier = Modifier.focusRequester(firstFocus),
        )
        when (state) {
            Load.Loading -> LoadingState(Modifier.fillMaxWidth().padding(top = 24.dp))
            Load.Failed -> MessageState(
                stringResource(R.string.error_loading),
                Modifier.fillMaxWidth().padding(top = 16.dp),
                actionLabel = stringResource(R.string.retry),
                onAction = onRetry,
            )
            is Load.Loaded -> LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxSize()) {
                items(state.value, key = { it.id }) { album ->
                    AlbumRow(album, media, onClick = { onPick(album) })
                }
            }
        }
    }
}

@Composable
private fun AlbumRow(album: AlbumItem, media: MediaUrls, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.Transparent, shape)
            .then(if (focused) Modifier.border(2.dp, ImmichColors.FocusOutline, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(modifier = Modifier.size(48.dp).background(ImmichColors.SurfaceVariant, RoundedCornerShape(4.dp))) {
            album.coverAssetId?.let {
                AsyncImage(
                    model = media.thumbnail(it, ImageSize.THUMBNAIL),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(album.name.ifBlank { stringResource(R.string.immich_unnamed_album) }, fontSize = 16.sp, color = ImmichColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(countLabel(R.plurals.immich_items_count, album.assetCount), fontSize = 12.sp, color = ImmichColors.TextSecondary, maxLines = 1)
        }
    }
}

/** Name a new album; Select on the field opens the keyboard, Done creates it. */
@Composable
fun NewAlbumPanel(onCreate: (String) -> Unit, onCancel: () -> Unit) {
    var name by remember { mutableStateOf("") }
    val fieldFocus = rememberInitialFocus()
    SidePanel(stringResource(R.string.immich_create_album)) {
        TvTextField(
            label = stringResource(R.string.immich_album_name),
            value = name,
            onValueChange = { name = it },
            imeAction = ImeAction.Done,
            onImeAction = { if (name.isNotBlank()) onCreate(name) },
            modifier = Modifier.padding(horizontal = 6.dp).focusRequester(fieldFocus),
        )
        PanelRow(stringResource(R.string.immich_create_album), icon = AppIcons.Check, onClick = { if (name.isNotBlank()) onCreate(name) })
        PanelRow(stringResource(R.string.immich_cancel), icon = AppIcons.Close, onClick = onCancel)
    }
}

// ---- Info ------------------------------------------------------------------------------------

/** Everything known about the current photo; each block is focusable so the D-pad scrolls through them. */
@Composable
fun InfoPanel(
    state: Load<ViewerViewModel.InfoState>,
    media: MediaUrls,
    onRetry: () -> Unit,
    onOpenPerson: (PersonItem) -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
) {
    SidePanel(stringResource(R.string.immich_info)) {
        when (state) {
            Load.Loading -> {
                val focus = rememberInitialFocus()
                Box(Modifier.fillMaxSize().focusRequester(focus).focusable(), contentAlignment = Alignment.Center) { LoadingState() }
            }
            Load.Failed -> {
                val focus = rememberInitialFocus()
                MessageState(
                    stringResource(R.string.error_loading),
                    Modifier.fillMaxSize().focusRequester(focus).focusable(),
                    actionLabel = stringResource(R.string.retry),
                    onAction = onRetry,
                )
            }
            is Load.Loaded -> InfoContent(state.value, media, onOpenPerson, onOpenAlbum)
        }
    }
}

@Composable
private fun InfoContent(
    info: ViewerViewModel.InfoState,
    media: MediaUrls,
    onOpenPerson: (PersonItem) -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
) {
    val d = info.details
    val firstFocus = rememberInitialFocus()
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        InfoBlock(modifier = Modifier.focusRequester(firstFocus)) {
            Text(d.fileName, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = ImmichColors.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Formatters.dateTime(d.takenAt)?.let { InfoLine(it) }
            sizeLine(d)?.let { InfoLine(it) }
            InfoLine(
                d.description ?: stringResource(R.string.immich_exif_bottom_sheet_no_description),
                dim = d.description == null,
            )
        }

        locationLines(d).takeIf { it.isNotEmpty() }?.let { lines ->
            InfoBlock(title = stringResource(R.string.immich_location)) { lines.forEach { InfoLine(it) } }
        }

        cameraLines(d).takeIf { it.isNotEmpty() }?.let { lines ->
            InfoBlock(title = stringResource(R.string.immich_camera)) { lines.forEach { InfoLine(it) } }
        }

        if (d.people.isNotEmpty()) {
            Column(modifier = Modifier.padding(top = 6.dp)) {
                BlockTitle(stringResource(R.string.immich_people))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(2.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 8.dp)) {
                    items(d.people, key = { it.id }) { person ->
                        PersonCard(
                            faceUrl = media.personThumbnail(person.id),
                            name = person.name.ifBlank { stringResource(R.string.immich_unknown) },
                            size = 64.dp,
                            onClick = { onOpenPerson(person) },
                        )
                    }
                }
            }
        }

        if (info.albums.isNotEmpty()) {
            BlockTitle(stringResource(R.string.immich_albums))
            info.albums.forEach { album ->
                PanelRow(
                    label = album.name.ifBlank { stringResource(R.string.immich_unnamed_album) },
                    detail = countLabel(R.plurals.immich_items_count, album.assetCount),
                    icon = AppIcons.PhotoLibrary,
                    onClick = { onOpenAlbum(album) },
                )
            }
        }

        if (d.tags.isNotEmpty()) {
            InfoBlock(title = stringResource(R.string.immich_tags)) { InfoLine(d.tags.joinToString("  ·  ")) }
        }
    }
}

@Composable
private fun BlockTitle(text: String) {
    Text(text, fontSize = 13.sp, color = ImmichColors.Primary, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 12.dp, top = 6.dp))
}

@Composable
private fun InfoLine(text: String, dim: Boolean = false) {
    Text(text, fontSize = 15.sp, color = if (dim) ImmichColors.TextSecondary else ImmichColors.TextPrimary.copy(alpha = 0.92f))
}

@Composable
private fun InfoBlock(modifier: Modifier = Modifier, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(if (focused) Color.White.copy(alpha = 0.10f) else Color.Transparent, shape)
            .then(if (focused) Modifier.border(2.dp, ImmichColors.FocusOutline.copy(alpha = 0.85f), shape) else Modifier)
            .onFocusChanged { focused = it.hasFocus }
            .focusable()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (title != null) Text(title, fontSize = 13.sp, color = ImmichColors.Primary, fontWeight = FontWeight.Medium)
        content()
    }
}

private fun sizeLine(d: AssetDetails): String? {
    val parts = mutableListOf<String>()
    val width = d.width
    val height = d.height
    if (width != null && height != null && width > 0 && height > 0) {
        parts += "$width × $height"
        val megapixels = width.toLong() * height / 1_000_000.0
        if (megapixels >= 0.1) parts += String.format(Locale.getDefault(), "%.1f MP", megapixels)
    }
    Formatters.fileSize(d.fileSizeBytes)?.let { parts += it }
    return parts.takeIf { it.isNotEmpty() }?.joinToString("  ·  ")
}

private fun locationLines(d: AssetDetails): List<String> {
    val place = listOfNotNull(d.city, d.state, d.country).filter { it.isNotBlank() }.joinToString(", ")
    val coordinates = if (d.latitude != null && d.longitude != null) String.format(Locale.US, "%.5f, %.5f", d.latitude, d.longitude) else null
    return listOfNotNull(place.ifEmpty { null }, coordinates)
}

private fun cameraLines(d: AssetDetails): List<String> {
    val body = listOfNotNull(d.make, d.model).filter { it.isNotBlank() }.joinToString(" ")
    val exposure = listOfNotNull(
        d.fNumber?.let { "ƒ/" + trimNumber(it) },
        d.exposureTime?.takeIf { it.isNotBlank() }?.let { "$it s" },
        d.iso?.let { "ISO $it" },
        d.focalLength?.let { trimNumber(it) + " mm" },
    ).joinToString("  ·  ")
    return listOfNotNull(body.ifEmpty { null }, d.lens?.takeIf { it.isNotBlank() }, exposure.ifEmpty { null })
}

private fun trimNumber(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString() else String.format(Locale.US, "%.1f", value)
