package com.example.sip0.desktop

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

internal suspend fun loadDesktopImageAttachmentPreview(
    attachment: DesktopAttachment,
    onLoadAttachmentPreview: suspend (DesktopAttachment) -> File
): BufferedImage? {
    return try {
        withContext(Dispatchers.IO) {
            val local = bestDesktopImageSource(
                localPath = attachment.localPath,
                thumbnailUrl = attachment.thumbnailUrl,
                remoteUrl = attachment.remoteUrl
            )
            val localFile = local?.let { File(it) }?.takeIf { it.exists() }
            val sourceFile = localFile ?: onLoadAttachmentPreview(attachment)
            sourceFile.takeIf { it.exists() }?.let { ImageIO.read(it) }
        }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }
}
