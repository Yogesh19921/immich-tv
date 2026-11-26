package app.immichtv.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoDiagnosticsTest {

    private val phoneHevc = VideoDiagnostics(
        mimeType = "video/hevc",
        codecs = "hvc1.2.4.L120.B0",
        streamWidth = 1920,
        streamHeight = 1080,
        rotationDegrees = 90,
        frameRate = 59.94f,
        bitrate = 12_595_000,
        dynamicRange = "HLG",
        decoder = "OMX.MTK.VIDEO.DECODER.HEVC",
        shownWidth = 1080,
        shownHeight = 1920,
    )

    @Test
    fun aFlaggedPhoneVideoIsReportedAsTurnedWithBothShapes() {
        val text = phoneHevc.lines(display = "3840x2160 @ 60 Hz", windowWidth = 1920, windowHeight = 1080)

        assertEquals("HEVC (H.265)  hvc1.2.4.L120.B0  HLG", text[0])
        assertEquals("stream 1920x1080  rotation flag 90°  59.9 fps  12.6 Mbit/s", text[1])
        assertEquals("player lays out 1080x1920 (portrait 1:1.78)  = turned: expects the decoder to rotate", text[2])
        assertEquals("decoder OMX.MTK.VIDEO.DECODER.HEVC", text[3])
        assertEquals("fits as 608x1080 px in the 1920x1080 window", text[4])
        assertEquals("display 3840x2160 @ 60 Hz", text[5])
        assertTrue(phoneHevc.layoutIsTurned)
    }

    @Test
    fun anUnflaggedLandscapeVideoIsNotTurned() {
        val video = VideoDiagnostics(
            mimeType = "video/avc", streamWidth = 1280, streamHeight = 720, shownWidth = 1280, shownHeight = 720,
        )

        assertFalse(video.layoutIsTurned)
        assertEquals("player lays out 1280x720 (landscape 1.78:1)", video.lines(null, 1920, 1080)[2])
    }

    @Test
    fun nonSquarePixelsChangeTheShapeButNotTheLayoutSize() {
        val video = VideoDiagnostics(
            streamWidth = 960, streamHeight = 720, pixelRatio = 4f / 3f,
            shownWidth = 960, shownHeight = 720, shownPixelRatio = 4f / 3f,
        )

        assertEquals(16f / 9f, video.shownAspect, 0.001f)
        assertTrue(video.lines(null, 1920, 1080).any { it.contains("pixel ratio 1.33") })
        assertTrue(video.lines(null, 1920, 1080).contains("fits as 1920x1080 px in the 1920x1080 window"))
    }

    @Test
    fun theSurfaceAndDroppedFramesAreReported() {
        val video = VideoDiagnostics(
            streamWidth = 1280, streamHeight = 720, shownWidth = 720, shownHeight = 1280, rotationDegrees = 90,
            surface = "TextureView", droppedFrames = 3,
        )

        assertTrue(video.lines(null, 1920, 1080).contains("draws into a TextureView  (dropped 3 frames)"))
        assertTrue(video.copy(droppedFrames = 0).lines(null, 1920, 1080).contains("draws into a TextureView"))
    }

    @Test
    fun withoutAVideoTheOverlaySaysSo() {
        assertEquals(listOf("No video yet", "display 1920x1080"), VideoDiagnostics.EMPTY.lines("1920x1080", 1920, 1080))
    }

    @Test
    fun fitInsideKeepsTheShapeAndStaysInTheBox() {
        // A portrait video in a landscape screen: the height is the limit.
        assertEquals(608 to 1080, VideoDiagnostics.fitInside(1080f / 1920f, 1920, 1080))
        // A landscape video in the same screen fills it.
        assertEquals(1920 to 1080, VideoDiagnostics.fitInside(16f / 9f, 1920, 1080))
        assertEquals(0 to 0, VideoDiagnostics.fitInside(0f, 1920, 1080))
    }

    @Test
    fun shapesAreNamedInWords() {
        assertEquals("square", VideoDiagnostics.shape(1f))
        assertEquals("unknown shape", VideoDiagnostics.shape(0f))
        assertEquals("H.264", VideoDiagnostics.codecLabel("video/avc"))
        assertEquals("video/x-unknown", VideoDiagnostics.codecLabel("video/x-unknown"))
    }
}
