package app.immichtv.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomMathTest {

    @Test
    fun selectCyclesThroughTheLevelsAndBackToFit() {
        assertEquals(2f, ZoomMath.nextLevel(1f), 0f)
        assertEquals(3f, ZoomMath.nextLevel(2f), 0f)
        assertEquals(1f, ZoomMath.nextLevel(3f), 0f)
    }

    @Test
    fun anUnknownLevelFallsBackToTheSecondStep() {
        // No level matches, so "the one after" is index 0: back to fit.
        assertEquals(1f, ZoomMath.nextLevel(1.7f), 0f)
    }

    @Test
    fun aWidePictureIsFittedToTheWidth() {
        val (w, h) = ZoomMath.fittedSize(1920f, 1080f, ratio = 2f)
        assertEquals(1920f, w, 0.01f)
        assertEquals(960f, h, 0.01f)
    }

    @Test
    fun aPortraitPictureIsFittedToTheHeight() {
        val (w, h) = ZoomMath.fittedSize(1920f, 1080f, ratio = 0.5f)
        assertEquals(540f, w, 0.01f)
        assertEquals(1080f, h, 0.01f)
    }

    @Test
    fun anAxisThatStillFitsCannotBePanned() {
        // A portrait photo (540 x 1080 when fitted) at 2x is 1080 wide: narrower than the 1920 viewport.
        val (maxX, maxY) = ZoomMath.maxOffset(1920f, 1080f, ratio = 0.5f, scale = 2f)
        assertEquals(0f, maxX, 0f)
        assertEquals(540f, maxY, 0.01f) // 2160 tall in a 1080 viewport: 540 each way
    }

    @Test
    fun panningIsLimitedToThePicturesEdges() {
        val limit = ZoomMath.maxOffset(1920f, 1080f, ratio = 16f / 9f, scale = 2f) // 960 x 540 each way
        var offset = 0f to 0f
        repeat(10) { offset = ZoomMath.pan(offset, ZoomMath.step(1920f), 0f, limit) }
        assertEquals(960f, offset.first, 0.01f)
        assertEquals(0f, offset.second, 0f)

        offset = ZoomMath.pan(offset, -5000f, 5000f, limit)
        assertEquals(-960f, offset.first, 0.01f)
        assertEquals(540f, offset.second, 0.01f)
    }

    @Test
    fun degenerateSizesGiveNoMovement() {
        assertEquals(0f to 0f, ZoomMath.maxOffset(0f, 1080f, 1.5f, 3f))
        assertEquals(0f to 0f, ZoomMath.fittedSize(1920f, 1080f, 0f))
    }
}
