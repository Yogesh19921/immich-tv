package app.immichtv.core.data.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraLimitsTest {

    private val france = GeoBounds(west = 0.0, south = 40.0, east = 10.0, north = 50.0)

    @Test
    fun theCameraMayLeaveThePhotosByAMarginOfHalfTheirSize() {
        val limits = CameraLimits.around(france)

        assertEquals(GeoPoint(55.0, 15.0), limits.clamp(GeoPoint(latitude = 70.0, longitude = 100.0)))
        assertEquals(GeoPoint(35.0, -5.0), limits.clamp(GeoPoint(latitude = -20.0, longitude = -100.0)))
    }

    @Test
    fun aPointInsideTheLimitsIsLeftAlone() {
        val limits = CameraLimits.around(france)

        assertEquals(GeoPoint(45.0, 5.0), limits.clamp(GeoPoint(latitude = 45.0, longitude = 5.0)))
        assertEquals(GeoPoint(54.0, 14.0), limits.clamp(GeoPoint(latitude = 54.0, longitude = 14.0)))
    }

    @Test
    fun aSinglePhotoStillLeavesRoomToLookAround() {
        val limits = CameraLimits.around(GeoBounds(west = 2.0, south = 48.0, east = 2.0, north = 48.0))

        assertEquals(GeoPoint(50.0, 4.0), limits.clamp(GeoPoint(latitude = 60.0, longitude = 20.0)))
        assertEquals(GeoPoint(46.0, 0.0), limits.clamp(GeoPoint(latitude = 30.0, longitude = -20.0)))
    }

    @Test
    fun latitudeStopsAtTheEdgeOfTheMap() {
        val limits = CameraLimits.around(GeoBounds(west = 0.0, south = 70.0, east = 10.0, north = 84.0))

        assertEquals(85.0, limits.clamp(GeoPoint(latitude = 89.0, longitude = 5.0)).latitude, 0.0)
    }

    @Test
    fun aViewPanedAroundTheWorldIsWrappedBeforeItIsLimited() {
        val limits = CameraLimits.around(france)

        // 365 degrees east is 5 degrees east, which is inside the limits.
        assertEquals(GeoPoint(45.0, 5.0), limits.clamp(GeoPoint(latitude = 45.0, longitude = 365.0)))
    }

    @Test
    fun longitudeIsFreeWhenThePhotosSpanMostOfTheWorld() {
        val limits = CameraLimits.around(GeoBounds(west = -120.0, south = -30.0, east = 150.0, north = 60.0))

        assertEquals(GeoPoint(0.0, 500.0), limits.clamp(GeoPoint(latitude = 0.0, longitude = 500.0)))
        assertEquals(GeoPoint(-75.0, 7.0), limits.clamp(GeoPoint(latitude = -80.0, longitude = 7.0)))
    }

    @Test
    fun longitudeIsFreeWhenTheMarginWouldReachTheAntimeridian() {
        val limits = CameraLimits.around(GeoBounds(west = 177.0, south = -20.0, east = 179.9, north = -15.0))

        assertEquals(GeoPoint(-17.0, -179.0), limits.clamp(GeoPoint(latitude = -17.0, longitude = -179.0)))
    }
}

class PanGlideTest {

    private fun glideTotals(glide: PanGlide, frameMs: Float = 16f, maxFrames: Int = 500): Triple<Float, Float, Int> {
        var x = 0f
        var y = 0f
        var frames = 0
        while (glide.isGliding && frames < maxFrames) {
            glide.advance(frameMs)
            x += glide.stepX
            y += glide.stepY
            frames++
        }
        return Triple(x, y, frames)
    }

    @Test
    fun aFrameConsumesAShareOfThePendingDistance() {
        val glide = PanGlide(timeConstantMs = 100f)
        glide.push(dx = 100f, dy = -50f)

        glide.advance(elapsedMs = 100f)

        // One time constant covers 1 - 1/e = 63.2 % of the way.
        assertEquals(63.2f, glide.stepX, 0.1f)
        assertEquals(-31.6f, glide.stepY, 0.1f)
        assertTrue(glide.isGliding)
    }

    @Test
    fun theWholeDistanceIsDeliveredAndTheGlideEnds() {
        val glide = PanGlide()
        glide.push(dx = 240f, dy = -135f)

        val (x, y, frames) = glideTotals(glide)

        assertEquals(240f, x, 0.01f)
        assertEquals(-135f, y, 0.01f)
        assertFalse(glide.isGliding)
        assertTrue("took $frames frames", frames in 10..60)
    }

    @Test
    fun theMotionSlowsDownAsItSettles() {
        val glide = PanGlide()
        glide.push(dx = 300f, dy = 0f)

        val steps = ArrayList<Float>()
        while (glide.isGliding) {
            glide.advance(16f)
            steps += glide.stepX
        }

        // The very last step sweeps up the sub-pixel remainder, so it is left out of the comparison.
        steps.dropLast(1).zipWithNext().forEach { (before, after) -> assertTrue("$after after $before", after <= before) }
    }

