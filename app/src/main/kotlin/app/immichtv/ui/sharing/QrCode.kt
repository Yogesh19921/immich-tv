package app.immichtv.ui.sharing

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlin.math.floor

/**
 * A QR code as a draw list: the dark modules grouped into horizontal runs, independent of any bitmap or canvas, so it can
 * be drawn at any size and checked in a unit test.
 */
class QrCodeLayout(
    /** Modules along one side of the code; the quiet zone around it is not counted. */
    val size: Int,
    /** Every dark module is in exactly one run, and no two runs of a row touch. */
    val runs: List<Run>,
) {
    /** [length] dark modules in a row, from column [x] of row [y]. */
    data class Run(val x: Int, val y: Int, val length: Int)

    companion object {
        /** The empty border the QR standard asks for around a code, in modules; scanners need it to find the code. */
        const val QUIET_ZONE = 4

        /** The code for [text] (error correction level M). Throws if [text] is too long for a QR code. */
        fun encode(text: String): QrCodeLayout {
            val hints = buildMap<EncodeHintType, Any> {
                put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M)
                // The quiet zone is left to the drawing, so the matrix is exactly the modules.
                put(EncodeHintType.MARGIN, 0)
                // Plain ASCII needs no character set declaration, which keeps the code readable by every scanner.
                if (text.any { it.code > 0x7F }) put(EncodeHintType.CHARACTER_SET, "UTF-8")
            }
            // Zero width and height ask for one pixel per module.
            return from(QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints))
        }

        /** The draw list of a matrix with one bit per module and no border. */
        fun from(matrix: BitMatrix): QrCodeLayout {
            val runs = ArrayList<Run>()
            for (y in 0 until matrix.height) {
                var x = 0
                while (x < matrix.width) {
                    if (!matrix.get(x, y)) {
                        x++
                        continue
                    }
                    val start = x
                    while (x < matrix.width && matrix.get(x, y)) x++
                    runs += Run(start, y, x - start)
                }
            }
            return QrCodeLayout(matrix.width, runs)
        }
    }
}

/**
 * [text] as a QR code on a white tile of [size] x [size] with the quiet zone around it. The modules are drawn in whole
 * pixels so the edges stay sharp, which matters to a phone camera scanning a TV. Text that cannot be encoded leaves the
 * tile empty.
 */
@Composable
fun QrCodeImage(text: String, size: Dp, modifier: Modifier = Modifier) {
    val layout = remember(text) { runCatching { QrCodeLayout.encode(text) }.getOrNull() }
    Canvas(modifier = modifier.size(size).background(Color.White, RoundedCornerShape(8.dp))) {
        if (layout == null) return@Canvas
        val side = this.size.minDimension
        val unit = floor(side / (layout.size + 2 * QrCodeLayout.QUIET_ZONE)).coerceAtLeast(1f)
        val origin = (side - unit * layout.size) / 2f
        for (run in layout.runs) {
            drawRect(Color.Black, Offset(origin + run.x * unit, origin + run.y * unit), Size(run.length * unit, unit))
        }
    }
}
