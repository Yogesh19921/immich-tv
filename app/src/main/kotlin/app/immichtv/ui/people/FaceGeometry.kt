package app.immichtv.ui.people

import app.immichtv.core.data.actions.AssetFace
import kotlin.math.max
import kotlin.math.min

/** A rectangle in the pixels of the view it is drawn in. */
data class PixelRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2
}

/** The maths behind drawing detected faces over a photo that is shown letterboxed on the screen. */
object FaceGeometry {

    /**
     * Where an image of [imageWidth] x [imageHeight] pixels ends up in a view of [viewWidth] x [viewHeight] pixels
     * when it is scaled to fit and centered (`ContentScale.Fit`): the largest rectangle with the image's proportions
     * that fits, with bars on two sides. Null when a size is not positive.
     */
    fun fitRect(imageWidth: Int, imageHeight: Int, viewWidth: Float, viewHeight: Float): PixelRect? {
        if (imageWidth <= 0 || imageHeight <= 0 || viewWidth <= 0f || viewHeight <= 0f) return null
        val scale = min(viewWidth / imageWidth, viewHeight / imageHeight)
        val width = imageWidth * scale
        val height = imageHeight * scale
        val left = (viewWidth - width) / 2
        val top = (viewHeight - height) / 2
        return PixelRect(left, top, left + width, top + height)
    }

    /**
     * Where [face] is in the view, given where the photo is ([shown], from [fitRect]). The face's box is in the pixels
     * of the image the server detected it in ([AssetFace.imageWidth] x [AssetFace.imageHeight]); coordinates outside
     * that image are pulled back in and a box given the wrong way round is straightened. Null for a face with no area.
     */
    fun faceRect(face: AssetFace, shown: PixelRect): PixelRect? {
        val width = face.imageWidth
        val height = face.imageHeight
        if (width <= 0 || height <= 0) return null
        val box = face.boundingBox
        val x1 = min(box.x1, box.x2).coerceIn(0, width)
        val x2 = max(box.x1, box.x2).coerceIn(0, width)
        val y1 = min(box.y1, box.y2).coerceIn(0, height)
        val y2 = max(box.y1, box.y2).coerceIn(0, height)
        if (x2 <= x1 || y2 <= y1) return null
        return PixelRect(
            left = shown.left + shown.width * x1 / width,
            top = shown.top + shown.height * y1 / height,
            right = shown.left + shown.width * x2 / width,
            bottom = shown.top + shown.height * y2 / height,
        )
    }

    /** [faces] from left to right (top to bottom for faces at the same place), the order Left and Right step through. */
    fun inReadingOrder(faces: List<AssetFace>): List<AssetFace> =
        faces.sortedWith(compareBy({ centerX(it) }, { centerY(it) }))

    /** The position [delta] places from [index] among [count] faces, wrapping around at both ends. */
    fun cycle(index: Int, delta: Int, count: Int): Int = if (count <= 0) 0 else (index + delta).mod(count)

    private fun centerX(face: AssetFace): Float =
        (face.boundingBox.x1 + face.boundingBox.x2).toFloat() / (2 * max(1, face.imageWidth))

    private fun centerY(face: AssetFace): Float =
        (face.boundingBox.y1 + face.boundingBox.y2).toFloat() / (2 * max(1, face.imageHeight))
}
