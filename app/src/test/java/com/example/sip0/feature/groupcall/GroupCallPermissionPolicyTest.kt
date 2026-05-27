package com.example.sip0.feature.groupcall

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupCallPermissionPolicyTest {
    @Test
    fun groupVideoCallRequiresAudioAndCameraPermissions() {
        assertEquals(
            listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA),
            groupVideoCallRuntimePermissions
        )
    }

    @Test
    fun groupVideoCallCanStartOnlyWhenBothPermissionsAreAlreadyGranted() {
        assertTrue(hasGroupVideoCallRuntimePermissions { true })
        assertFalse(hasGroupVideoCallRuntimePermissions { permission ->
            permission != Manifest.permission.RECORD_AUDIO
        })
        assertFalse(hasGroupVideoCallRuntimePermissions { permission ->
            permission != Manifest.permission.CAMERA
        })
    }

    @Test
    fun groupVideoCallPermissionResultRequiresBothPermissionsGranted() {
        assertTrue(
            groupVideoCallPermissionResultGranted(
                mapOf(
                    Manifest.permission.RECORD_AUDIO to true,
                    Manifest.permission.CAMERA to true
                )
            )
        )
        assertFalse(
            groupVideoCallPermissionResultGranted(
                mapOf(
                    Manifest.permission.RECORD_AUDIO to true,
                    Manifest.permission.CAMERA to false
                )
            )
        )
        assertFalse(
            groupVideoCallPermissionResultGranted(
                mapOf(
                    Manifest.permission.RECORD_AUDIO to false,
                    Manifest.permission.CAMERA to true
                )
            )
        )
    }
}
