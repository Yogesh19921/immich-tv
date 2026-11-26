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
 * and show the small thumbnail as the poster until the first frame. With [textureForVideos] every video is drawn in a
 * TextureView, otherwise only the vertical ones are (see [VERTICAL_VIDEO_ORIENTATION]).
 */
fun AssetItem.toSliderItem(media: MediaUrls, textureForVideos: Boolean = false): SliderItem {
    val preview = media.thumbnail(id, ImageSize.PREVIEW)
    return SliderItem(
        id = id,
        url = if (isVideo) media.videoPlayback(id) else preview,
        type = if (isVideo) SliderItemType.VIDEO else SliderItemType.IMAGE,
        orientation = if (isVideo && (isVertical || textureForVideos)) VERTICAL_VIDEO_ORIENTATION else UPRIGHT_ORIENTATION,
        metaData = overlayMetaData(),
        thumbnailUrl = if (isVideo) media.thumbnail(id, ImageSize.THUMBNAIL) else preview,
        isPanorama = isImage && ratio >= PANORAMA_RATIO,
        isFavorite = isFavorite,
    )
}

/**
 * What the slider reads as the EXIF orientation of a slide. It only uses it to pick how a video is drawn: orientation 1
 * gets a SurfaceView (a hardware video layer, the cheapest), anything else a TextureView (drawn into the app's own
 * window). Vertical phone videos must not use a SurfaceView: on TV hardware (Sony Android 9, Fire TV) the layer comes out
 * stretched and turned on its side while the canvas stays vertical, because their video path ignores the rotation flag.
 * A TextureView does not go through that path. (6 = "rotated 90 degrees"; the slider does not look at the value.)
 */
internal const val VERTICAL_VIDEO_ORIENTATION = 6
internal const val UPRIGHT_ORIENTATION = 1

fun AssetItem.toSliderItemViewHolder(media: MediaUrls, textureForVideos: Boolean = false): SliderItemViewHolder =
    SliderItemViewHolder(toSliderItem(media, textureForVideos))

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
