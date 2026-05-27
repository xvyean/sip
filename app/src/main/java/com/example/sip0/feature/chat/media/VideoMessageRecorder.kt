package com.example.sip0.feature.chat.media

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

class VideoMessageRecorder(
    private val context: Context
) {
    data class PendingCapture(
        val file: File,
        val contentUri: Uri
    )

    fun createPendingCapture(): PendingCapture {
        val targetDir = File(context.cacheDir, "video_messages").apply { mkdirs() }
        val file = File.createTempFile("video_", ".mp4", targetDir)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return PendingCapture(file = file, contentUri = uri)
    }
}
