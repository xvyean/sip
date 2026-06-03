package com.example.sip0.media

import android.media.MediaCodecInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoEncoderQualityTest {

    @Test
    fun `android sender uses desktop-friendly low latency video quality`() {
        assertEquals(480, VideoEncoder.WIDTH)
        assertEquals(640, VideoEncoder.HEIGHT)
        assertEquals(15, VideoEncoder.FPS)
        assertTrue(VideoEncoder.BIT_RATE in 600_000..900_000)
        assertTrue(VideoEncoder.I_FRAME_INTERVAL <= 1)
        assertEquals(
            MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR,
            VideoEncoder.BITRATE_MODE
        )
    }

    @Test
    fun `android encoder requests low latency codec scheduling`() {
        val settings = VideoEncoder().lowLatencySettings()

        assertEquals(VideoEncoder.LOW_LATENCY_FRAMES, settings.latencyFrames)
        assertEquals(0, settings.priority)
        assertEquals(VideoEncoder.FPS, settings.frameRate)
        assertEquals(VideoEncoder.BIT_RATE, settings.bitRate)
    }
}
