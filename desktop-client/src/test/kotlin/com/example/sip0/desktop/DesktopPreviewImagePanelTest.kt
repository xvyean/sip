package com.example.sip0.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.awt.Color
import java.awt.image.BufferedImage

class DesktopPreviewImagePanelTest {

    @Test
    fun `preview image panel is opaque black and double buffered`() {
        val panel = DesktopPreviewImagePanel(null)

        assertTrue(panel.isOpaque)
        assertTrue(panel.isDoubleBuffered)
        assertEquals(Color.BLACK, panel.background)
    }

    @Test
    fun `same frame reference is ignored so unrelated recompositions do not repaint preview`() {
        val firstFrame = testImage(Color.RED)
        val panel = DesktopPreviewImagePanel(firstFrame)

        assertFalse(panel.updateImage(firstFrame))

        val nextFrame = testImage(Color.BLUE)
        assertTrue(panel.updateImage(nextFrame))
        assertFalse(panel.updateImage(nextFrame))
    }

    @Test
    fun `standard video image panel repaints even when same frame reference is provided`() {
        val frame = testImage(Color.RED)
        val panel = DesktopVideoImagePanel(frame)

        assertTrue(panel.updateImage(frame))
    }

    @Test
    fun `call video image panel draws local preview over remote frame in one swing component`() {
        val remote = testImage(Color.RED, width = 6, height = 6)
        val local = testImage(Color.BLUE, width = 3, height = 3)
        val panel = DesktopCallVideoImagePanel(
            remoteImage = remote,
            localImage = local,
            localPreviewBounds = DesktopLocalPreviewBounds(
                width = 3,
                height = 3,
                startPadding = 1,
                bottomPadding = 1
            ),
            placeholder = "waiting"
        )
        panel.setSize(6, 6)
        val canvas = testImage(Color.BLACK, width = 6, height = 6)
        val graphics = canvas.createGraphics()
        try {
            panel.paint(graphics)
        } finally {
            graphics.dispose()
        }

        assertEquals(Color.RED.rgb, canvas.getRGB(0, 0))
        assertEquals(Color.BLUE.rgb, canvas.getRGB(2, 3))
        assertEquals(Color.RED.rgb, canvas.getRGB(5, 5))
    }

    @Test
    fun `call video image panel preserves remote frame aspect ratio`() {
        val panel = DesktopCallVideoImagePanel(
            remoteImage = testImage(Color.RED, width = 2, height = 4),
            localImage = null,
            localPreviewBounds = DesktopLocalPreviewBounds(
                width = 1,
                height = 1,
                startPadding = 0,
                bottomPadding = 0
            ),
            placeholder = "waiting"
        )
        panel.setSize(8, 4)
        val canvas = testImage(Color.BLACK, width = 8, height = 4)
        val graphics = canvas.createGraphics()
        try {
            panel.paint(graphics)
        } finally {
            graphics.dispose()
        }

        assertEquals(Color.BLACK.rgb, canvas.getRGB(1, 1))
        assertEquals(Color.RED.rgb, canvas.getRGB(4, 2))
        assertEquals(Color.BLACK.rgb, canvas.getRGB(6, 1))
    }

    @Test
    fun `call video image panel skips repaint only when both frames and local bounds are unchanged`() {
        val remote = testImage(Color.RED)
        val local = testImage(Color.BLUE)
        val bounds = DesktopLocalPreviewBounds(width = 2, height = 2, startPadding = 1, bottomPadding = 1)
        val panel = DesktopCallVideoImagePanel(remote, local, bounds, "waiting")

        assertFalse(panel.updateImages(remote, local, bounds, "waiting"))
        assertTrue(panel.updateImages(testImage(Color.GREEN), local, bounds, "waiting"))
        assertTrue(panel.updateImages(remote, local, bounds.copy(width = 3), "waiting"))
        assertTrue(panel.updateImages(remote, local, bounds, "starting"))
    }

