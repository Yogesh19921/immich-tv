package app.immichtv.ui.albums

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.actions.ActivityItem
import app.immichtv.core.media.ImageSize
import app.immichtv.core.media.MediaUrls
import app.immichtv.di.SessionServices
import app.immichtv.ui.common.Load
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.ConfirmPanel
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.components.PanelRow
import app.immichtv.ui.components.TvTextField
import app.immichtv.ui.components.requestFocusWhenReady
import app.immichtv.ui.theme.ImmichColors
import coil3.compose.AsyncImage
import java.time.LocalDateTime

/**
 * The comments and likes of a whole shared album as a side panel: a like button for the album (with who liked it), the
 * comments oldest to newest (comments on a single photo show that photo), and a field to write one. The user's own
 * comments can be deleted. Only offer it for albums that [hasActivity].
 *
 * @param media shows the photo a comment was made on; without it comments on photos show no picture.
 */
@Composable
fun AlbumActivityPanel(albumId: String, services: SessionServices, media: MediaUrls? = services.media) {
    val model = rememberActivityModel(albumId, assetId = null, services)
    ActivityPanel(stringResource(R.string.albums_comments), model, media)
}

/**
 * The comments and likes of one photo in a shared album, to show in the viewer's side panel: the photo's like button,
 * its comments and a field to write one. Same behaviour as [AlbumActivityPanel].
 */
@Composable
fun AssetActivityPanel(albumId: String, assetId: String, services: SessionServices) {
    val model = rememberActivityModel(albumId, assetId, services)
    ActivityPanel(stringResource(R.string.albums_comments), model, media = null)
}

@Composable
private fun rememberActivityModel(albumId: String, assetId: String?, services: SessionServices): ActivityModel {
    val scope = rememberCoroutineScope()
    return remember(albumId, assetId, services) { ActivityModel(scope, ServicesGateway(services), albumId, assetId) }
}

@Composable
internal fun ActivityPanel(title: String, model: ActivityModel, media: MediaUrls?) {
    val state by model.state.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<ActivityItem?>(null) }
    // Where focus goes when the delete question is answered "no": back to the comment it was about.
    var restoreId by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    BackHandler(enabled = deleting != null) { deleting = null }

    val target = deleting
    if (target != null) {
        Box(Modifier.containFocus()) {
            ConfirmPanel(
                title = stringResource(R.string.albums_delete_comment),
                message = stringResource(R.string.albums_delete_comment_message),
                confirmLabel = stringResource(R.string.immich_delete),
                onConfirm = {
                    restoreId = null
                    deleting = null
                    model.delete(target.id)
                },
                onCancel = {
                    restoreId = target.id
                    deleting = null
                },
            )
        }
        return
    }

    AlbumPanel(title) {
        when (val view = state.view) {
            Load.Loading -> LoadingState(Modifier.fillMaxWidth().padding(top = 24.dp))
            Load.Failed -> MessageState(
                stringResource(R.string.error_loading),
                Modifier.fillMaxWidth().padding(top = 16.dp),
                actionLabel = stringResource(R.string.retry),
                onAction = model::load,
            )
            is Load.Loaded -> ActivityContent(
                view = view.value,
                state = state,
                model = model,
                media = media,
                listState = listState,
                restoreId = restoreId,
                onDelete = { deleting = it },
            )
        }
    }
}

