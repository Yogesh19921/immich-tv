package app.immichtv.ui.viewer

import kotlin.math.abs
import kotlin.math.max

/**
 * Geometry of the viewer's D-pad zoom. A photo is shown letterboxed (`ContentScale.Fit`) in the viewport; zooming scales
 * that picture around the viewport centre and the arrow keys then pan it, never further than the picture's own edges.
 */
object ZoomMath {
    /** The zoom factors Select cycles through: fit, 2x, 3x, then back to fit. */
    val LEVELS = floatArrayOf(1f, 2f, 3f)

    /** The next level after [current] (wraps to fit). */
    fun nextLevel(current: Float): Float {
        val index = LEVELS.indexOfFirst { abs(it - current) < 0.01f }
        return LEVELS[(index + 1).mod(LEVELS.size)]
    }

    /** Width and height the picture is drawn at when fitted into a [viewW] x [viewH] viewport. */
    fun fittedSize(viewW: Float, viewH: Float, ratio: Float): Pair<Float, Float> {
        if (viewW <= 0f || viewH <= 0f || ratio <= 0f) return 0f to 0f
        return if (ratio >= viewW / viewH) viewW to viewW / ratio else viewH * ratio to viewH
    }

    /**
     * How far (in pixels, each way from the centre) the picture may be moved at zoom [scale]: half of what the zoomed
     * picture is larger than the viewport, and zero in an axis where it still fits.
     */
    fun maxOffset(viewW: Float, viewH: Float, ratio: Float, scale: Float): Pair<Float, Float> {
        val (w, h) = fittedSize(viewW, viewH, ratio)
        return max(0f, (w * scale - viewW) / 2f) to max(0f, (h * scale - viewH) / 2f)
    }

    /** [offset] moved by ([dx], [dy]) and limited to what [maxOffset] allows. */
    fun pan(offset: Pair<Float, Float>, dx: Float, dy: Float, limit: Pair<Float, Float>): Pair<Float, Float> =
        (offset.first + dx).coerceIn(-limit.first, limit.first) to (offset.second + dy).coerceIn(-limit.second, limit.second)

    /** One key press pans this far: a quarter of the viewport. */
    fun step(viewSize: Float): Float = viewSize / 4f
}
