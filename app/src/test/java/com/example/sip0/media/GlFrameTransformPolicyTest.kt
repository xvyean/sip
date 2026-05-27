package com.example.sip0.media

import org.junit.Assert.assertEquals
import org.junit.Test

class GlFrameTransformPolicyTest {

    @Test
    fun `renderer does not apply camera orientation as an extra geometry rotation`() {
        assertEquals(0f, GlFrameTransformPolicy.mvpRotationDegrees(0))
        assertEquals(0f, GlFrameTransformPolicy.mvpRotationDegrees(90))
        assertEquals(0f, GlFrameTransformPolicy.mvpRotationDegrees(180))
        assertEquals(0f, GlFrameTransformPolicy.mvpRotationDegrees(270))
    }
}
