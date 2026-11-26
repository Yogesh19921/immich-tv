package app.immichtv.ui.settings

import android.annotation.SuppressLint
import android.content.Context
import coil3.ImageLoader
import com.bumptech.glide.Glide
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** How much space each image cache takes, in bytes. */
data class CacheUsage(val photoDiskBytes: Long, val photoMemoryBytes: Long, val slideshowDiskBytes: Long) {
    /** Disk and memory together: what "clear" gives back. */
    val totalBytes: Long get() = photoDiskBytes + photoMemoryBytes + slideshowDiskBytes
}

/** State of the storage page: [usage] is null until the first measurement is in. */
data class CacheState(val usage: CacheUsage? = null, val clearing: Boolean = false)

/** The image caches of the app: Coil's (browsing) and Glide's (slideshow and screensaver). */
interface ImageCaches {
    suspend fun usage(): CacheUsage

    /** Empties every cache. */
    suspend fun clear()
}

/** "0 B", "512 B", "1.5 KB", "98.7 MB", "1.2 GB" (1024-based, one decimal from KB up). */
internal object ByteFormat {
    private val units = arrayOf("B", "KB", "MB", "GB")

    fun format(bytes: Long, locale: Locale = Locale.getDefault()): String {
        var value = bytes.coerceAtLeast(0L).toDouble()
        var unit = 0
        while (unit < units.lastIndex && roundedToTenths(value) >= 1024.0) {
            value /= 1024.0
            unit++
        }
        return if (unit == 0) "${value.toLong()} B" else String.format(locale, "%.1f %s", value, units[unit])
    }

    private fun roundedToTenths(value: Double) = Math.round(value * 10) / 10.0
}

/** File helpers for a cache directory that something else (Glide) owns. */
internal object CacheFiles {
    fun sizeOf(directory: File): Long = directory.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** Deletes what is inside [directory] but keeps the directory. */
    fun deleteContents(directory: File) {
        directory.listFiles()?.forEach { it.deleteRecursively() }
    }
}

/**
 * [ImageCaches] over the real thing. Glide is only set up once a slideshow or the screensaver has run
 * (`SlideshowNetworking.install`), and setting it up here with its defaults would break that later set-up, so it is
 * only asked to clear itself when it is already running. Otherwise its disk cache is just a folder that nobody has
 * open, which is emptied directly.
 */
internal class AndroidImageCaches(
    context: Context,
    private val imageLoader: () -> ImageLoader,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val main: CoroutineDispatcher = Dispatchers.Main,
) : ImageCaches {
    private val app = context.applicationContext
    private val slideshowDirectory = File(app.cacheDir, SLIDESHOW_CACHE_DIR)

    override suspend fun usage(): CacheUsage = withContext(io) {
        val loader = imageLoader()
        CacheUsage(
            photoDiskBytes = loader.diskCache?.size ?: 0L,
            photoMemoryBytes = loader.memoryCache?.size ?: 0L,
            slideshowDiskBytes = CacheFiles.sizeOf(slideshowDirectory),
        )
    }

    override suspend fun clear() {
        withContext(io) {
            val loader = imageLoader()
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
        }
        // Glide asserts the main thread for its memory cache and a background thread for its disk cache.
        withContext(main) {
            if (glideIsRunning()) Glide.get(app).clearMemory()
        }
        withContext(io) {
            if (glideIsRunning()) Glide.get(app).clearDiskCache() else CacheFiles.deleteContents(slideshowDirectory)
        }
    }

    @SuppressLint("VisibleForTests") // the only way to ask without initialising Glide
    private fun glideIsRunning(): Boolean = Glide.isInitialized()

    companion object {
        /** The folder `SlideshowNetworking` gives Glide's disk cache inside the app's cache directory. */
        const val SLIDESHOW_CACHE_DIR = "slideshow_images"
    }
}
