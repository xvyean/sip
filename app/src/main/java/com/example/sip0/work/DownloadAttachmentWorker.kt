package com.example.sip0.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.sip0.Sip0Application
import com.example.sip0.domain.model.AttachmentTransferStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class DownloadAttachmentWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val KEY_OWNER_USER_ID = "owner_user_id"
        const val KEY_ATTACHMENT_ID = "attachment_id"
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ownerUserId = inputData.getString(KEY_OWNER_USER_ID).orEmpty()
        val attachmentId = inputData.getString(KEY_ATTACHMENT_ID).orEmpty()
        if (ownerUserId.isBlank() || attachmentId.isBlank()) {
            return@withContext Result.failure()
        }

        val container = (applicationContext as Sip0Application).appContainer
        val dao = container.chatDatabase.attachmentDao()
        val attachment = dao.getAttachment(ownerUserId, attachmentId) ?: return@withContext Result.failure()
        val remoteUrl = attachment.remoteUrl ?: return@withContext Result.failure()

        dao.updateTransferState(
            ownerUserId = ownerUserId,
            attachmentId = attachmentId,
            status = AttachmentTransferStatus.DOWNLOADING,
            progress = 10
        )

        runCatching {
            val body = container.fileApi.downloadByUrl(remoteUrl)
            val targetDir = File(applicationContext.cacheDir, "downloads").apply { mkdirs() }
            val targetFile = buildDownloadTarget(
                directory = targetDir,
                attachmentId = attachmentId,
                originalFileName = attachment.fileName
            )
            body.byteStream().use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            dao.updateTransferState(
                ownerUserId = ownerUserId,
                attachmentId = attachmentId,
                status = AttachmentTransferStatus.REMOTE,
                progress = 100,
                localPath = targetFile.absolutePath
            )
            Result.success()
        }.getOrElse {
            dao.updateTransferState(
                ownerUserId = ownerUserId,
                attachmentId = attachmentId,
                status = AttachmentTransferStatus.FAILED,
                progress = 0
            )
            if (runAttemptCount >= 2) Result.failure() else Result.retry()
        }
    }

    private fun buildDownloadTarget(
        directory: File,
        attachmentId: String,
        originalFileName: String
    ): File {
        val sanitizedName = originalFileName
            .ifBlank { "attachment" }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        val baseName = sanitizedName.substringBeforeLast('.', sanitizedName)
        val extension = sanitizedName.substringAfterLast('.', "")
        var candidate = File(directory, "${attachmentId}_$sanitizedName")
        var index = 1
        while (candidate.exists()) {
            val suffix = if (extension.isBlank()) "" else ".$extension"
            candidate = File(directory, "${attachmentId}_${baseName}_$index$suffix")
            index += 1
        }
        return candidate
    }
}