    @Test
    fun `group video grid panel draws multiple remote frames in side by side tiles`() {
        val panel = DesktopGroupVideoGridPanel(
            remoteImages = linkedMapOf(
                "101" to testImage(Color.RED, width = 4, height = 4),
                "102" to testImage(Color.GREEN, width = 4, height = 4)
            ),
            localImage = null,
            localPreviewBounds = DesktopLocalPreviewBounds(
                width = 1,
                height = 1,
                startPadding = 0,
                bottomPadding = 0
            ),
            placeholder = "waiting"
        )
        // A landscape canvas places two tiles in a 2x1 grid; each tile centre carries its own frame.
        panel.setSize(100, 40)
        val canvas = testImage(Color.BLACK, width = 100, height = 40)
        val graphics = canvas.createGraphics()
        try {
            panel.paint(graphics)
        } finally {
            graphics.dispose()
        }

        assertEquals(Color.RED.rgb, canvas.getRGB(23, 20))
        assertEquals(Color.GREEN.rgb, canvas.getRGB(76, 20))
    }

    @Test
    fun `group video grid panel crops remote frame to fill each tile without letterbox bars`() {
        val panel = DesktopGroupVideoGridPanel(
            remoteImages = linkedMapOf(
                // Portrait source in a landscape tile: crop-to-fill must fill the whole tile.
                "101" to testImage(Color.RED, width = 2, height = 4)
            ),
            localImage = null,
            localPreviewBounds = DesktopLocalPreviewBounds(
                width = 1,
                height = 1,
                startPadding = 0,
                bottomPadding = 0
            ),
            placeholder = "waiting"
        )
        panel.setSize(8, 4)
        val canvas = testImage(Color.BLACK, width = 8, height = 4)
        val graphics = canvas.createGraphics()
        try {
            panel.paint(graphics)
        } finally {
            graphics.dispose()
        }

        // No black side bars: the frame is cropped to cover the full width.
        assertEquals(Color.RED.rgb, canvas.getRGB(1, 1))
        assertEquals(Color.RED.rgb, canvas.getRGB(4, 2))
        assertEquals(Color.RED.rgb, canvas.getRGB(6, 1))
    }

    @Test
    fun `preview image panel draws the latest frame`() {
        val panel = DesktopPreviewImagePanel(testImage(Color.RED, width = 4, height = 4))
        panel.setSize(4, 4)
        val canvas = testImage(Color.BLACK, width = 4, height = 4)
        val graphics = canvas.createGraphics()
        try {
            panel.paint(graphics)
        } finally {
            graphics.dispose()
        }

        assertEquals(Color.RED.rgb, canvas.getRGB(0, 0))
        assertEquals(Color.RED.rgb, canvas.getRGB(3, 3))
    }

    @Test
    fun `clearing preview image paints stable black background`() {
        val panel = DesktopPreviewImagePanel(testImage(Color.RED))
        assertTrue(panel.updateImage(null))
        panel.setSize(4, 4)
        val canvas = testImage(Color.MAGENTA, width = 4, height = 4)
        val graphics = canvas.createGraphics()
        try {
            panel.paint(graphics)
        } finally {
            graphics.dispose()
        }

        assertEquals(Color.BLACK.rgb, canvas.getRGB(0, 0))
        assertEquals(Color.BLACK.rgb, canvas.getRGB(3, 3))
    }

    @Test
    fun `missing frame paints stable black background`() {
        val panel = DesktopPreviewImagePanel(null)
        panel.setSize(4, 4)
        val canvas = testImage(Color.MAGENTA, width = 4, height = 4)
        val graphics = canvas.createGraphics()
        try {
            panel.paint(graphics)
        } finally {
            graphics.dispose()
        }

        assertEquals(Color.BLACK.rgb, canvas.getRGB(0, 0))
        assertEquals(Color.BLACK.rgb, canvas.getRGB(3, 3))
    }

    private fun testImage(
        color: Color,
        width: Int = 2,
        height: Int = 2
    ): BufferedImage {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val graphics = image.createGraphics()
        try {
            graphics.color = color
            graphics.fillRect(0, 0, width, height)
        } finally {
            graphics.dispose()
        }
        return image
    }
}
