package com.example.sip0.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoSurfaceBufferPolicyTest {

    @Test
    fun `surface texture buffer uses content dimensions instead of tiny view dimensions`() {
        val size = VideoSurfaceBufferPolicy.defaultBufferSize(
            contentWidth = 360,
            contentHeight = 480
        )

        assertEquals(360, size.width)
        assertEquals(480, size.height)
    }

    @Test
    fun `surface texture buffer falls back to view dimensions when content is invalid`() {
        val size = VideoSurfaceBufferPolicy.defaultBufferSize(
            contentWidth = 0,
            contentHeight = -1,
            viewWidth = 108,
            viewHeight = 148
        )

        assertEquals(108, size.width)
        assertEquals(148, size.height)
    }
}
