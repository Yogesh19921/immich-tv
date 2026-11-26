package app.immichtv.slideshow

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How long the cross-fade between two assets lasts. */
enum class TransitionSpeed(val millis: Int) {
    OFF(0),
    FAST(400),
    NORMAL(1_000),
    SLOW(2_000),
}

/** What the screensaver shows. */
enum class ScreensaverSourceType {
    /** Random assets from the whole library. */
    RANDOM,
    FAVORITES,

    /** One album, see [ScreensaverSettings.albumId]. */
    ALBUM,

    /** The whole library in timeline order. */
    ALL_PHOTOS,
}

/** How a slideshow plays, independent of what it plays. Immutable; change it through [SlideshowSettingsRepository]. */
data class SlideshowSettings(
    val intervalSeconds: Int = DEFAULT_INTERVAL_SECONDS,
    val shuffle: Boolean = false,
    val includeVideos: Boolean = true,
    val playVideoSound: Boolean = true,
    /** Slow zoom and pan over photos. */
    val kenBurns: Boolean = true,
    /** Date and place of the current asset at the bottom of the screen. */
    val showOverlay: Boolean = true,
    val transition: TransitionSpeed = TransitionSpeed.NORMAL,
    /**
     * For devices where the Java heap is the limit (Fire TV Stick: 192 MB): smaller image caches, 16-bit decoding,
     * no zoom and pan, a shorter playlist and a smaller video buffer.
     */
    val lowMemory: Boolean = false,
) {
    val onlyPhotos: Boolean get() = !includeVideos

    fun normalized(): SlideshowSettings = copy(intervalSeconds = intervalSeconds.coerceIn(MIN_INTERVAL_SECONDS, MAX_INTERVAL_SECONDS))

    companion object {
        const val DEFAULT_INTERVAL_SECONDS = 8
        const val MIN_INTERVAL_SECONDS = 2
        const val MAX_INTERVAL_SECONDS = 300
    }
}

/** The screensaver: [playback] plus what to show. [albumId] is only used by [ScreensaverSourceType.ALBUM]. */
data class ScreensaverSettings(
    val playback: SlideshowSettings = SlideshowSettings(
        intervalSeconds = DEFAULT_INTERVAL_SECONDS,
        shuffle = true,
        includeVideos = false,
        playVideoSound = false,
    ),
    val source: ScreensaverSourceType = ScreensaverSourceType.RANDOM,
    val albumId: String? = null,
    val albumName: String? = null,
) {
    companion object {
        /** A screensaver is ambient: each photo stays longer than in a slideshow someone is watching and steering. */
        const val DEFAULT_INTERVAL_SECONDS = 15
    }

    val onlyPhotos: Boolean get() = playback.onlyPhotos

    fun withOnlyPhotos(onlyPhotos: Boolean) = copy(playback = playback.copy(includeVideos = !onlyPhotos))

    /** What the dream plays; an album screensaver without a chosen album shows random assets instead of nothing. */
    fun toSource(): SlideshowSource = when (source) {
        ScreensaverSourceType.RANDOM -> SlideshowSource.Random
        ScreensaverSourceType.FAVORITES -> SlideshowSource.Favorites
        ScreensaverSourceType.ALBUM -> albumId?.let { SlideshowSource.Album(it, albumName.orEmpty()) } ?: SlideshowSource.Random
        ScreensaverSourceType.ALL_PHOTOS -> SlideshowSource.MainTimeline()
    }
}

/**
 * Persists [SlideshowSettings] (in the app) and [ScreensaverSettings] (in the DreamService) in one SharedPreferences
 * file and exposes them as [StateFlow]s. Several instances over the same preferences stay in sync.
 */
