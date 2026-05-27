package com.example.sip0.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.sip0.Sip0Application
import com.example.sip0.data.remote.dto.SendFileMessageRequest
import com.example.sip0.data.remote.dto.SendGroupFileMessageRequest
import com.example.sip0.domain.model.AttachmentTransferStatus
import com.example.sip0.domain.model.MessageStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

class UploadAttachmentWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val KEY_OWNER_USER_ID = "owner_user_id"
        const val KEY_RECEIVER_USER_ID = "receiver_user_id"
        const val KEY_CONVERSATION_ID = "conversation_id"
        const val KEY_CONVERSATION_TYPE = "conversation_type"
        const val KEY_GROUP_ID = "group_id"
        const val KEY_LOCAL_MESSAGE_ID = "local_message_id"
        const val KEY_ATTACHMENT_ID = "attachment_id"
        const val KEY_MESSAGE_TYPE = "message_type"
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ownerUserId = inputData.getString(KEY_OWNER_USER_ID).orEmpty()
        val receiverUserId = inputData.getString(KEY_RECEIVER_USER_ID).orEmpty()
        val conversationId = inputData.getString(KEY_CONVERSATION_ID).orEmpty()
        val conversationType = inputData.getString(KEY_CONVERSATION_TYPE).orEmpty().ifBlank { "DIRECT" }
        val groupId = inputData.getString(KEY_GROUP_ID).orEmpty()
        val localMessageId = inputData.getString(KEY_LOCAL_MESSAGE_ID).orEmpty()
        val attachmentId = inputData.getString(KEY_ATTACHMENT_ID).orEmpty()
        val messageType = inputData.getString(KEY_MESSAGE_TYPE).orEmpty()
        if (
            ownerUserId.isBlank() || conversationId.isBlank() ||
                localMessageId.isBlank() || attachmentId.isBlank() ||
                (conversationType == "DIRECT" && receiverUserId.isBlank()) ||
                (conversationType == "GROUP" && groupId.isBlank())
        ) {
            return@withContext Result.failure()
        }

        val container = (applicationContext as Sip0Application).appContainer
        val attachment = container.chatDatabase.attachmentDao().getAttachment(ownerUserId, attachmentId)
            ?: return@withContext Result.failure()
        val localPath = attachment.localPath ?: return@withContext Result.failure()
        val sourceFile = File(localPath)
        if (!sourceFile.exists()) return@withContext Result.failure()

        container.chatDatabase.attachmentDao().updateTransferState(
            ownerUserId = ownerUserId,
            attachmentId = attachmentId,
            status = AttachmentTransferStatus.UPLOADING,
            progress = 10
        )

        runCatching {
            val requestBody = sourceFile.asRequestBody(attachment.mimeType.toMediaTypeOrNull())
            val part = MultipartBody.Part.createFormData(
                "file",
                attachment.fileName,
                requestBody
            )
            val uploaded = container.fileApi.uploadFile(
                filePart = part,
                durationMs = attachment.durationMs?.toString()?.toRequestBody(MultipartBody.FORM),
                width = attachment.width?.toString()?.toRequestBody(MultipartBody.FORM),
                height = attachment.height?.toString()?.toRequestBody(MultipartBody.FORM)
            )
            container.chatDatabase.attachmentDao().updateTransferState(
                ownerUserId = ownerUserId,
                attachmentId = attachmentId,
                status = AttachmentTransferStatus.REMOTE,
                progress = 90,
                remoteUrl = uploaded.url,
                thumbnailUrl = uploaded.thumbnailUrl,
                localPath = sourceFile.absolutePath
            )
            val sent = if (conversationType == "GROUP") {
                container.groupApi.sendFile(
                    groupId = groupId,
                    request = SendGroupFileMessageRequest(
                        clientMessageId = localMessageId,
                        type = messageType,
                        fileId = uploaded.fileId
                    )
                )
            } else {
                container.messageApi.sendFile(
                    SendFileMessageRequest(
                        clientMessageId = localMessageId,
                        conversationId = conversationId,
                        receiverUserId = receiverUserId,
                        type = messageType,
                        fileId = uploaded.fileId
                    )
                )
            }
            container.messageService.upsertRemoteMessage(sent, preferredLocalMessageId = localMessageId)
            container.chatDatabase.attachmentDao().updateTransferState(
                ownerUserId = ownerUserId,
                attachmentId = attachmentId,
                status = AttachmentTransferStatus.REMOTE,
                progress = 100,
                remoteUrl = uploaded.url,
                thumbnailUrl = uploaded.thumbnailUrl,
                localPath = sourceFile.absolutePath
            )
            Result.success()
        }.getOrElse {
            container.chatDatabase.attachmentDao().updateTransferState(
                ownerUserId = ownerUserId,
                attachmentId = attachmentId,
                status = AttachmentTransferStatus.FAILED,
                progress = 0
            )
            container.chatDatabase.messageDao().updateDelivery(
                ownerUserId = ownerUserId,
                localMessageId = localMessageId,
                status = MessageStatus.FAILED
            )
            if (runAttemptCount >= 2) Result.failure() else Result.retry()
        }
    }
}
