package com.example.sip0.desktop

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

class DesktopImageAttachmentPreviewLoaderTest {
    @Test
    fun `preview load returns null when remote download fails`() = runBlocking {
        val image = loadDesktopImageAttachmentPreview(
            attachment = testAttachment(remoteUrl = "http://10.129.63.62:8081/v1/files/content/file-1"),
            onLoadAttachmentPreview = { error("stale host is unreachable") }
        )

        assertNull(image)
    }

    @Test
    fun `preview load returns null for corrupt local image`() = runBlocking {
        val corrupt = File.createTempFile("desktop-preview", ".png")
        try {
            corrupt.writeText("not an image")

            val image = loadDesktopImageAttachmentPreview(
                attachment = testAttachment(localPath = corrupt.absolutePath),
                onLoadAttachmentPreview = { error("local file should be tried first") }
            )

            assertNull(image)
        } finally {
            corrupt.delete()
        }
    }

    @Test
    fun `preview load decodes valid local image`() = runBlocking {
        val valid = File.createTempFile("desktop-preview", ".png")
        try {
            ImageIO.write(BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB).apply {
                setRGB(0, 0, Color.RED.rgb)
            }, "png", valid)

            val image = loadDesktopImageAttachmentPreview(
                attachment = testAttachment(localPath = valid.absolutePath),
                onLoadAttachmentPreview = { error("local file should be tried first") }
            )

            assertNotNull(image)
        } finally {
            valid.delete()
        }
    }

    private fun testAttachment(
        localPath: String? = null,
        remoteUrl: String = "http://old-host.invalid/v1/files/content/file-1"
    ): DesktopAttachment {
        return DesktopAttachment(
            attachmentId = "attachment-1",
            fileId = "file-1",
            fileName = "image.png",
            mimeType = "image/png",
            remoteUrl = remoteUrl,
            localPath = localPath
        )
    }
}
