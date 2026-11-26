package app.immichtv.ui.people

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.actions.AssetFace
import app.immichtv.core.media.ImageSize
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.theme.ImmichColors
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlin.math.roundToInt

/** Who a face is, for a label: the person's name, "Unknown" for a person without a name, "Unassigned" for no person. */
@Composable
fun faceName(face: AssetFace): String = face.personName
    ?: stringResource(if (face.personId != null) R.string.immich_unknown else R.string.people_face_unassigned)

/**
 * The photo with a frame around every face the server found in it, the [selected] one highlighted, and a caption naming
 * it. The photo is drawn the way the viewer draws it (scaled to fit the screen, black bars around), so the frames are
 * computed with [FaceGeometry] from the image size the faces were detected in. Show it full screen, and step through
 * the faces with [FaceEditorViewModel.select].
 *
 * @param faces the faces in reading order; with none, only the photo is shown
 */
@Composable
fun FaceEditorOverlay(
    assetId: String,
    media: MediaUrls,
    faces: List<AssetFace>,
    selected: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    val frames = remember(faces, viewSize) {
        val shown = faces.firstOrNull()?.let {
            FaceGeometry.fitRect(it.imageWidth, it.imageHeight, viewSize.width.toFloat(), viewSize.height.toFloat())
        }
        faces.map { face -> shown?.let { FaceGeometry.faceRect(face, it) } }
    }
    Box(modifier.fillMaxSize().background(Color.Black).onSizeChanged { viewSize = it }) {
        // The grid thumbnail is usually cached, so it shows instantly while the sharper preview loads.
        AsyncImage(
            model = media.thumbnail(assetId, ImageSize.THUMBNAIL),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        AsyncImage(
            model = ImageRequest.Builder(context).data(media.thumbnail(assetId, ImageSize.PREVIEW)).crossfade(200).build(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        Canvas(Modifier.fillMaxSize()) {
            val thin = 2.dp.toPx()
            val thick = 4.dp.toPx()
            frames.forEachIndexed { index, frame ->
                if (frame == null || index == selected) return@forEachIndexed
                drawRect(Color.White.copy(alpha = 0.7f), Offset(frame.left, frame.top), Size(frame.width, frame.height), style = Stroke(thin))
            }
            frames.getOrNull(selected)?.let { frame ->
                val corner = Offset(frame.left, frame.top)
                val size = Size(frame.width, frame.height)
                drawRect(ImmichColors.Primary.copy(alpha = 0.18f), corner, size)
                drawRect(ImmichColors.Primary, corner, size, style = Stroke(thick))
            }
        }
        frames.forEachIndexed { index, frame ->
            if (frame != null) FaceLabel(faceName(faces[index]), frame, index == selected, viewSize.height)
        }
        faces.getOrNull(selected)?.let { face ->
            FaceCaption(face, selected, faces.size, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** The name of a face under its frame. */
@Composable
private fun FaceLabel(text: String, frame: PixelRect, selected: Boolean, viewHeight: Int) {
    val density = LocalDensity.current
    val gap = with(density) { 4.dp.roundToPx() }
    val labelHeight = with(density) { LABEL_HEIGHT.roundToPx() }
    Text(
        text = text,
        fontSize = 12.sp,
        color = if (selected) ImmichColors.OnPrimary else Color.White,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .offset { IntOffset(frame.left.roundToInt(), (frame.bottom.roundToInt() + gap).coerceAtMost(viewHeight - labelHeight)) }
            .background(if (selected) ImmichColors.Primary else Color.Black.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

private val LABEL_HEIGHT = 22.dp

/** Who the selected face is, which of the faces it is, and the keys. */
@Composable
private fun FaceCaption(face: AssetFace, index: Int, count: Int, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))))
            .padding(top = 36.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (count > 1) Text("◀", fontSize = 16.sp, color = ImmichColors.Primary)
            Text(faceName(face), fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = ImmichColors.TextPrimary, maxLines = 1)
            if (count > 1) Text("▶", fontSize = 16.sp, color = ImmichColors.Primary)
        }
        Text(
            "${index + 1} / $count  ·  ${stringResource(R.string.people_faces_hint)}",
            fontSize = 13.sp,
            color = ImmichColors.TextSecondary,
            maxLines = 1,
        )
    }
}
