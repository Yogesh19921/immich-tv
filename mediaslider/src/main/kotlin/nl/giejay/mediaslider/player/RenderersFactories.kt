package nl.giejay.mediaslider.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.RenderersFactory
import nl.giejay.mediaslider.BuildConfig

// IMMICH-TV: new file, not part of upstream MediaSliderView.

/**
 * The renderers every video page of the slider uses unless [nl.giejay.mediaslider.config.MediaSliderConfiguration.renderersFactory]
 * says otherwise: the NextLib based [AmlogicSafeRenderersFactory] (upstream behaviour), or
 * [AmlogicSafeMediaCodecRenderersFactory] when the module is built with `-Pimmichtv.mediaslider.ffmpeg=false`.
 *
 * Kept in its own function so that [AmlogicSafeRenderersFactory], the only class that needs NextLib at run
 * time, is never loaded when the dependency is absent.
 */
@OptIn(UnstableApi::class)
internal fun defaultRenderersFactory(context: Context): RenderersFactory =
    if (BuildConfig.FFMPEG_DECODERS) AmlogicSafeRenderersFactory(context) else AmlogicSafeMediaCodecRenderersFactory(context)
