package app.immichtv.slideshow

import app.immichtv.core.data.AssetItem
import app.immichtv.core.media.ImageSize
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.common.Formatters
import nl.giejay.mediaslider.model.MetaDataProvider
import nl.giejay.mediaslider.model.MetaDataType
import nl.giejay.mediaslider.model.SliderItem
import nl.giejay.mediaslider.model.SliderItemType
import nl.giejay.mediaslider.model.SliderItemViewHolder
import nl.giejay.mediaslider.model.StaticMetaDataProvider

/** Width / height from which a photo is treated as a panorama (the slider may pan across those). */
private const val PANORAMA_RATIO = 2f

/**
 * One slide for the media slider.
 *
 * Photos use the server's 1440 px preview both as the image and as the "thumbnail" (the slider is configured to
 * load only thumbnails), so a slide never downloads or decodes more than that. Videos stream the playback rendition
 * and show the small thumbnail as the poster until the first frame.
 */
fun AssetItem.toSliderItem(media: MediaUrls): SliderItem {
    val preview = media.thumbnail(id, ImageSize.PREVIEW)
    return SliderItem(
        id = id,
        url = if (isVideo) media.videoPlayback(id) else preview,
        type = if (isVideo) SliderItemType.VIDEO else SliderItemType.IMAGE,
        // EXIF orientation 1: the slider uses a SurfaceView for videos (hardware overlay) and falls back to a
        // TextureView by itself if the decoder fails.
        orientation = 1,
        metaData = overlayMetaData(),
        thumbnailUrl = if (isVideo) media.thumbnail(id, ImageSize.THUMBNAIL) else preview,
        isPanorama = isImage && ratio >= PANORAMA_RATIO,
        isFavorite = isFavorite,
    )
}

fun AssetItem.toSliderItemViewHolder(media: MediaUrls): SliderItemViewHolder = SliderItemViewHolder(toSliderItem(media))

/** The date the photo was taken, e.g. `Apr 30, 2025` (localized), or null when unknown. */
fun AssetItem.overlayDate(): String? = Formatters.date(takenAt)

/** `City, Country`, either part alone, or null when the asset has no place. */
fun AssetItem.overlayPlace(): String? =
    listOfNotNull(city, country).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { null }

/** What the metadata overlay shows for this asset: DATE on the first line, CITY (city and country) below it. */
fun AssetItem.overlayMetaData(): Map<MetaDataType, MetaDataProvider> = buildMap {
    overlayDate()?.let { put(MetaDataType.DATE, StaticMetaDataProvider(it)) }
    overlayPlace()?.let { put(MetaDataType.CITY, StaticMetaDataProvider(it)) }
}
