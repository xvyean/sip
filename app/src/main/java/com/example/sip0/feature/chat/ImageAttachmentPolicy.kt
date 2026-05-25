package com.example.sip0.feature.chat

internal fun isImageMimeType(mimeType: String): Boolean {
    return mimeType.trim().startsWith("image/", ignoreCase = true)
}

internal fun bestImageSource(
    localPath: String?,
    thumbnailUrl: String?,
    remoteUrl: String?
): String? {
    return listOf(localPath, thumbnailUrl, remoteUrl).firstOrNull { !it.isNullOrBlank() }
}
