package app.immichtv.slideshow

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Looper
import app.immichtv.BuildConfig
import com.bumptech.glide.Glide
import com.bumptech.glide.GlideBuilder
import com.bumptech.glide.MemoryCategory
import com.bumptech.glide.integration.okhttp3.OkHttpUrlLoader
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.cache.InternalCacheDiskCacheFactory
import com.bumptech.glide.load.engine.cache.MemorySizeCalculator
import com.bumptech.glide.load.model.GlideUrl
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy
import com.bumptech.glide.request.RequestOptions
import okhttp3.OkHttpClient
import timber.log.Timber
import java.io.InputStream

/**
 * Wires the media slider's image loader (Glide) to the app: images go through the shared [OkHttpClient], so the
 * `Authorization: Bearer` interceptor applies, and the caches are sized for a device with a small Java heap.
 *
 * Glide is only used by the slideshow and the screensaver (the rest of the app uses Coil), so it is configured
 * lazily by [install], which both call before they create a slider. It must run before anything else touches
 * `Glide.get()`; a later call is harmless.
 */
object SlideshowNetworking {
    private const val DISK_CACHE_DIR = "slideshow_images"
    private const val DISK_CACHE_BYTES = 128L * 1024 * 1024
    private const val LOW_MEMORY_DISK_CACHE_BYTES = 64L * 1024 * 1024

    private val lock = Any()
    private var installed = false

    /**
     * Configures Glide on the first call; every call applies the memory category for [lowMemory].
     *
     * What differs from Glide's defaults:
     * - the OkHttp [okHttp] client loads every URL (Bearer token, user agent, timeouts);
     * - bitmaps are never decoded larger than the screen needs (`CENTER_INSIDE`; with the slider's `.transform()` the
     *   default would up-scale a 1080x1440 portrait photo to a 19 MB bitmap);
     * - the memory cache is 2 screens (1 in low-memory mode) and the bitmap pool 2 screens below Android 8, where bitmaps
     *   live on the Java heap (Glide's default is 4), 1 screen above;
     * - the disk cache is 128 MB (64 MB in low-memory mode) instead of 250 MB;
     * - low-memory mode also decodes to RGB_565 and halves the caches again.
     *
     * The first call decides the cache sizes and the decode format for the lifetime of the process. In the debug and
     * perf builds it also plants a Timber tree so that the slider's own log lines (failed images, player errors) show up
     * in logcat.
     *
     * **Main thread only**: Glide's memory category (set at the end) asserts it, so call this before switching to a
     * background dispatcher.
     */
    @SuppressLint("VisibleForTests") // Glide.init is the only way to configure Glide without the annotation processor
    fun install(context: Context, okHttp: OkHttpClient, lowMemory: Boolean = false) {
        check(Looper.myLooper() == Looper.getMainLooper()) { "SlideshowNetworking.install must be called on the main thread" }
        val app = context.applicationContext
        synchronized(lock) {
            if (!installed) {
                // The slider reports image and player errors through Timber; make them visible in the builds that are
                // meant for checking on a device (debug and perf).
                if (BuildConfig.DEBUG_SCREENS && Timber.treeCount == 0) Timber.plant(Timber.DebugTree())
                val sizes = MemorySizeCalculator.Builder(app)
                    .setMemoryCacheScreens(if (lowMemory) 1f else 2f)
                    .setBitmapPoolScreens(if (lowMemory || Build.VERSION.SDK_INT >= 26) 1f else 2f)
                    .build()
                val options = RequestOptions()
                    .downsample(DownsampleStrategy.CENTER_INSIDE)
                    .format(if (lowMemory) DecodeFormat.PREFER_RGB_565 else DecodeFormat.DEFAULT)
                val diskBytes = if (lowMemory) LOW_MEMORY_DISK_CACHE_BYTES else DISK_CACHE_BYTES
                Glide.init(
                    app,
                    GlideBuilder()
                        .setMemorySizeCalculator(sizes)
                        .setDiskCache(InternalCacheDiskCacheFactory(app, DISK_CACHE_DIR, diskBytes))
                        .setDefaultRequestOptions(options),
                )
                Glide.get(app).registry.replace(GlideUrl::class.java, InputStream::class.java, OkHttpUrlLoader.Factory(okHttp))
                installed = true
            }
        }
        Glide.get(app).setMemoryCategory(if (lowMemory) MemoryCategory.LOW else MemoryCategory.NORMAL)
    }

    /** Drops Glide's in-memory bitmaps (not the disk cache) when a slideshow ends, to hand the heap back. Main thread. */
    fun release(context: Context) {
        val ready = synchronized(lock) { installed }
        if (ready) Glide.get(context.applicationContext).clearMemory()
    }
}
