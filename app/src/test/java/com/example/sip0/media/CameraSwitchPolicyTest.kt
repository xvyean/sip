package com.example.sip0.media

import android.hardware.camera2.CameraCharacteristics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraSwitchPolicyTest {

    @Test
    fun `target facing unavailable keeps current camera`() {
        val next = CameraSwitchPolicy.nextFacing(
            currentFacing = CameraCharacteristics.LENS_FACING_FRONT,
            availableFacings = setOf(CameraCharacteristics.LENS_FACING_FRONT)
        )

        assertNull(next)
    }

    @Test
    fun `target facing available switches to opposite camera`() {
        val next = CameraSwitchPolicy.nextFacing(
            currentFacing = CameraCharacteristics.LENS_FACING_FRONT,
            availableFacings = setOf(
                CameraCharacteristics.LENS_FACING_FRONT,
                CameraCharacteristics.LENS_FACING_BACK
            )
        )

        assertEquals(CameraCharacteristics.LENS_FACING_BACK, next)
    }

    @Test
    fun `front camera encode rotation follows sensor and display orientation`() {
        val rotation = CameraOrientationPolicy.encodeRotationDegrees(
            sensorOrientation = 270,
            deviceRotationDegrees = 0,
            facing = CameraCharacteristics.LENS_FACING_FRONT
        )

        assertEquals(270, rotation)
    }

    @Test
    fun `back camera encode rotation subtracts display orientation`() {
        val rotation = CameraOrientationPolicy.encodeRotationDegrees(
            sensorOrientation = 90,
            deviceRotationDegrees = 270,
            facing = CameraCharacteristics.LENS_FACING_BACK
        )

        assertEquals(180, rotation)
    }
}
