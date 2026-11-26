package nl.giejay.mediaslider.util

import org.junit.Assert.assertEquals
import org.junit.Test

// IMMICH-TV: the maths of the cross-fade; positions are what ViewPager hands to a PageTransformer (0 = centred).
class FadePageTransformerTest {
    private fun alpha(position: Float) = FadePageTransformer.alpha(position)

    @Test
    fun theCentredPageIsOpaqueAndPagesOutOfViewAreNot() {
        assertEquals(1f, alpha(0f), 0f)
        assertEquals(0f, alpha(1f), 0f)
        assertEquals(0f, alpha(-1f), 0f)
        assertEquals(0f, alpha(2.5f), 0f)
    }

    @Test
    fun movingForwardTheNextPageFadesInOverAnOpaquePage() {
        // Progress t: the old page is at -t (it slides out of the centre), the new one at 1 - t.
        for (t in listOf(0.1f, 0.25f, 0.5f, 0.75f, 0.9f)) {
            assertEquals("the page being left stays opaque underneath", 1f, alpha(-t), 0f)
            assertEquals("the page arriving is as opaque as the move is far along", t, alpha(1f - t), 1e-6f)
        }
    }

    @Test
    fun movingBackTheLeavingPageFadesOutOverAnOpaquePage() {
        // Progress t: the old page is at t (to the right, drawn on top), the page coming back at t - 1.
        for (t in listOf(0.1f, 0.5f, 0.9f)) {
            assertEquals(1f - t, alpha(t), 1e-6f)
            assertEquals(1f, alpha(t - 1f), 0f)
        }
    }

    @Test
    fun theSlideIsCancelledSoPagesStayCentredWhileTheyAreInView() {
        val width = 1920
        for (position in listOf(-0.9f, -0.5f, 0f, 0.3f, 0.99f)) {
            val onScreenX = position * width + FadePageTransformer.offsetX(position, width)
            assertEquals(0f, onScreenX, 1e-3f)
        }
        assertEquals("a page out of view is not moved", 0f, FadePageTransformer.offsetX(1f, width), 0f)
        assertEquals(0f, FadePageTransformer.offsetX(-1f, width), 0f)
    }
}
