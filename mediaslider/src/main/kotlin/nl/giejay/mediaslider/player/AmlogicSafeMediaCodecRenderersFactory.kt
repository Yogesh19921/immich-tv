package nl.giejay.mediaslider.player

import android.content.Context
import android.os.Handler
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import timber.log.Timber

// IMMICH-TV: new file, not part of upstream MediaSliderView.

/**
 * [AmlogicSafeRenderersFactory] without NextLib: the stock Media3 renderers (hardware MediaCodec) with
 * the same [FrameRateClampingVideoRenderer] swap. The slider uses it by default when the module is built
 * with `immichtv.mediaslider.ffmpeg=false`, in which case the FFmpeg native libraries are not packaged.
 */
@UnstableApi
class AmlogicSafeMediaCodecRenderersFactory(context: Context) : DefaultRenderersFactory(context) {

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>
    ) {
        super.buildVideoRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            allowedVideoJoiningTimeMs,
            out
        )
        // Replace the exact stock renderer (subclasses are untouched), as AmlogicSafeRenderersFactory does
        val index = out.indexOfFirst { it.javaClass == MediaCodecVideoRenderer::class.java }
        if (index == -1) {
            Timber.w("Stock MediaCodecVideoRenderer not found, frame rate clamp inactive")
            return
        }
        out[index] = FrameRateClampingVideoRenderer(
            context,
            mediaCodecSelector,
            allowedVideoJoiningTimeMs,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY
        )
    }
}
