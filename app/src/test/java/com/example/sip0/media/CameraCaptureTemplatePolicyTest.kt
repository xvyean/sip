package com.example.sip0.media

import android.hardware.camera2.CameraDevice
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraCaptureTemplatePolicyTest {

    @Test
    fun `video calls use preview template to minimize camera pipeline latency`() {
        assertEquals(
            CameraDevice.TEMPLATE_PREVIEW,
            CameraCaptureTemplatePolicy.videoCallTemplate()
        )
    }
}
