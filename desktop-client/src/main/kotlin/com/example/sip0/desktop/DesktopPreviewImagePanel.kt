package com.example.sip0.desktop

import java.awt.BorderLayout
import java.awt.Color
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Point
import java.awt.RenderingHints
import java.awt.Rectangle
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import javax.swing.JPanel
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal data class DesktopLocalPreviewBounds(
    val width: Int,
    val height: Int,
    val startPadding: Int,
    val bottomPadding: Int,
    val x: Int? = null,
    val y: Int? = null
)

internal class DesktopCallVideoImagePanel(
    remoteImage: BufferedImage?,
    localImage: BufferedImage?,
    localPreviewBounds: DesktopLocalPreviewBounds,
    placeholder: String,
    private var onLocalPreviewMoved: (Int, Int) -> Unit = { _, _ -> }
) : JPanel(BorderLayout()) {
    private var remoteImage: BufferedImage? = remoteImage
    private var localImage: BufferedImage? = localImage
    private var localPreviewBounds: DesktopLocalPreviewBounds = localPreviewBounds
    private var placeholder: String = placeholder

    init {
        background = Color.BLACK
        isOpaque = true
        isDoubleBuffered = true
        installLocalPreviewDrag()
    }

    fun updateImages(
        remoteImage: BufferedImage?,
        localImage: BufferedImage?,
        localPreviewBounds: DesktopLocalPreviewBounds,
        placeholder: String
    ): Boolean {
        if (
            this.remoteImage === remoteImage &&
            this.localImage === localImage &&
            this.localPreviewBounds == localPreviewBounds &&
            this.placeholder == placeholder
        ) {
            return false
        }
        this.remoteImage = remoteImage
        this.localImage = localImage
        this.localPreviewBounds = localPreviewBounds
        this.placeholder = placeholder
        DesktopVideoTelemetryRegistry.callRemote.markPanelUpdated(remoteImage)
        return true
    }

    fun updateLocalPreviewMoveHandler(onLocalPreviewMoved: (Int, Int) -> Unit) {
        this.onLocalPreviewMoved = onLocalPreviewMoved
    }

    override fun paintComponent(graphics: Graphics) {
        val g2 = graphics as? Graphics2D
        g2?.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        graphics.color = background
        graphics.fillRect(0, 0, width, height)

        val remote = remoteImage
        if (remote == null) {
            drawPlaceholder(graphics)
        } else {
            graphics.drawImageContained(remote, 0, 0, width, height)
            DesktopVideoTelemetryRegistry.callRemote.markPainted(remote)
            DesktopVideoTelemetryRegistry.callRemote.logIfDue()
        }

        drawLocalPreview(graphics)
    }

    private fun drawPlaceholder(graphics: Graphics) {
        if (placeholder.isBlank() || width <= 0 || height <= 0) {
            return
        }
        graphics.color = Color.WHITE
        graphics.font = graphics.font.deriveFont(Font.PLAIN, 18f)
        val metrics = graphics.fontMetrics
        val x = (width - metrics.stringWidth(placeholder)) / 2
        val y = (height - metrics.height) / 2 + metrics.ascent
        graphics.drawString(placeholder, x.coerceAtLeast(0), y.coerceAtLeast(metrics.ascent))
    }

    private fun drawLocalPreview(graphics: Graphics) {
        if (width <= 0 || height <= 0) {
            return
        }
        val rect = localPreviewRect()
        val x = rect.x
        val y = rect.y
        val previewWidth = rect.width
        val previewHeight = rect.height

        graphics.color = Color.BLACK
        graphics.fillRect(x, y, previewWidth, previewHeight)
        localImage?.let { image ->
            graphics.drawImageContained(image, x, y, previewWidth, previewHeight)
        }
        graphics.color = Color(0xFFEFEFEF.toInt())
        graphics.drawRect(x, y, previewWidth - 1, previewHeight - 1)
    }

    private fun localPreviewRect(): Rectangle {
        val previewWidth = localPreviewBounds.width.coerceIn(1, width.coerceAtLeast(1))
        val previewHeight = localPreviewBounds.height.coerceIn(1, height.coerceAtLeast(1))
        val defaultX = localPreviewBounds.startPadding.coerceIn(0, (width - previewWidth).coerceAtLeast(0))
        val defaultY = (height - localPreviewBounds.bottomPadding - previewHeight)
            .coerceIn(0, (height - previewHeight).coerceAtLeast(0))
        val x = (localPreviewBounds.x ?: defaultX).coerceIn(0, (width - previewWidth).coerceAtLeast(0))
        val y = (localPreviewBounds.y ?: defaultY).coerceIn(0, (height - previewHeight).coerceAtLeast(0))
        return Rectangle(x, y, previewWidth, previewHeight)
    }

    private fun installLocalPreviewDrag() {
        val adapter = object : MouseAdapter() {
            private var dragStart: Point? = null
            private var previewStart: Point? = null

            override fun mousePressed(event: MouseEvent) {
                val rect = localPreviewRect()
                if (!rect.contains(event.point)) return
                dragStart = event.point
                previewStart = rect.location
            }

            override fun mouseDragged(event: MouseEvent) {
                val start = dragStart ?: return
                val preview = previewStart ?: return
                val rect = localPreviewRect()
                val maxX = (width - rect.width).coerceAtLeast(0)
                val maxY = (height - rect.height).coerceAtLeast(0)
                val nextX = (preview.x + event.x - start.x).coerceIn(0, maxX)
                val nextY = (preview.y + event.y - start.y).coerceIn(0, maxY)
                localPreviewBounds = localPreviewBounds.copy(x = nextX, y = nextY)
                onLocalPreviewMoved(nextX, nextY)
                repaint()
            }

            override fun mouseReleased(event: MouseEvent) {
                dragStart = null
                previewStart = null
            }
        }
        addMouseListener(adapter)
        addMouseMotionListener(adapter)
    }
}

