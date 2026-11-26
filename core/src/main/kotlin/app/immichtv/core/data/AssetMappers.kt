package app.immichtv.core.data

import app.immichtv.core.api.generated.AssetResponseDto
import app.immichtv.core.api.generated.AssetTypeEnum
import app.immichtv.core.api.generated.TimeBucketAssetResponseDto

/** Unzips the columnar timeline-bucket response into one [AssetItem] per asset. */
internal fun TimeBucketAssetResponseDto.toAssetItems(): List<AssetItem> = id.indices.map { i ->
    val stackTuple = stack?.getOrNull(i)
    AssetItem(
        id = id[i],
        isVideo = !isImage.getOrElse(i) { true },
        isFavorite = isFavorite.getOrElse(i) { false },
        ratio = ratio.getOrElse(i) { 1.0 }.toFloat().coerceIn(MIN_RATIO, MAX_RATIO),
        thumbHash = thumbhash.getOrNull(i),
        takenAt = ImmichDates.localFromUtc(fileCreatedAt.getOrNull(i), localOffsetHours.getOrNull(i)),
        durationMs = duration.getOrNull(i)?.toLong(),
        livePhotoVideoId = livePhotoVideoId.getOrNull(i),
        ownerId = ownerId.getOrNull(i),
        stackId = stackTuple?.getOrNull(0),
        stackCount = stackTuple?.getOrNull(1)?.toIntOrNull() ?: 0,
        city = city?.getOrNull(i),
        country = country?.getOrNull(i),
    )
}

internal fun AssetResponseDto.toAssetItem(): AssetItem {
    // `width` and `height` have the orientation applied (a phone video held upright is taller than wide). The EXIF size
    // is as stored, so it is turned by the orientation when it is all there is.
    val ratio = ratioOf(width, height)
        ?: exifInfo?.let { ratioOf(it.exifImageWidth, it.exifImageHeight, turned = it.orientation in TURNED_ORIENTATIONS) }
        ?: 1f
    return AssetItem(
        id = id,
        isVideo = type == AssetTypeEnum.VIDEO,
        isFavorite = isFavorite,
        ratio = ratio,
        thumbHash = thumbhash,
        takenAt = ImmichDates.parseLenient(localDateTime),
        durationMs = duration?.toLong(),
        livePhotoVideoId = livePhotoVideoId,
        ownerId = ownerId,
        stackId = stack?.id,
        stackCount = stack?.assetCount ?: 0,
        city = exifInfo?.city,
        country = exifInfo?.country,
    )
}

/** Width / height (height / width when [turned]), or null when either is missing. */
private fun ratioOf(width: Int?, height: Int?, turned: Boolean = false): Float? {
    if (width == null || height == null || width <= 0 || height <= 0) return null
    val ratio = if (turned) height.toFloat() / width else width.toFloat() / height
    return ratio.coerceIn(MIN_RATIO, MAX_RATIO)
}

/** The EXIF orientations, and the rotation angles videos carry in their place, that put the picture on its side. */
private val TURNED_ORIENTATIONS = setOf("5", "6", "7", "8", "90", "-90")

private const val MIN_RATIO = 0.2f
private const val MAX_RATIO = 5f
