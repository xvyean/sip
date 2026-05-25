package com.example.sip0.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DesktopImageAttachmentPolicyTest {
    @Test
    fun imageMimeTypesAreDetectedCaseInsensitively() {
        assertTrue(isDesktopImageMimeType("image/png"))
        assertTrue(isDesktopImageMimeType("IMAGE/JPEG"))
        assertTrue(isDesktopImageMimeType(" image/webp "))
    }

    @Test
    fun nonImageMimeTypesAreNotImages() {
        assertFalse(isDesktopImageMimeType("video/mp4"))
        assertFalse(isDesktopImageMimeType("application/octet-stream"))
        assertFalse(isDesktopImageMimeType(""))
    }

    @Test
    fun bestDesktopImageSourcePrefersLocalThumbnailThenRemote() {
        assertEquals(
            "C:/cache/outgoing.png",
            bestDesktopImageSource(
                localPath = "C:/cache/outgoing.png",
                thumbnailUrl = "https://example.test/thumb.png",
                remoteUrl = "https://example.test/original.png"
            )
        )
        assertEquals(
            "https://example.test/thumb.png",
            bestDesktopImageSource(
                localPath = null,
                thumbnailUrl = "https://example.test/thumb.png",
                remoteUrl = "https://example.test/original.png"
            )
        )
        assertEquals(
            "https://example.test/original.png",
            bestDesktopImageSource(
                localPath = "",
                thumbnailUrl = null,
                remoteUrl = "https://example.test/original.png"
            )
        )
        assertNull(bestDesktopImageSource(localPath = "", thumbnailUrl = "", remoteUrl = ""))
    }
}
