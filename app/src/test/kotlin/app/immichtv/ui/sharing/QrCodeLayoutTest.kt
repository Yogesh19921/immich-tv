package app.immichtv.ui.sharing

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeLayoutTest {

    private fun run(x: Int, y: Int, length: Int) = QrCodeLayout.Run(x, y, length)

    @Test
    fun consecutiveDarkModulesOfARowBecomeOneRun() {
        val matrix = BitMatrix(6, 3)
        listOf(0, 1, 4).forEach { matrix.set(it, 0) }
        (1..5).forEach { matrix.set(it, 2) }

        val layout = QrCodeLayout.from(matrix)

        assertEquals(6, layout.size)
        assertEquals(listOf(run(0, 0, 2), run(4, 0, 1), run(1, 2, 5)), layout.runs)
    }

    @Test
    fun aRunEndsAtTheEdgeOfTheMatrixAndEmptyRowsHaveNone() {
        val matrix = BitMatrix(4, 4)
        (2..3).forEach { matrix.set(it, 1) }

        assertEquals(listOf(run(2, 1, 2)), QrCodeLayout.from(matrix).runs)
        assertEquals(emptyList<QrCodeLayout.Run>(), QrCodeLayout.from(BitMatrix(4, 4)).runs)
    }

    /** Draws the layout the way the screen does (modules in whole pixels, with the quiet zone) and decodes it with ZXing. */
    private fun scan(layout: QrCodeLayout, pixelsPerModule: Int = 6): String {
        val quiet = QrCodeLayout.QUIET_ZONE
        val side = (layout.size + 2 * quiet) * pixelsPerModule
        val pixels = IntArray(side * side) { WHITE }
        for (run in layout.runs) {
            for (dy in 0 until pixelsPerModule) {
                for (dx in 0 until run.length * pixelsPerModule) {
                    pixels[((quiet + run.y) * pixelsPerModule + dy) * side + (quiet + run.x) * pixelsPerModule + dx] = BLACK
                }
            }
        }
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))).text
    }

    @Test
    fun theEncodedLayoutScansBackToTheText() {
        val urls = listOf(
            "http://192.168.1.20:2283/share/Zr3k-Q_dUmmyKeyWithEnoughCharactersToLookReal0123456789",
            "https://photos.example.com/s/summer-2025",
            "https://photos.example.com/share/" + "x".repeat(150),
            "https://fotos.example.com/s/ferien-münchen",
        )

        for (url in urls) assertEquals(url, scan(QrCodeLayout.encode(url)))
    }

    @Test
    fun theLayoutIsASquareOfAValidQrVersion() {
        val layout = QrCodeLayout.encode("https://photos.example.com/s/summer-2025")

        assertTrue("size ${layout.size}", layout.size >= 21 && (layout.size - 21) % 4 == 0)
        assertTrue(layout.runs.all { it.x >= 0 && it.y in 0 until layout.size && it.x + it.length <= layout.size })
        // Each of the three finder patterns starts with a dark corner module.
        fun dark(x: Int, y: Int) = layout.runs.any { it.y == y && x >= it.x && x < it.x + it.length }
        assertTrue(dark(0, 0) && dark(layout.size - 1, 0) && dark(0, layout.size - 1))
    }

    private companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val BLACK = 0xFF000000.toInt()
    }
}
