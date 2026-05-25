package com.example.sip0.domain.service

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.sip0.work.DownloadAttachmentWorker
import com.example.sip0.work.UploadAttachmentWorker
import java.util.concurrent.TimeUnit

class FileTransferManager(
    private val workManager: WorkManager
) {
    fun enqueueUpload(
        ownerUserId: String,
        receiverUserId: String,
        conversationId: String,
        localMessageId: String,
        attachmentId: String,
        messageType: String,
        conversationType: String = "DIRECT",
        groupId: String? = null
    ) {
        val request = OneTimeWorkRequestBuilder<UploadAttachmentWorker>()
            .setInputData(
                Data.Builder()
                    .putString(UploadAttachmentWorker.KEY_OWNER_USER_ID, ownerUserId)
                    .putString(UploadAttachmentWorker.KEY_RECEIVER_USER_ID, receiverUserId)
                    .putString(UploadAttachmentWorker.KEY_CONVERSATION_ID, conversationId)
                    .putString(UploadAttachmentWorker.KEY_CONVERSATION_TYPE, conversationType)
                    .putString(UploadAttachmentWorker.KEY_GROUP_ID, groupId)
                    .putString(UploadAttachmentWorker.KEY_LOCAL_MESSAGE_ID, localMessageId)
                    .putString(UploadAttachmentWorker.KEY_ATTACHMENT_ID, attachmentId)
                    .putString(UploadAttachmentWorker.KEY_MESSAGE_TYPE, messageType)
                    .build()
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .addTag("upload_$attachmentId")
            .build()
        workManager.enqueue(request)
    }

    fun enqueueDownload(ownerUserId: String, attachmentId: String) {
        val request = OneTimeWorkRequestBuilder<DownloadAttachmentWorker>()
            .setInputData(
                Data.Builder()
                    .putString(DownloadAttachmentWorker.KEY_OWNER_USER_ID, ownerUserId)
                    .putString(DownloadAttachmentWorker.KEY_ATTACHMENT_ID, attachmentId)
                    .build()
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .addTag("download_$attachmentId")
            .build()
        workManager.enqueue(request)
    }
}
