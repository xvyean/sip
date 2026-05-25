package com.example.sip0.desktop

internal fun isDesktopImageMimeType(mimeType: String): Boolean {
    return mimeType.trim().startsWith("image/", ignoreCase = true)
}

internal fun bestDesktopImageSource(
    localPath: String?,
    thumbnailUrl: String?,
    remoteUrl: String?
): String? {
    return listOf(localPath, thumbnailUrl, remoteUrl).firstOrNull { !it.isNullOrBlank() }
}
