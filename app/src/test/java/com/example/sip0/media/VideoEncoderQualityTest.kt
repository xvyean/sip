package com.example.sip0.media

import android.media.MediaCodecInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoEncoderQualityTest {

    @Test
    fun `android sender uses desktop-friendly low fragmentation video quality`() {
        assertEquals(360, VideoEncoder.WIDTH)
        assertEquals(480, VideoEncoder.HEIGHT)
        assertEquals(15, VideoEncoder.FPS)
        assertTrue(VideoEncoder.BIT_RATE in 500_000..700_000)
        assertTrue(VideoEncoder.I_FRAME_INTERVAL <= 1)
        assertEquals(
            MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR,
            VideoEncoder.BITRATE_MODE
        )
    }
}