@Composable
private fun ColumnScope.ActivityContent(
    view: ActivityView,
    state: ActivityModel.State,
    model: ActivityModel,
    media: MediaUrls?,
    listState: LazyListState,
    restoreId: String?,
    onDelete: (ActivityItem) -> Unit,
) {
    val likeFocus = remember { FocusRequester() }
    val restoreFocus = remember { FocusRequester() }
    val sendFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        val restored = restoreId != null && restoreFocus.requestFocusWhenReady(attempts = 6)
        if (!restored) likeFocus.requestFocusWhenReady()
    }
    val you = stringResource(R.string.albums_you)
    val now = remember(view) { LocalDateTime.now() }
    val keyboard = LocalSoftwareKeyboardController.current

    PanelRow(
        label = stringResource(if (view.likedByMe) R.string.albums_liked else R.string.albums_like),
        icon = if (view.likedByMe) AppIcons.Favorite else AlbumIcons.FavoriteBorder,
        detail = view.likers.takeIf { it.isNotEmpty() }?.let { names ->
            stringResource(R.string.albums_liked_by, names.joinToString { it ?: you })
        },
        value = view.likeCount.takeIf { it > 0 }?.toString(),
        onClick = model::toggleLike,
        modifier = Modifier.focusRequester(likeFocus),
    )
    state.problem?.let { PanelNote(it.text(), isError = true) }

    val comments = view.comments
    if (comments.isEmpty()) {
        Box(Modifier.weight(1f).fillMaxWidth()) { PanelNote(stringResource(R.string.albums_no_comments), modifier = Modifier.padding(top = 8.dp)) }
    } else {
        // Newest last: open on the end of the thread, and follow it when a comment arrives.
        LaunchedEffect(comments.size) { listState.scrollToItem(comments.lastIndex) }
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(comments, key = { it.id }) { comment ->
                val mine = comment.userId == view.userId
                CommentRow(
                    comment = comment,
                    author = if (mine) you else comment.userName,
                    age = remember(comment, now) { comment.createdAt?.let { RelativeTime.age(it, now).text() }.orEmpty() },
                    thumbnailUrl = if (view.assetId == null) comment.assetId?.let { media?.thumbnail(it, ImageSize.THUMBNAIL) } else null,
                    deletable = mine,
                    onDelete = { onDelete(comment) },
                    modifier = if (comment.id == restoreId) Modifier.focusRequester(restoreFocus) else Modifier,
                )
            }
        }
    }

    TvTextField(
        label = stringResource(R.string.albums_add_comment),
        value = state.draft,
        onValueChange = model::setDraft,
        imeAction = ImeAction.Send,
        onImeAction = {
            keyboard?.hide()
            // A text field that keeps focus ignores the cleared draft, so hand focus to Send before the comment goes.
            sendFocus.requestFocus()
            model.post()
        },
        modifier = Modifier.padding(horizontal = 6.dp),
    )
    PanelRow(
        label = stringResource(R.string.albums_send),
        icon = AlbumIcons.Send,
        detail = if (state.posting) "…" else null,
        onClick = model::post,
        modifier = Modifier.focusRequester(sendFocus),
    )
}

/** One comment: who, how long ago, the text, and the photo it is about. Own comments are deleted with Select. */
@Composable
private fun CommentRow(
    comment: ActivityItem,
    author: String,
    age: String,
    thumbnailUrl: String?,
    deletable: Boolean,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.Transparent, shape)
            .then(if (focused) Modifier.border(2.dp, ImmichColors.FocusOutline, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .then(if (deletable) Modifier.clickable(onClick = onDelete) else Modifier.focusable())
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (thumbnailUrl != null) {
            AsyncImage(
                model = thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(width = 48.dp, height = 36.dp).clip(RoundedCornerShape(4.dp)).background(ImmichColors.SurfaceVariant),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    author,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ImmichColors.Primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (age.isNotEmpty()) Text(age, fontSize = 12.sp, color = ImmichColors.TextSecondary, maxLines = 1)
            }
            Text(comment.comment.orEmpty(), fontSize = 15.sp, color = ImmichColors.TextPrimary)
        }
        if (deletable) {
            Image(
                AppIcons.Delete,
                contentDescription = null,
                colorFilter = ColorFilter.tint(ImmichColors.TextSecondary),
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun ActivityProblem.text(): String = stringResource(
    when (this) {
        ActivityProblem.COMMENT_FAILED -> R.string.albums_comment_failed
        ActivityProblem.LIKE_FAILED -> R.string.albums_like_failed
        ActivityProblem.DELETE_FAILED -> R.string.albums_delete_comment_failed
    },
)
