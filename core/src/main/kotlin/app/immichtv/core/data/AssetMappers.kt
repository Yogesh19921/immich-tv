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
    val w = width ?: exifInfo?.exifImageWidth
    val h = height ?: exifInfo?.exifImageHeight
    return AssetItem(
        id = id,
        isVideo = type == AssetTypeEnum.VIDEO,
        isFavorite = isFavorite,
        ratio = if (w != null && h != null && w > 0 && h > 0) (w.toFloat() / h).coerceIn(MIN_RATIO, MAX_RATIO) else 1f,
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

private const val MIN_RATIO = 0.2f
private const val MAX_RATIO = 5f
