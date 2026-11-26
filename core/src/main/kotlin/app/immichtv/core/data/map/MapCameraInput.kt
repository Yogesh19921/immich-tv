package app.immichtv.core.data.map

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

/**
 * How far a D-pad driven camera may wander from the photos. Without a touchscreen, holding an arrow key can
 * carry the view over an empty ocean with nothing left to steer back by, so the camera centre stays within a
 * margin of the area the markers cover.
 */
class CameraLimits private constructor(
    private val south: Double,
    private val north: Double,
    private val west: Double,
    private val east: Double,
    private val limitLongitude: Boolean,
) {
    /** [point] pulled back inside the limits. Limited longitudes are wrapped into [-180, 180) first. */
    fun clamp(point: GeoPoint): GeoPoint {
        val latitude = point.latitude.coerceIn(south, north)
        if (!limitLongitude) return GeoPoint(latitude, point.longitude)
        return GeoPoint(latitude, GeoBounds.wrapLongitude(point.longitude).coerceIn(west, east))
    }

    companion object {
        /** The least the camera may roam beyond the photos, however few or close together they are. */
        const val MIN_MARGIN_DEGREES = 2.0

        /** Web Mercator, and so the map, ends at about 85 degrees. */
        private const val MAX_LATITUDE = 85.0

        /**
         * The photos' [bounds] plus [marginShare] of their size on every side (at least [MIN_MARGIN_DEGREES]).
         * Longitude is left free when the photos span more than half the world or the margin would reach the
         * antimeridian, where "the other side" of the limits is the wrong way round.
         */
        fun around(bounds: GeoBounds, marginShare: Double = 0.5): CameraLimits {
            val latMargin = max((bounds.north - bounds.south) * marginShare, MIN_MARGIN_DEGREES)
            val lonSpan = bounds.east - bounds.west
            val lonMargin = max(lonSpan * marginShare, MIN_MARGIN_DEGREES)
            val west = bounds.west - lonMargin
            val east = bounds.east + lonMargin
            return CameraLimits(
                south = (bounds.south - latMargin).coerceAtLeast(-MAX_LATITUDE),
                north = (bounds.north + latMargin).coerceAtMost(MAX_LATITUDE),
                west = west,
                east = east,
                limitLongitude = lonSpan <= 180.0 && west >= -180.0 && east <= 180.0,
            )
        }
    }
}

/**
 * Turns "pan this far" requests into smooth motion. Each request adds to a pending distance that successive
 * frames consume exponentially (quickly at first, settling softly), so a tap glides instead of jumping and a held
 * key flows instead of stepping. Pure arithmetic: whoever owns the frame clock calls [advance] and moves the
 * camera by [stepX] and [stepY].
 */
class PanGlide(
    private val timeConstantMs: Float = DEFAULT_TIME_CONSTANT_MS,
    private val maxPendingPx: Float = DEFAULT_MAX_PENDING_PX,
) {
    private var pendingX = 0f
    private var pendingY = 0f

    /** What [advance] decided to move horizontally, in pixels (right is positive). */
    var stepX = 0f
        private set

    /** What [advance] decided to move vertically, in pixels (down is positive). */
    var stepY = 0f
        private set

    val isGliding: Boolean get() = pendingX != 0f || pendingY != 0f

    /** Queues a pan of [dx] by [dy] pixels on top of whatever is still pending. */
    fun push(dx: Float, dy: Float) {
        pendingX = (pendingX + dx).coerceIn(-maxPendingPx, maxPendingPx)
        pendingY = (pendingY + dy).coerceIn(-maxPendingPx, maxPendingPx)
    }

    /** Drops what is pending, for example because the camera is being moved some other way. */
    fun cancel() {
        pendingX = 0f
        pendingY = 0f
        stepX = 0f
        stepY = 0f
    }

    /** Consumes a share of the pending distance for a frame that took [elapsedMs]; see [stepX] and [stepY]. */
    fun advance(elapsedMs: Float) {
        val share = 1f - exp(-elapsedMs.coerceAtLeast(0f) / timeConstantMs)
        stepX = take(pendingX, share)
        stepY = take(pendingY, share)
        pendingX -= stepX
        pendingY -= stepY
    }

    /** The share of [pending] due this frame, or all of it once what would be left is under a pixel. */
    private fun take(pending: Float, share: Float): Float {
        val step = pending * share
        return if (abs(pending - step) < FINISH_PX) pending else step
    }

    companion object {
        const val DEFAULT_TIME_CONSTANT_MS = 110f
        const val DEFAULT_MAX_PENDING_PX = 4_000f
        private const val FINISH_PX = 1f
    }
}

/**
 * Keeps a held key from flooding a slow device. The first press always counts; the auto-repeats that follow it
 * count at most once per [minIntervalMs], so holding an arrow pans at a steady, controllable rate whatever the
 * remote's repeat rate is.
 */
class HoldRepeatLimiter(private val minIntervalMs: Long) {
    private var lastAcceptedMs = NEVER

    /** Whether the key event at [nowMs] (with Android's [repeatCount]: 0 for the first press) should act. */
    fun accept(nowMs: Long, repeatCount: Int): Boolean {
        if (repeatCount == 0 || nowMs - lastAcceptedMs >= minIntervalMs) {
            lastAcceptedMs = nowMs
            return true
        }
        return false
    }

    private companion object {
        const val NEVER = Long.MIN_VALUE / 2
    }
}

/** Spots two presses of a key in quick succession. */
class DoubleTapDetector(private val windowMs: Long) {
    private var lastPressMs = NEVER

    /** True when the press at [nowMs] follows the previous one within the window. A double tap is not a triple. */
    fun onPress(nowMs: Long): Boolean {
        val isDouble = nowMs - lastPressMs <= windowMs
        lastPressMs = if (isDouble) NEVER else nowMs
        return isDouble
    }

    /** Forgets the previous press, for example because the key meant something else in between. */
    fun reset() {
        lastPressMs = NEVER
    }

    private companion object {
        const val NEVER = Long.MIN_VALUE / 2
    }
}
