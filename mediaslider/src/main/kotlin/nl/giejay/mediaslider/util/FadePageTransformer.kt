package nl.giejay.mediaslider.util

import android.view.View
import androidx.viewpager.widget.ViewPager

/**
 * IMMICH-TV: dissolves from one page to the next instead of sliding.
 *
 * Both pages stay where they are. The page to the right of the centre (the higher position, which the pager draws on
 * top) fades in while the pager moves forward and out while it moves back; the page to the left stays opaque underneath.
 * So the picture in between is a true cross-fade, never darker than the two pictures it blends.
 *
 * [canFade] says whether a page may be made transparent. A video drawn into a SurfaceView ignores its parent's alpha, so
 * such a page is left to the pager and slides in or out as usual.
 */
class FadePageTransformer(private val canFade: (View) -> Boolean = { true }) : ViewPager.PageTransformer {
    override fun transformPage(page: View, position: Float) {
        if (canFade(page)) {
            page.translationX = offsetX(position, page.width)
            page.alpha = alpha(position)
        } else {
            page.translationX = 0f
            page.alpha = 1f
        }
    }

    companion object {
        /** How opaque the page at [position] is: 0 is the centre, 1 one page to the right, -1 one page to the left. */
        fun alpha(position: Float): Float = when {
            position <= -1f || position >= 1f -> 0f
            position < 0f -> 1f
            else -> 1f - position
        }

        /** How far the page is moved back towards the centre, which cancels the pager's slide. */
        fun offsetX(position: Float, pageWidth: Int): Float =
            if (position <= -1f || position >= 1f) 0f else -position * pageWidth
    }
}