class SlideshowSettingsRepository(
    private val prefs: SharedPreferences,
    private val defaults: Defaults = Defaults(),
) {
    /** Device-dependent default values. */
    data class Defaults(val kenBurns: Boolean = true, val lowMemory: Boolean = false) {
        fun slideshow() = SlideshowSettings(kenBurns = kenBurns, lowMemory = lowMemory)

        fun screensaver() = ScreensaverSettings(
            playback = SlideshowSettings(
                intervalSeconds = ScreensaverSettings.DEFAULT_INTERVAL_SECONDS,
                shuffle = true,
                includeVideos = false,
                playVideoSound = false,
                kenBurns = kenBurns,
                lowMemory = lowMemory,
            ),
        )

        companion object {
            /** Zoom and pan redraws a full-screen bitmap every frame: only on Android 8+, where bitmaps are off the Java heap. */
            fun forDevice(sdkInt: Int, isLowRamDevice: Boolean) = Defaults(kenBurns = sdkInt >= 26, lowMemory = isLowRamDevice)
        }
    }

    private val _slideshow = MutableStateFlow(readSlideshow())
    val slideshow: StateFlow<SlideshowSettings> = _slideshow.asStateFlow()

    private val _screensaver = MutableStateFlow(readScreensaver())
    val screensaver: StateFlow<ScreensaverSettings> = _screensaver.asStateFlow()

    // Kept in a field: SharedPreferences holds listeners weakly.
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        _slideshow.value = readSlideshow()
        _screensaver.value = readScreensaver()
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun updateSlideshow(change: (SlideshowSettings) -> SlideshowSettings) {
        val updated = change(_slideshow.value).normalized()
        write(APP, updated)
        _slideshow.value = updated
    }

    fun updateScreensaver(change: (ScreensaverSettings) -> ScreensaverSettings) {
        val updated = change(_screensaver.value).let { it.copy(playback = it.playback.normalized()) }
        write(DREAM, updated.playback)
        prefs.edit()
            .putString(DREAM + KEY_SOURCE, updated.source.name)
            .putString(DREAM + KEY_ALBUM_ID, updated.albumId)
            .putString(DREAM + KEY_ALBUM_NAME, updated.albumName)
            .apply()
        _screensaver.value = updated
    }

    private fun readSlideshow() = read(APP, defaults.slideshow())

    private fun readScreensaver(): ScreensaverSettings {
        val base = defaults.screensaver()
        return ScreensaverSettings(
            playback = read(DREAM, base.playback),
            source = readEnum(DREAM + KEY_SOURCE, base.source),
            albumId = prefs.getString(DREAM + KEY_ALBUM_ID, null),
            albumName = prefs.getString(DREAM + KEY_ALBUM_NAME, null),
        )
    }

    private fun read(prefix: String, base: SlideshowSettings) = SlideshowSettings(
        intervalSeconds = prefs.getInt(prefix + KEY_INTERVAL, base.intervalSeconds),
        shuffle = prefs.getBoolean(prefix + KEY_SHUFFLE, base.shuffle),
        includeVideos = prefs.getBoolean(prefix + KEY_VIDEOS, base.includeVideos),
        playVideoSound = prefs.getBoolean(prefix + KEY_SOUND, base.playVideoSound),
        kenBurns = prefs.getBoolean(prefix + KEY_KEN_BURNS, base.kenBurns),
        showOverlay = prefs.getBoolean(prefix + KEY_OVERLAY, base.showOverlay),
        transition = readEnum(prefix + KEY_TRANSITION, base.transition),
        lowMemory = prefs.getBoolean(prefix + KEY_LOW_MEMORY, base.lowMemory),
    ).normalized()

    private fun write(prefix: String, s: SlideshowSettings) {
        prefs.edit()
            .putInt(prefix + KEY_INTERVAL, s.intervalSeconds)
            .putBoolean(prefix + KEY_SHUFFLE, s.shuffle)
            .putBoolean(prefix + KEY_VIDEOS, s.includeVideos)
            .putBoolean(prefix + KEY_SOUND, s.playVideoSound)
            .putBoolean(prefix + KEY_KEN_BURNS, s.kenBurns)
            .putBoolean(prefix + KEY_OVERLAY, s.showOverlay)
            .putString(prefix + KEY_TRANSITION, s.transition.name)
            .putBoolean(prefix + KEY_LOW_MEMORY, s.lowMemory)
            .apply()
    }

    private inline fun <reified E : Enum<E>> readEnum(key: String, default: E): E =
        prefs.getString(key, null)?.let { name -> enumValues<E>().firstOrNull { it.name == name } } ?: default

    companion object {
        private const val PREFS_NAME = "immichtv_slideshow"
        private const val APP = "app."
        private const val DREAM = "dream."
        private const val KEY_INTERVAL = "interval"
        private const val KEY_SHUFFLE = "shuffle"
        private const val KEY_VIDEOS = "videos"
        private const val KEY_SOUND = "sound"
        private const val KEY_KEN_BURNS = "ken_burns"
        private const val KEY_OVERLAY = "overlay"
        private const val KEY_TRANSITION = "transition"
        private const val KEY_LOW_MEMORY = "low_memory"
        private const val KEY_SOURCE = "source"
        private const val KEY_ALBUM_ID = "album_id"
        private const val KEY_ALBUM_NAME = "album_name"

        @Volatile
        private var instance: SlideshowSettingsRepository? = null

        /** The process-wide instance, shared by the slideshow screen, the DreamService and the settings UI. */
        fun get(context: Context): SlideshowSettingsRepository = instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

        private fun create(context: Context): SlideshowSettingsRepository {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            return SlideshowSettingsRepository(
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
                Defaults.forDevice(Build.VERSION.SDK_INT, activityManager?.isLowRamDevice == true),
            )
        }
    }
}
