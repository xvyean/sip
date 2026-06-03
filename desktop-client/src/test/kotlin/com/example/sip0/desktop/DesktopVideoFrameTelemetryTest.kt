package com.example.sip0.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage

class DesktopVideoFrameTelemetryTest {

    @Test
    fun `telemetry tracks publish update and paint timings for a remote frame`() {
        val image = BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB)
        val telemetry = DesktopVideoFrameTelemetry("test")

        telemetry.markPublished(image, nowNanos = 1_000L)
        telemetry.markPanelUpdated(image, nowNanos = 4_000L)
        telemetry.markPainted(image, nowNanos = 9_000L)

        val snapshot = telemetry.snapshot()

        assertEquals(1, snapshot.publishedFrames)
        assertEquals(1, snapshot.panelUpdates)
        assertEquals(1, snapshot.paintedFrames)
        assertEquals(0.003, snapshot.lastPublishToUpdateMs, 0.0001)
        assertEquals(0.005, snapshot.lastUpdateToPaintMs, 0.0001)
        assertEquals(0.008, snapshot.lastPublishToPaintMs, 0.0001)
        assertTrue(snapshot.toLogLine().contains("ui=test"))
    }
}
