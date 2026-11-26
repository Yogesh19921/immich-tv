package app.immichtv.core.media

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** A decoded ThumbHash placeholder: [argb] holds non-premultiplied `0xAARRGGBB` pixels, row by row. */
class ThumbHashImage(val width: Int, val height: Int, val argb: IntArray)

/**
 * Kotlin port of the ThumbHash decoder (https://github.com/evanw/thumbhash, MIT / public domain).
 * Immich sends a ThumbHash (base64) with every asset so the UI can show a blurred preview instantly.
 */
object ThumbHash {
    private const val DEFAULT_SIZE = 32

    /** Decodes a base64 string as sent by the Immich API; returns null if it is not a valid hash. */
    @OptIn(ExperimentalEncodingApi::class)
    fun decodeBase64(base64: String, maxSide: Int = DEFAULT_SIZE): ThumbHashImage? {
        val bytes = runCatching { Base64.decode(base64) }.getOrNull() ?: return null
        return if (bytes.size >= 5) decode(bytes, maxSide) else null
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun averageColorBase64(base64: String): Int? {
        val bytes = runCatching { Base64.decode(base64) }.getOrNull() ?: return null
        return if (bytes.size >= 5) averageColor(bytes) else null
    }

    /** Approximate width / height of the original image encoded in [hash]. */
    fun approximateAspectRatio(hash: ByteArray): Double {
        val header = hash.u(3)
        val hasAlpha = (hash.u(2) and 0x80) != 0
        val isLandscape = (hash.u(4) and 0x80) != 0
        val lx = if (isLandscape) (if (hasAlpha) 5 else 7) else header and 7
        val ly = if (isLandscape) header and 7 else (if (hasAlpha) 5 else 7)
        return lx.toDouble() / ly
    }

    /** The average colour of the image as `0xAARRGGBB`, computed without a full decode. */
    fun averageColor(hash: ByteArray): Int {
        val header = hash.u(0) or (hash.u(1) shl 8) or (hash.u(2) shl 16)
        val l = (header and 63) / 63.0
        val p = ((header shr 6) and 63) / 31.5 - 1
        val q = ((header shr 12) and 63) / 31.5 - 1
        val hasAlpha = (header shr 23) != 0
        val a = if (hasAlpha) (hash.u(5) and 15) / 15.0 else 1.0
        val b = l - 2.0 / 3.0 * p
        val r = (3.0 * l - b + q) / 2.0
        val g = r - q
        return pack(a, r, g, b)
    }

    /** Decodes to an image whose longest side is [maxSide] pixels (32 is the reference size). */
    fun decode(hash: ByteArray, maxSide: Int = DEFAULT_SIZE): ThumbHashImage {
        val header24 = hash.u(0) or (hash.u(1) shl 8) or (hash.u(2) shl 16)
        val header16 = hash.u(3) or (hash.u(4) shl 8)
        val lDc = (header24 and 63) / 63.0
        val pDc = ((header24 shr 6) and 63) / 31.5 - 1
        val qDc = ((header24 shr 12) and 63) / 31.5 - 1
        val lScale = ((header24 shr 18) and 31) / 31.0
        val hasAlpha = (header24 shr 23) != 0
        val pScale = ((header16 shr 3) and 63) / 63.0
        val qScale = ((header16 shr 9) and 63) / 63.0
        val isLandscape = (header16 shr 15) != 0
        val lx = max(3, if (isLandscape) (if (hasAlpha) 5 else 7) else header16 and 7)
        val ly = max(3, if (isLandscape) header16 and 7 else (if (hasAlpha) 5 else 7))
        val aDc = if (hasAlpha) (hash.u(5) and 15) / 15.0 else 1.0
        val aScale = (hash.u(5) shr 4) / 15.0

        val acStart = if (hasAlpha) 6 else 5
        var acIndex = 0
        fun decodeChannel(nx: Int, ny: Int, scale: Double): DoubleArray {
            val ac = ArrayList<Double>()
            for (cy in 0 until ny) {
                var cx = if (cy == 0) 1 else 0
                while (cx * ny < nx * (ny - cy)) {
                    val byte = hash.u(acStart + (acIndex shr 1))
                    val nibble = (byte shr ((acIndex and 1) shl 2)) and 15
                    acIndex++
                    ac.add((nibble / 7.5 - 1) * scale)
                    cx++
                }
            }
            return ac.toDoubleArray()
        }

        val lAc = decodeChannel(lx, ly, lScale)
        val pAc = decodeChannel(3, 3, pScale * 1.25)
        val qAc = decodeChannel(3, 3, qScale * 1.25)
        val aAc = if (hasAlpha) decodeChannel(5, 5, aScale) else DoubleArray(0)

        val ratio = approximateAspectRatio(hash)
        val side = maxSide.toDouble()
        val w = max(1, roundHalfUp(if (ratio > 1) side else side * ratio))
        val h = max(1, roundHalfUp(if (ratio > 1) side / ratio else side))
        val argb = IntArray(w * h)
        val fx = DoubleArray(max(lx, if (hasAlpha) 5 else 3))
        val fy = DoubleArray(max(ly, if (hasAlpha) 5 else 3))

        for (y in 0 until h) {
            for (cy in fy.indices) fy[cy] = cos(Math.PI / h * (y + 0.5) * cy)
            for (x in 0 until w) {
                for (cx in fx.indices) fx[cx] = cos(Math.PI / w * (x + 0.5) * cx)
                var l = lDc
                var p = pDc
                var q = qDc
                var a = aDc

                var j = 0
                for (cy in 0 until ly) {
                    val fy2 = fy[cy] * 2
                    var cx = if (cy == 0) 1 else 0
                    while (cx * ly < lx * (ly - cy)) {
                        l += lAc[j] * fx[cx] * fy2
                        cx++
                        j++
                    }
                }

                j = 0
                for (cy in 0 until 3) {
                    val fy2 = fy[cy] * 2
                    var cx = if (cy == 0) 1 else 0
                    while (cx < 3 - cy) {
                        val f = fx[cx] * fy2
                        p += pAc[j] * f
                        q += qAc[j] * f
                        cx++
                        j++
                    }
                }

                if (hasAlpha) {
                    j = 0
                    for (cy in 0 until 5) {
                        val fy2 = fy[cy] * 2
                        var cx = if (cy == 0) 1 else 0
                        while (cx < 5 - cy) {
                            a += aAc[j] * fx[cx] * fy2
                            cx++
                            j++
                        }
                    }
                }

                val b = l - 2.0 / 3.0 * p
                val r = (3.0 * l - b + q) / 2.0
                val g = r - q
                argb[y * w + x] = pack(a, r, g, b)
            }
        }
        return ThumbHashImage(w, h, argb)
    }

    private fun ByteArray.u(index: Int): Int = this[index].toInt() and 0xFF

    private fun roundHalfUp(value: Double): Int = floor(value + 0.5).toInt()

    // Matches the reference implementation: clamp to [0, 1], scale by 255 and truncate.
    private fun channel(value: Double): Int = max(0, (255 * min(1.0, value)).toInt())

    private fun pack(a: Double, r: Double, g: Double, b: Double): Int =
        (channel(a) shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
}
