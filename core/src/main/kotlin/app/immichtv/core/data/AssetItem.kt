package app.immichtv.core.data

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.math.roundToLong

/** One photo or video as the UI needs it, independent of which endpoint it came from. */
data class AssetItem(
    val id: String,
    val isVideo: Boolean,
    val isFavorite: Boolean = false,
    /** Width divided by height (1.0 when unknown). */
    val ratio: Float = 1f,
    val thumbHash: String? = null,
    /** Local wall-clock time the photo was taken (what the photographer saw on their clock). */
    val takenAt: LocalDateTime? = null,
    val durationMs: Long? = null,
    val livePhotoVideoId: String? = null,
    val ownerId: String? = null,
    val stackId: String? = null,
    val stackCount: Int = 0,
    val city: String? = null,
    val country: String? = null,
) {
    val isImage: Boolean get() = !isVideo
    val isLivePhoto: Boolean get() = livePhotoVideoId != null

    /**
     * Taller than wide as the viewer sees it, i.e. a phone held upright. The server reports [ratio] with the file's
     * rotation applied, so a portrait phone video is vertical here even when its pixels are stored sideways.
     */
    val isVertical: Boolean get() = ratio > 0f && ratio < 1f
}

internal object ImmichDates {

    /** Parses `2025-04-30T00:13:05`, `...05.123`, `...05Z` and `...05+02:00` into local date-time fields as written. */
    fun parseLenient(value: String?): LocalDateTime? {
        if (value.isNullOrBlank()) return null
        return runCatching { LocalDateTime.parse(value) }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(value).toLocalDateTime() }.getOrNull()
            ?: runCatching { Instant.parse(value).atOffset(ZoneOffset.UTC).toLocalDateTime() }.getOrNull()
    }

    /**
     * Timeline buckets give the capture instant in UTC plus the UTC offset (hours, may be fractional)
     * at the place it was taken; adding the offset yields the photographer's local time.
     */
    fun localFromUtc(fileCreatedAtUtc: String?, offsetHours: Double?): LocalDateTime? {
        val utc = parseLenient(fileCreatedAtUtc) ?: return null
        return utc.plusSeconds(((offsetHours ?: 0.0) * 3600).roundToLong())
    }
}
