package com.example.sip0.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageAttachmentPolicyTest {
    @Test
    fun imageMimeTypesAreDetectedCaseInsensitively() {
        assertTrue(isImageMimeType("image/png"))
        assertTrue(isImageMimeType("IMAGE/JPEG"))
        assertTrue(isImageMimeType(" image/webp "))
    }

    @Test
    fun nonImageMimeTypesAreNotImageMessages() {
        assertFalse(isImageMimeType("video/mp4"))
        assertFalse(isImageMimeType("application/octet-stream"))
        assertFalse(isImageMimeType(""))
    }

    @Test
    fun bestImageSourcePrefersLocalThumbnailThenRemote() {
        assertEquals(
            "/cache/outgoing.jpg",
            bestImageSource(
                localPath = "/cache/outgoing.jpg",
                thumbnailUrl = "https://example.test/thumb.jpg",
                remoteUrl = "https://example.test/original.jpg"
            )
        )
        assertEquals(
            "https://example.test/thumb.jpg",
            bestImageSource(
                localPath = null,
                thumbnailUrl = "https://example.test/thumb.jpg",
                remoteUrl = "https://example.test/original.jpg"
            )
        )
        assertEquals(
            "https://example.test/original.jpg",
            bestImageSource(
                localPath = "",
                thumbnailUrl = null,
                remoteUrl = "https://example.test/original.jpg"
            )
        )
        assertNull(bestImageSource(localPath = "", thumbnailUrl = "", remoteUrl = ""))
    }
}