internal class DesktopGroupVideoGridPanel(
    remoteImages: Map<String, BufferedImage?>,
    remotePlaceholders: Map<String, String> = emptyMap(),
    localImage: BufferedImage?,
    localPreviewBounds: DesktopLocalPreviewBounds,
    placeholder: String,
    private var onLocalPreviewMoved: (Int, Int) -> Unit = { _, _ -> }
) : JPanel(BorderLayout()) {
    private var remoteImages: Map<String, BufferedImage?> = remoteImages.toMap()
    private var remotePlaceholders: Map<String, String> = remotePlaceholders.toMap()
    private var localImage: BufferedImage? = localImage
    private var localPreviewBounds: DesktopLocalPreviewBounds = localPreviewBounds
    private var placeholder: String = placeholder

    init {
        background = Color.BLACK
        isOpaque = true
        isDoubleBuffered = true
        installLocalPreviewDrag()
    }

    fun updateImages(
        remoteImages: Map<String, BufferedImage?>,
        remotePlaceholders: Map<String, String> = emptyMap(),
        localImage: BufferedImage?,
        localPreviewBounds: DesktopLocalPreviewBounds,
        placeholder: String
    ): Boolean {
        if (
            this.remoteImages == remoteImages &&
            this.remotePlaceholders == remotePlaceholders &&
            this.localImage === localImage &&
            this.localPreviewBounds == localPreviewBounds &&
            this.placeholder == placeholder
        ) {
            return false
        }
        this.remoteImages = remoteImages.toMap()
        this.remotePlaceholders = remotePlaceholders.toMap()
        this.localImage = localImage
        this.localPreviewBounds = localPreviewBounds
        this.placeholder = placeholder
        remoteImages.values.forEach { image ->
            DesktopVideoTelemetryRegistry.groupRemote.markPanelUpdated(image)
        }
        return true
    }

    fun updateLocalPreviewMoveHandler(onLocalPreviewMoved: (Int, Int) -> Unit) {
        this.onLocalPreviewMoved = onLocalPreviewMoved
    }

    override fun paintComponent(graphics: Graphics) {
        val g2 = graphics as? Graphics2D
        g2?.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        graphics.color = background
        graphics.fillRect(0, 0, width, height)
        if (width <= 0 || height <= 0) return

        val entries = remoteImages.entries.toList()
        if (entries.isEmpty()) {
            drawPlaceholder(graphics, 0, 0, width, height)
            drawLocalPreview(graphics)
            return
        }

        val gap = 6
        val (columns, rows) = desktopVideoGridDimensions(
            count = entries.size,
            areaAspect = width.toDouble() / height.toDouble()
        )
        val cellWidth = ((width - gap * (columns - 1)).toDouble() / columns).coerceAtLeast(1.0)
        val cellHeight = ((height - gap * (rows - 1)).toDouble() / rows).coerceAtLeast(1.0)

        entries.forEachIndexed { index, entry ->
            val row = index / columns
            val column = index % columns
            val itemsInRow = min(columns, entries.size - row * columns)
            val rowWidth = itemsInRow * cellWidth + (itemsInRow - 1) * gap
            val rowStartX = ((width - rowWidth) / 2.0).coerceAtLeast(0.0)
            val x = (rowStartX + column * (cellWidth + gap)).roundToInt()
            val y = (row * (cellHeight + gap)).roundToInt()
            val w = cellWidth.roundToInt().coerceAtLeast(1)
            val h = cellHeight.roundToInt().coerceAtLeast(1)
            val image = entry.value
            if (image == null) {
                graphics.color = Color(0xFF111716.toInt())
                graphics.fillRect(x, y, w, h)
                drawPlaceholder(graphics, x, y, w, h, remotePlaceholders[entry.key] ?: placeholder)
            } else {
                graphics.drawImageCover(image, x, y, w, h)
                DesktopVideoTelemetryRegistry.groupRemote.markPainted(image)
                DesktopVideoTelemetryRegistry.groupRemote.logIfDue()
            }
            graphics.color = Color(0xFF2A2E2C.toInt())
            graphics.drawRect(x, y, w - 1, h - 1)
        }

        drawLocalPreview(graphics)
    }

    private fun drawPlaceholder(graphics: Graphics, x: Int, y: Int, w: Int, h: Int, text: String = placeholder) {
        if (text.isBlank() || w <= 0 || h <= 0) return
        graphics.color = Color.WHITE
        graphics.font = graphics.font.deriveFont(Font.PLAIN, 16f)
        val metrics = graphics.fontMetrics
        val textX = x + (w - metrics.stringWidth(text)) / 2
        val textY = y + (h - metrics.height) / 2 + metrics.ascent
        graphics.drawString(text, textX.coerceAtLeast(x), textY.coerceAtLeast(y + metrics.ascent))
    }

    private fun drawLocalPreview(graphics: Graphics) {
        val rect = localPreviewRect()
        val x = rect.x
        val y = rect.y
        val previewWidth = rect.width
        val previewHeight = rect.height

        graphics.color = Color.BLACK
        graphics.fillRect(x, y, previewWidth, previewHeight)
        localImage?.let { image ->
            graphics.drawImageCover(image, x, y, previewWidth, previewHeight)
        }
        graphics.color = Color(0xFFEFEFEF.toInt())
        graphics.drawRect(x, y, previewWidth - 1, previewHeight - 1)
    }

    private fun localPreviewRect(): Rectangle {
        val previewWidth = localPreviewBounds.width.coerceIn(1, width.coerceAtLeast(1))
        val previewHeight = localPreviewBounds.height.coerceIn(1, height.coerceAtLeast(1))
        val defaultX = (width - localPreviewBounds.startPadding - previewWidth)
            .coerceIn(0, (width - previewWidth).coerceAtLeast(0))
        val defaultY = (height - localPreviewBounds.bottomPadding - previewHeight)
            .coerceIn(0, (height - previewHeight).coerceAtLeast(0))
        val x = (localPreviewBounds.x ?: defaultX).coerceIn(0, (width - previewWidth).coerceAtLeast(0))
        val y = (localPreviewBounds.y ?: defaultY).coerceIn(0, (height - previewHeight).coerceAtLeast(0))
        return Rectangle(x, y, previewWidth, previewHeight)
    }

    private fun installLocalPreviewDrag() {
        val adapter = object : MouseAdapter() {
            private var dragStart: Point? = null
            private var previewStart: Point? = null

            override fun mousePressed(event: MouseEvent) {
                val rect = localPreviewRect()
                if (!rect.contains(event.point)) return
                dragStart = event.point
                previewStart = rect.location
            }

            override fun mouseDragged(event: MouseEvent) {
                val start = dragStart ?: return
                val preview = previewStart ?: return
                val rect = localPreviewRect()
                val maxX = (width - rect.width).coerceAtLeast(0)
                val maxY = (height - rect.height).coerceAtLeast(0)
                val nextX = (preview.x + event.x - start.x).coerceIn(0, maxX)
                val nextY = (preview.y + event.y - start.y).coerceIn(0, maxY)
                localPreviewBounds = localPreviewBounds.copy(x = nextX, y = nextY)
                onLocalPreviewMoved(nextX, nextY)
                repaint()
            }

            override fun mouseReleased(event: MouseEvent) {
                dragStart = null
                previewStart = null
            }
        }
        addMouseListener(adapter)
        addMouseMotionListener(adapter)
    }
}