    @Test
    fun requestsAddUpWhileAGlideIsInProgress() {
        val glide = PanGlide()
        glide.push(dx = 100f, dy = 0f)
        glide.advance(16f)
        val moved = glide.stepX
        glide.push(dx = 100f, dy = 0f)

        val (x, _, _) = glideTotals(glide)

        assertEquals(200f, moved + x, 0.01f)
    }

    @Test
    fun oppositeRequestsCancelOut() {
        val glide = PanGlide()
        glide.push(dx = 80f, dy = 0f)
        glide.push(dx = -80f, dy = 0f)

        assertFalse(glide.isGliding)
    }

    @Test
    fun cancelDropsWhatIsPending() {
        val glide = PanGlide()
        glide.push(dx = 80f, dy = 80f)
        glide.advance(16f)

        glide.cancel()

        assertFalse(glide.isGliding)
        assertEquals(0f, glide.stepX, 0f)
        assertEquals(0f, glide.stepY, 0f)
    }

    @Test
    fun aFloodOfRequestsIsCapped() {
        val glide = PanGlide(maxPendingPx = 1_000f)
        repeat(100) { glide.push(dx = 500f, dy = 0f) }

        val (x, _, _) = glideTotals(glide)

        assertEquals(1_000f, x, 0.01f)
    }

    @Test
    fun aLongStallFinishesInOneFrame() {
        val glide = PanGlide()
        glide.push(dx = 100f, dy = 0f)

        glide.advance(elapsedMs = 2_000f)

        assertEquals(100f, glide.stepX, 0.001f)
        assertFalse(glide.isGliding)
    }

    @Test
    fun noTimeMeansNoMotion() {
        val glide = PanGlide()
        glide.push(dx = 100f, dy = 0f)

        glide.advance(elapsedMs = 0f)
        assertEquals(0f, glide.stepX, 0f)
        glide.advance(elapsedMs = -5f)
        assertEquals(0f, glide.stepX, 0f)
        assertTrue(glide.isGliding)
    }
}

class HoldRepeatLimiterTest {

    @Test
    fun theFirstPressAlwaysCountsAndRepeatsAreSpacedOut() {
        val limiter = HoldRepeatLimiter(minIntervalMs = 200)

        assertTrue(limiter.accept(nowMs = 1_000, repeatCount = 0))
        assertFalse(limiter.accept(nowMs = 1_050, repeatCount = 1))
        assertFalse(limiter.accept(nowMs = 1_100, repeatCount = 2))
        assertTrue(limiter.accept(nowMs = 1_200, repeatCount = 3))
        assertFalse(limiter.accept(nowMs = 1_250, repeatCount = 4))
        assertTrue(limiter.accept(nowMs = 1_400, repeatCount = 5))
    }

    @Test
    fun aNewPressIsNeverSwallowedEvenRightAfterARepeat() {
        val limiter = HoldRepeatLimiter(minIntervalMs = 200)
        assertTrue(limiter.accept(nowMs = 0, repeatCount = 0))

        assertTrue(limiter.accept(nowMs = 30, repeatCount = 0))
        assertFalse(limiter.accept(nowMs = 60, repeatCount = 1))
    }

    @Test
    fun aRepeatWithoutAPreviousPressCounts() {
        val limiter = HoldRepeatLimiter(minIntervalMs = 200)

        assertTrue(limiter.accept(nowMs = 5, repeatCount = 3))
    }
}

class DoubleTapDetectorTest {

    @Test
    fun twoPressesWithinTheWindowAreADoubleTap() {
        val detector = DoubleTapDetector(windowMs = 300)

        assertFalse(detector.onPress(nowMs = 1_000))
        assertTrue(detector.onPress(nowMs = 1_250))
    }

    @Test
    fun slowPressesAreTwoSingleTaps() {
        val detector = DoubleTapDetector(windowMs = 300)

        assertFalse(detector.onPress(nowMs = 1_000))
        assertFalse(detector.onPress(nowMs = 1_400))
        assertTrue(detector.onPress(nowMs = 1_600))
    }

    @Test
    fun aDoubleTapIsNotATripleTap() {
        val detector = DoubleTapDetector(windowMs = 300)

        assertFalse(detector.onPress(nowMs = 1_000))
        assertTrue(detector.onPress(nowMs = 1_100))
        assertFalse(detector.onPress(nowMs = 1_200))
        assertTrue(detector.onPress(nowMs = 1_300))
    }

    @Test
    fun resetForgetsThePreviousPress() {
        val detector = DoubleTapDetector(windowMs = 300)
        assertFalse(detector.onPress(nowMs = 1_000))

        detector.reset()

        assertFalse(detector.onPress(nowMs = 1_100))
    }
}
