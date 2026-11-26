package app.immichtv.ui.people

import app.immichtv.core.data.actions.AssetFace
import app.immichtv.core.data.actions.BoundingBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FaceGeometryTest {
    private val delta = 0.001f

    private fun face(id: String, x1: Int, y1: Int, x2: Int, y2: Int, width: Int = 3000, height: Int = 2000) =
        AssetFace(id, personId = null, personName = null, boundingBox = BoundingBox(x1, y1, x2, y2), imageWidth = width, imageHeight = height)

    private fun assertRect(left: Float, top: Float, right: Float, bottom: Float, actual: PixelRect?) {
        assertNotNull(actual)
        assertEquals("left", left, actual!!.left, delta)
        assertEquals("top", top, actual.top, delta)
        assertEquals("right", right, actual.right, delta)
        assertEquals("bottom", bottom, actual.bottom, delta)
    }

    @Test
    fun aWidePhotoInAWiderScreenHasBarsAtTheSides() {
        // 3:2 in 16:9: the height limits, so the photo is 810 x 540 with 75 pixels of bar on each side.
        assertRect(75f, 0f, 885f, 540f, FaceGeometry.fitRect(3000, 2000, 960f, 540f))
    }

    @Test
    fun aPortraitPhotoHasBarsAtTheSidesToo() {
        assertRect(300f, 0f, 660f, 540f, FaceGeometry.fitRect(2000, 3000, 960f, 540f))
    }

    @Test
    fun aPhotoNarrowerThanTheScreenHasBarsAboveAndBelow() {
        // 2:1 in 16:9: the width limits, so the photo is 960 x 480 with 30 pixels of bar above and below.
        assertRect(0f, 30f, 960f, 510f, FaceGeometry.fitRect(2000, 1000, 960f, 540f))
    }

    @Test
    fun aPhotoWithTheScreensProportionsFillsItAndSmallPhotosAreScaledUp() {
        assertRect(0f, 0f, 960f, 540f, FaceGeometry.fitRect(1920, 1080, 960f, 540f))
        assertRect(0f, 0f, 960f, 540f, FaceGeometry.fitRect(480, 270, 960f, 540f))
    }

    @Test
    fun noRectangleForSizesThatAreNotPositive() {
        assertNull(FaceGeometry.fitRect(0, 2000, 960f, 540f))
        assertNull(FaceGeometry.fitRect(3000, 0, 960f, 540f))
        assertNull(FaceGeometry.fitRect(3000, 2000, 0f, 540f))
        assertNull(FaceGeometry.fitRect(3000, 2000, 960f, 0f))
    }

    @Test
    fun aFaceBoxIsScaledAndMovedLikeThePhoto() {
        val shown = FaceGeometry.fitRect(3000, 2000, 960f, 540f)!!

        // Scale 0.27 and an offset of 75 pixels to the right.
        assertRect(156f, 54f, 237f, 135f, FaceGeometry.faceRect(face("f", 300, 200, 600, 500), shown))
    }

    @Test
    fun theWholePhotoAsABoxIsTheShownPhoto() {
        val shown = FaceGeometry.fitRect(3000, 2000, 960f, 540f)!!

        assertRect(75f, 0f, 885f, 540f, FaceGeometry.faceRect(face("f", 0, 0, 3000, 2000), shown))
    }

    @Test
    fun aBoxThatLeavesThePhotoIsPulledBackInside() {
        val shown = FaceGeometry.fitRect(3000, 2000, 960f, 540f)!!

        assertRect(75f, 0f, 885f, 540f, FaceGeometry.faceRect(face("f", -50, -20, 5000, 3000), shown))
    }

    @Test
    fun aBoxGivenTheWrongWayRoundIsStraightened() {
        val shown = FaceGeometry.fitRect(3000, 2000, 960f, 540f)!!

        assertRect(156f, 54f, 237f, 135f, FaceGeometry.faceRect(face("f", 600, 500, 300, 200), shown))
    }

    @Test
    fun aBoxWithoutAreaOrOnAPhotoWithoutSizeIsNotDrawn() {
        val shown = FaceGeometry.fitRect(3000, 2000, 960f, 540f)!!

        assertNull(FaceGeometry.faceRect(face("f", 300, 200, 300, 500), shown))
        assertNull(FaceGeometry.faceRect(face("f", 4000, 200, 5000, 500), shown))
        assertNull(FaceGeometry.faceRect(face("f", 300, 200, 600, 500, width = 0, height = 0), shown))
    }

    @Test
    fun theFacesAreCycledFromLeftToRightAndTopToBottom() {
        val right = face("right", 2000, 500, 2300, 800)
        val leftLow = face("leftLow", 300, 1200, 600, 1500)
        val leftHigh = face("leftHigh", 300, 200, 600, 500)
        val middle = face("middle", 1200, 400, 1500, 700)

        val ordered = FaceGeometry.inReadingOrder(listOf(right, leftLow, middle, leftHigh))

        assertEquals(listOf("leftHigh", "leftLow", "middle", "right"), ordered.map { it.id })
    }

    @Test
    fun facesOfDifferentImageSizesAreComparedByTheirPlaceInThePhoto() {
        val small = face("small", 100, 100, 200, 200, width = 1000, height = 1000)
        val big = face("big", 150, 150, 450, 450, width = 3000, height = 3000)

        // Centers at 0.15 and 0.1 of the width.
        assertEquals(listOf("big", "small"), FaceGeometry.inReadingOrder(listOf(small, big)).map { it.id })
    }

    @Test
    fun cyclingWrapsAroundInBothDirections() {
        assertEquals(1, FaceGeometry.cycle(0, 1, 3))
        assertEquals(0, FaceGeometry.cycle(2, 1, 3))
        assertEquals(2, FaceGeometry.cycle(0, -1, 3))
        assertEquals(0, FaceGeometry.cycle(0, 3, 3))
        assertEquals(0, FaceGeometry.cycle(0, 1, 1))
    }

    @Test
    fun cyclingOverNoFacesStaysAtZero() {
        assertEquals(0, FaceGeometry.cycle(0, 1, 0))
        assertEquals(0, FaceGeometry.cycle(3, -1, 0))
    }
}