internal class DesktopVideoImagePanel(
    initialImage: BufferedImage?
) : JPanel(BorderLayout()) {
    private var currentImage: BufferedImage? = initialImage

    fun updateImage(image: BufferedImage?): Boolean {
        currentImage = image
        return true
    }

    override fun paintComponent(graphics: Graphics) {
        super.paintComponent(graphics)
        currentImage?.let { image ->
            graphics.drawImageContained(image, 0, 0, width, height)
        }
    }
}

internal class DesktopPreviewImagePanel(
    initialImage: BufferedImage?
) : JPanel(BorderLayout()) {
    private var currentImage: BufferedImage? = initialImage

    init {
        background = Color.BLACK
        isOpaque = true
        isDoubleBuffered = true
    }

    fun updateImage(image: BufferedImage?): Boolean {
        if (currentImage === image) {
            return false
        }
        currentImage = image
        return true
    }

    override fun paintComponent(graphics: Graphics) {
        val image = currentImage
        if (image == null || width <= 0 || height <= 0) {
            graphics.color = background
            graphics.fillRect(0, 0, width, height)
            return
        }
        graphics.drawImageContained(image, 0, 0, width, height)
    }
}

private fun Graphics.drawImageContained(
    image: BufferedImage,
    x: Int,
    y: Int,
    width: Int,
    height: Int
) {
    if (width <= 0 || height <= 0 || image.width <= 0 || image.height <= 0) return
    val scale = min(
        width.toDouble() / image.width.toDouble(),
        height.toDouble() / image.height.toDouble()
    )
    val drawWidth = (image.width * scale).roundToInt().coerceIn(1, width)
    val drawHeight = (image.height * scale).roundToInt().coerceIn(1, height)
    val drawX = x + (width - drawWidth) / 2
    val drawY = y + (height - drawHeight) / 2
    drawImage(image, drawX, drawY, drawWidth, drawHeight, null)
}

/**
 * Draws [image] so it covers the whole `width` x `height` cell, cropping the overflow and keeping
 * the source aspect ratio (no black bars). Painting is clipped to the cell so the scaled-up frame
 * never bleeds into neighbouring tiles.
 */
private fun Graphics.drawImageCover(
    image: BufferedImage,
    x: Int,
    y: Int,
    width: Int,
    height: Int
) {
    if (width <= 0 || height <= 0 || image.width <= 0 || image.height <= 0) return
    val scale = max(
        width.toDouble() / image.width.toDouble(),
        height.toDouble() / image.height.toDouble()
    )
    val drawWidth = (image.width * scale).roundToInt().coerceAtLeast(width)
    val drawHeight = (image.height * scale).roundToInt().coerceAtLeast(height)
    val cell = create(x, y, width, height)
    try {
        cell.drawImage(image, (width - drawWidth) / 2, (height - drawHeight) / 2, drawWidth, drawHeight, null)
    } finally {
        cell.dispose()
    }
}
