package com.example.sip0.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreviewAttachmentCoordinatorTest {

    @Test
    fun `defers preview attachment until first session is ready`() {
        val coordinator = PreviewAttachmentCoordinator<String>()

        coordinator.onVideoStart(initialPreview = null)

        assertNull(coordinator.onPreviewAvailable("preview-a"))
        assertEquals("preview-a", coordinator.onSessionReady())
    }

    @Test
    fun `latest preview wins before session becomes ready`() {
        val coordinator = PreviewAttachmentCoordinator<String>()

        coordinator.onVideoStart(initialPreview = null)

        assertNull(coordinator.onPreviewAvailable("preview-a"))
        assertNull(coordinator.onPreviewAvailable("preview-b"))
        assertEquals("preview-b", coordinator.onSessionReady())
    }

    @Test
    fun `does not request reattach for preview already included in start`() {
        val coordinator = PreviewAttachmentCoordinator<String>()

        coordinator.onVideoStart(initialPreview = "preview-a")

        assertNull(coordinator.onPreviewAvailable("preview-a"))
        assertNull(coordinator.onSessionReady())
        assertNull(coordinator.onPreviewAvailable("preview-a"))
    }

    @Test
    fun `queues next preview while a reconfiguration is still in flight`() {
        val coordinator = PreviewAttachmentCoordinator<String>()

        coordinator.onVideoStart(initialPreview = null)

        assertNull(coordinator.onPreviewAvailable("preview-a"))
        assertEquals("preview-a", coordinator.onSessionReady())
        assertNull(coordinator.onPreviewAvailable("preview-b"))
        assertEquals("preview-b", coordinator.onSessionReady())
    }
}
