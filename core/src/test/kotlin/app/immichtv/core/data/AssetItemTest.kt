package app.immichtv.core.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetItemTest {

    @Test
    fun anItemTallerThanWideIsVertical() {
        assertTrue(AssetItem("a", isVideo = true, ratio = 0.5625f).isVertical)
        assertTrue(AssetItem("a", isVideo = false, ratio = 0.75f).isVertical)
    }

    @Test
    fun squareWideAndUnknownItemsAreNotVertical() {
        assertFalse(AssetItem("a", isVideo = true, ratio = 1f).isVertical)
        assertFalse(AssetItem("a", isVideo = true, ratio = 1.7778f).isVertical)
        assertFalse("an unknown shape is not a reason to change how it is drawn", AssetItem("a", isVideo = true, ratio = 0f).isVertical)
        assertFalse(AssetItem("a", isVideo = true).isVertical)
    }
}
