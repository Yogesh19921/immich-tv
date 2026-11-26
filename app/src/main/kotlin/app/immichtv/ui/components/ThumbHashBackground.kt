package app.immichtv.ui.components

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import app.immichtv.core.media.ThumbHash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Decoded ThumbHash placeholders, cached so scrolling back and forth never decodes twice. */
object ThumbHashCache {
    // 16 px placeholders are ~1 KB each; the cap bounds the cache at a few MB.
    private const val SIDE = 16
    private val cache = LruCache<String, ImageBitmap>(1500)

    fun peek(hash: String): ImageBitmap? = cache.get(hash)

    suspend fun load(hash: String): ImageBitmap? {
        cache.get(hash)?.let { return it }
        val bitmap = withContext(Dispatchers.Default) {
            val image = ThumbHash.decodeBase64(hash, maxSide = SIDE) ?: return@withContext null
            Bitmap.createBitmap(image.argb, image.width, image.height, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
        if (bitmap != null) cache.put(hash, bitmap)
        return bitmap
    }
}

/** Draws the blurred ThumbHash preview of an asset while its real image loads. */
@Composable
fun ThumbHashBackground(hash: String?, modifier: Modifier = Modifier) {
    if (hash == null) return
    val bitmap by produceState(initialValue = ThumbHashCache.peek(hash), key1 = hash) {
        if (value == null) value = ThumbHashCache.load(hash)
    }
    bitmap?.let {
        Image(
            bitmap = it,
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.Low,
        )
    }
}
