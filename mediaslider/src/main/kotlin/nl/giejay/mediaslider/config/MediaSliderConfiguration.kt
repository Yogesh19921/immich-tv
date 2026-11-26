package nl.giejay.mediaslider.config

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.RenderersFactory
import nl.giejay.mediaslider.adapter.MetaDataItem
import nl.giejay.mediaslider.model.SliderItemViewHolder
import nl.giejay.mediaslider.player.defaultRenderersFactory
import nl.giejay.mediaslider.plugin.SliderControllerPlugin
import nl.giejay.mediaslider.plugin.SliderKeyEventPlugin
import nl.giejay.mediaslider.plugin.SliderViewPlugin
import nl.giejay.mediaslider.transformations.GlideTransformations
import nl.giejay.mediaslider.util.LoadMore

@OptIn(UnstableApi::class) // IMMICH-TV: renderersFactory / loadControl expose Media3 unstable types
class MediaSliderConfiguration(
    val startPosition: Int,
    val interval: Int,
    val isOnlyUseThumbnails: Boolean,
    var isVideoSoundEnable: Boolean,
    var items: List<SliderItemViewHolder>,
    var loadMore: LoadMore?,
    var onAssetSelected: (SliderItemViewHolder) -> Unit = {},
    val animationSpeedMillis: Int,
    val maxCutOffHeight: Int,
    val maxCutOffWidth: Int,
    val glideTransformation: GlideTransformations,
    val gradiantOverlay: Boolean,
    val enableSlideAnimation: Boolean,
    val metaDataConfig: List<MetaDataItem>,
    val zoomAndScrollPanorama: Boolean,
    val zoomEffectPercent: Int,
    val panEffectPercent: Int,
    val useLargeVideoBuffer: Boolean = false,
    /** When true, D-pad Left/Right seek in video; when false (default), they change assets. */
    val dpadSeeksInVideo: Boolean = false,
    /** When true, [nl.giejay.mediaslider.plugin.DateOverlayViewPlugin] shows DATE at the top. */
    val showDateTopLeft: Boolean = false,
    var controllerPlugins: List<SliderControllerPlugin> = emptyList(),
    var viewPlugins: List<SliderViewPlugin<*>> = emptyList(),
    var keyEventPlugins: List<SliderKeyEventPlugin> = emptyList(),
    // IMMICH-TV: builds the ExoPlayer renderers for each video page; see nl.giejay.mediaslider.player.defaultRenderersFactory
    val renderersFactory: (Context) -> RenderersFactory = ::defaultRenderersFactory,
    // IMMICH-TV: builds the LoadControl of each video player and wins over useLargeVideoBuffer. Media3 buffers video
    // in the Java heap: DefaultLoadControl grows to about 137 MiB, useLargeVideoBuffer to 384 MiB or more.
    val loadControl: (() -> LoadControl)? = null,
    // IMMICH-TV: dissolve from page to page (see FadePageTransformer) instead of sliding; the speed is animationSpeedMillis.
    val fadeTransition: Boolean = false
) {
    val isGradiantOverlayVisible: Boolean
        get() = (metaDataConfig.isNotEmpty()) && this.gradiantOverlay
}
