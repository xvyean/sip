package com.example.sip0.media

import android.media.MediaCodecInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoEncoderQualityTest {

    @Test
    fun `android sender uses desktop-friendly stable video quality`() {
        assertEquals(480, VideoEncoder.WIDTH)
        assertEquals(640, VideoEncoder.HEIGHT)
        assertEquals(20, VideoEncoder.FPS)
        assertTrue(VideoEncoder.BIT_RATE in 1_000_000..1_400_000)
        assertTrue(VideoEncoder.I_FRAME_INTERVAL <= 1)
        assertEquals(
            MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR,
            VideoEncoder.BITRATE_MODE
        )
    }
}
