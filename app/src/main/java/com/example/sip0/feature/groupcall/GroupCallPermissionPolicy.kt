package com.example.sip0.feature.groupcall

import android.Manifest

internal val groupVideoCallRuntimePermissions = listOf(
    Manifest.permission.RECORD_AUDIO,
    Manifest.permission.CAMERA
)

internal fun hasGroupVideoCallRuntimePermissions(
    hasPermission: (String) -> Boolean
): Boolean {
    return groupVideoCallRuntimePermissions.all(hasPermission)
}

internal fun groupVideoCallPermissionResultGranted(
    result: Map<String, Boolean>
): Boolean {
    return groupVideoCallRuntimePermissions.all { result[it] == true }
}
