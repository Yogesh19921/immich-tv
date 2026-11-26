package app.immichtv.ui.player

import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * What the player knows about the video on screen, for the info overlay (Menu key in the player) and the log
 * (`adb logcat -s PlayerInfo`). Everything is plain data so the text can be tested without a player.
 *
 * "Stream" is what the file says, "shown" is what the player lays out: Media3 swaps width and height of a stream that
 * carries a 90 or 270 degree rotation flag, because it expects the decoder to turn the picture. If a device's decoder
 * does not, the layout is portrait while the picture is still landscape, so the two shapes side by side are the first
 * thing to look at when a video looks stretched or sideways.
 */
data class VideoDiagnostics(
    val mimeType: String? = null,
    val codecs: String? = null,
    val streamWidth: Int = 0,
    val streamHeight: Int = 0,
    /** The clockwise rotation flag of the file (0, 90, 180 or 270). */
    val rotationDegrees: Int = 0,
    val pixelRatio: Float = 1f,
    val frameRate: Float = 0f,
    val bitrate: Int = 0,
    val dynamicRange: String? = null,
    val decoder: String? = null,
    /** The video size the layout is based on (after the rotation and the pixel ratio the player applied). */
    val shownWidth: Int = 0,
    val shownHeight: Int = 0,
    /** The pixel ratio the player reports for the shown video (the stream's, inverted when it turned the picture). */
    val shownPixelRatio: Float = 1f,
    /** What the video is drawn into: `SurfaceView` (a hardware video layer) or `TextureView` (the app's own window). */
    val surface: String? = null,
    /** Frames the player had to skip since the video started (it could not keep up). */
    val droppedFrames: Int = 0,
) {
    val hasVideo: Boolean get() = streamWidth > 0 || shownWidth > 0

    /** The shape (width / height) the video gets on screen, with non-square pixels taken into account. */
    val shownAspect: Float
        get() = if (shownWidth > 0 && shownHeight > 0) shownWidth * shownPixelRatio / shownHeight else 0f

    /** True when the player laid the video out in a different orientation than the pixels of the stream have. */
    val layoutIsTurned: Boolean
        get() = streamWidth > 0 && shownWidth > 0 && (streamWidth > streamHeight) != (shownWidth > shownHeight)

    /**
     * The overlay text, one entry per line. [display] describes the output (like `3840x2160 @ 60 Hz`); the video is
     * laid out to fit inside a window of [windowWidth] x [windowHeight] pixels, which is also reported.
     */
    fun lines(display: String?, windowWidth: Int, windowHeight: Int): List<String> = buildList {
        if (!hasVideo) {
            add("No video yet")
        } else {
            add(listOfNotNull(codecLabel(mimeType), codecs, dynamicRange).joinToString("  "))
            add(
                buildString {
                    append("stream ${streamWidth}x$streamHeight")
                    append("  rotation flag $rotationDegrees°")
                    if (pixelRatio != 1f) append("  pixel ratio ${"%.2f".format(Locale.US, pixelRatio)}")
                    if (frameRate > 0f) append("  ${"%.1f".format(Locale.US, frameRate)} fps")
                    if (bitrate > 0) append("  ${"%.1f".format(Locale.US, bitrate / 1_000_000f)} Mbit/s")
                },
            )
            add(
                buildString {
                    append("player lays out ${shownWidth}x$shownHeight")
                    append(" (${shape(shownAspect)})")
                    if (layoutIsTurned) append("  = turned: expects the decoder to rotate")
                },
            )
            decoder?.let { add("decoder $it") }
            surface?.let { add("draws into a $it" + if (droppedFrames > 0) "  (dropped $droppedFrames frames)" else "") }
            val (layoutWidth, layoutHeight) = fitInside(shownAspect, windowWidth, windowHeight)
            add("fits as ${layoutWidth}x$layoutHeight px in the ${windowWidth}x$windowHeight window")
        }
        display?.let { add("display $it") }
    }

    companion object {
        val EMPTY = VideoDiagnostics()

        /** A readable name for a MIME type like `video/hevc`. */
        fun codecLabel(mimeType: String?): String = when (mimeType) {
            null -> "?"
            "video/avc" -> "H.264"
            "video/hevc" -> "HEVC (H.265)"
            "video/x-vnd.on2.vp9" -> "VP9"
            "video/av01" -> "AV1"
            else -> mimeType
        }

        /** `landscape 16:9`, `portrait 9:16`, `square`: a shape in words, [aspect] being width / height. */
        fun shape(aspect: Float): String = when {
            aspect <= 0f -> "unknown shape"
            aspect > 1.02f -> "landscape ${"%.2f".format(Locale.US, aspect)}:1"
            aspect < 0.98f -> "portrait 1:${"%.2f".format(Locale.US, 1f / aspect)}"
            else -> "square"
        }

        /** The size of a picture of the given shape scaled to fit inside a box, as [ContentScale.Fit][androidx.compose.ui.layout.ContentScale.Fit] does. */
        fun fitInside(aspect: Float, boxWidth: Int, boxHeight: Int): Pair<Int, Int> {
            if (aspect <= 0f || boxWidth <= 0 || boxHeight <= 0) return 0 to 0
            val width = min(boxWidth.toFloat(), boxHeight * aspect)
            return width.roundToInt() to (width / aspect).roundToInt()
        }
    }
}
