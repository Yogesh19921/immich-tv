package app.immichtv.core.media

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.abs

/**
 * Compares the Kotlin decoder with the reference JS implementation (thumbhash@0.1.x). The vectors in
 * `thumbhash/vectors.json` contain real hashes from an Immich server plus synthetic images with and
 * without alpha, and were produced by running the original `thumbHashToRGBA` on them.
 */
@OptIn(ExperimentalEncodingApi::class)
class ThumbHashTest {

    private val vectors: JsonArray = Json.parseToJsonElement(
        javaClass.classLoader!!.getResourceAsStream("thumbhash/vectors.json")!!.reader().readText(),
    ).jsonArray

    @Test
    fun decodedPixelsMatchReferenceImplementation() {
        assertTrue(vectors.size >= 8)
        for (element in vectors) {
            val v = element.jsonObject
            val name = v.str("name")
            val image = ThumbHash.decode(Base64.decode(v.str("hash")))
            val expected = Base64.decode(v.str("rgba"))

            assertEquals("$name width", v["width"]!!.jsonPrimitive.int, image.width)
            assertEquals("$name height", v["height"]!!.jsonPrimitive.int, image.height)
            assertEquals("$name pixel count", expected.size / 4, image.argb.size)

            var worst = 0
            image.argb.forEachIndexed { i, pixel ->
                val got = intArrayOf(pixel shr 16 and 0xFF, pixel shr 8 and 0xFF, pixel and 0xFF, pixel ushr 24)
                for (c in 0..3) {
                    worst = maxOf(worst, abs(got[c] - (expected[i * 4 + c].toInt() and 0xFF)))
                }
            }
            assertTrue("$name differs from the reference by $worst levels", worst <= 1)
        }
    }

    @Test
    fun averageColorAndAspectRatioMatchReference() {
        for (element in vectors) {
            val v = element.jsonObject
            val hash = Base64.decode(v.str("hash"))
            assertEquals(v["ratio"]!!.jsonPrimitive.double, ThumbHash.approximateAspectRatio(hash), 1e-9)

            val avg = (v["average"] as JsonArray).map { it.jsonPrimitive.double }
            val argb = ThumbHash.averageColor(hash)
            val got = doubleArrayOf((argb shr 16 and 0xFF) / 255.0, (argb shr 8 and 0xFF) / 255.0, (argb and 0xFF) / 255.0, (argb ushr 24) / 255.0)
            for (c in 0..3) assertEquals("${v.str("name")} channel $c", avg[c], got[c], 1.5 / 255)
        }
    }

    @Test
    fun invalidInputIsRejectedGracefully() {
        assertNull(ThumbHash.decodeBase64("not base64 !!"))
        assertNull(ThumbHash.decodeBase64("AAA="))
        assertNotNull(ThumbHash.decodeBase64(vectors[0].jsonObject.str("hash")))
    }

    private fun JsonObject.str(key: String): String = this[key]!!.jsonPrimitive.content
}
