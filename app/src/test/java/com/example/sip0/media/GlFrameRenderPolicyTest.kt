package com.example.sip0.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlFrameRenderPolicyTest {

    @Test
    fun `latest frame policy collapses accumulated camera frames into one render`() {
        val policy = LatestFrameRenderPolicy()

        policy.onFrameAvailable()
        policy.onFrameAvailable()
        policy.onFrameAvailable()

        assertEquals(3, policy.consumeForRender())
        assertEquals(2, policy.droppedStaleFrames)
        assertEquals(0, policy.pendingFrames)
        assertEquals(1, policy.renderedFrames)
        assertEquals(0, policy.consumeForRender())
    }

    @Test
    fun `latest frame policy counts one render when a single frame is pending`() {
        val policy = LatestFrameRenderPolicy()

        policy.onFrameAvailable()

        assertEquals(1, policy.consumeForRender())
        assertEquals(0, policy.droppedStaleFrames)
        assertEquals(1, policy.renderedFrames)
    }

    @Test
    fun `encoder presentation time uses render clock`() {
        assertEquals(123_456_789L, EncoderPresentationTimePolicy.presentationTimeNanos(123_456_789L))
    }
}
