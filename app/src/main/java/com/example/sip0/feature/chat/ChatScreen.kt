package com.example.sip0.feature.chat

import android.Manifest
import android.content.ContentValues
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.sip0.Sip0Application
import com.example.sip0.data.local.entity.AttachmentEntity
import com.example.sip0.data.local.relation.MessageWithAttachment
import com.example.sip0.domain.model.AttachmentDraft
import com.example.sip0.domain.model.MessageDirection
import com.example.sip0.domain.model.MessageType
import com.example.sip0.domain.service.GroupCallUiState
import com.example.sip0.feature.chat.media.AudioMessageRecorder
import com.example.sip0.feature.chat.media.VideoMessageRecorder
import com.example.sip0.feature.chat.media.VoiceMessagePlayer
import com.example.sip0.feature.chat.media.VoiceRecordingDecision
import com.example.sip0.feature.chat.media.VoiceRecordingPolicy
import com.example.sip0.messaging.contract.GroupCallEntryAction
import com.example.sip0.messaging.contract.groupCallEntryAction
import com.example.sip0.messaging.contract.groupCallEntryEnabled
import com.example.sip0.messaging.contract.hasActiveGroupCallForGroup
import com.example.sip0.messaging.contract.isInActiveGroupCallForGroup
import com.example.sip0.ui.AvatarCircle
import com.example.sip0.ui.groupCallEntryActionLabel
import com.example.sip0.ui.groupCallEntrySubtitle
import com.example.sip0.ui.groupCallEntryTitle
import com.example.sip0.ui.messageStatusLabel
import com.example.sip0.ui.shortMessageTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

@Composable
fun ChatScreenRoute(
    viewModel: ChatViewModel,
    ownerUserId: String,
    isCallBusy: Boolean,
    groupCallState: GroupCallUiState,
    onRefreshActiveGroupCall: () -> Unit,
    onStartGroupCall: () -> Unit,
    onJoinGroupCall: () -> Unit,
    onRestoreGroupCall: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val audioRecorder = remember { AudioMessageRecorder(context.cacheDir) }
    val voicePlayer = remember { VoiceMessagePlayer(context) }
    val videoRecorder = remember { VideoMessageRecorder(context) }
    val scope = rememberCoroutineScope()
    var pendingVideoCapture by remember { mutableStateOf<VideoMessageRecorder.PendingCapture?>(null) }
    var previewImageAttachment by remember { mutableStateOf<AttachmentEntity?>(null) }
    var voiceRecordingStartedAt by remember { mutableStateOf<Long?>(null) }
    var voiceRecordingElapsedMs by remember { mutableStateOf(0L) }
    var voiceCancelArmed by remember { mutableStateOf(false) }
    var playingVoiceId by remember { mutableStateOf<String?>(null) }

    fun beginAudioRecording() {
        audioRecorder.start()
        voiceRecordingStartedAt = System.currentTimeMillis()
        voiceRecordingElapsedMs = 0L
        voiceCancelArmed = false
    }

    fun finishAudioRecording(cancel: Boolean = false) {
        if (cancel) {
            audioRecorder.cancel()
            Toast.makeText(context, "已取消发送", Toast.LENGTH_SHORT).show()
        } else {
            finishAudioRecord(audioRecorder, context, viewModel)
        }
        voiceRecordingStartedAt = null
        voiceRecordingElapsedMs = 0L
        voiceCancelArmed = false
    }

    DisposableEffect(Unit) {
        voicePlayer.onPlaybackEnded = { playingVoiceId = null }
        onDispose {
            audioRecorder.cancel()
            voicePlayer.release()
        }
    }

    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            resolveDraft(context, uri)?.let { draft ->
                viewModel.sendAttachment(MessageType.FILE, draft)
            }
        }
    }

    val audioPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(context, "需要麦克风权限才能发送语音消息", Toast.LENGTH_SHORT).show()
        } else {
            beginAudioRecording()
        }
    }

    val captureVideo = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { success ->
        val pending = pendingVideoCapture
        if (success && pending != null) {
            val file = pending.file
            val draft = AttachmentDraft(
                uri = Uri.fromFile(file),
                fileName = file.name,
                mimeType = "video/mp4",
                sizeBytes = file.length()
            )
            viewModel.sendAttachment(MessageType.VIDEO, draft)
        } else {
            pending?.file?.delete()
        }
        pendingVideoCapture = null
    }

    LaunchedEffect(uiState.messages.size) {
        viewModel.markRead()
    }

    LaunchedEffect(uiState.messages) {
        uiState.messages
            .filter { it.message.type == MessageType.AUDIO && it.message.direction == MessageDirection.INCOMING }
            .mapNotNull { it.attachment }
            .filter { it.localPath.isNullOrBlank() }
            .forEach { viewModel.downloadAttachment(ownerUserId, it.attachmentId) }
    }

    LaunchedEffect(voiceRecordingStartedAt) {
        val startedAt = voiceRecordingStartedAt ?: return@LaunchedEffect
        while (audioRecorder.isRecording()) {
            voiceRecordingElapsedMs = System.currentTimeMillis() - startedAt
            if (voiceRecordingElapsedMs >= VoiceRecordingPolicy.MAX_DURATION_MS) {
                finishAudioRecording()
                break
            }
            delay(120)
        }
    }

    val isGroupChat = uiState.conversationType == "GROUP"
    val hasActiveGroupCall = hasActiveGroupCallForGroup(groupCallState.session, uiState.targetId)
    val groupCallInCurrentChat = isInActiveGroupCallForGroup(
        session = groupCallState.session,
        groupId = uiState.targetId,
        inCall = groupCallState.inCall
    )
    val isGroupCallEntryEnabled = groupCallEntryEnabled(
        isDirectCallBusy = isCallBusy,
        groupCallInCall = groupCallState.inCall,
        groupCallInCurrentChat = groupCallInCurrentChat
    )
    val groupCallEntryClick = when (
        groupCallEntryAction(
            hasActiveGroupCall = hasActiveGroupCall,
            groupCallInCall = groupCallState.inCall
        )
    ) {
        GroupCallEntryAction.START -> onStartGroupCall
        GroupCallEntryAction.JOIN -> onJoinGroupCall
        GroupCallEntryAction.RESTORE -> onRestoreGroupCall
    }

    LaunchedEffect(isGroupChat, uiState.targetId) {
        if (isGroupChat && uiState.targetId.isNotBlank()) {
            onRefreshActiveGroupCall()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ChatHeader(
            title = uiState.title,
            isGroupChat = isGroupChat,
            isCallBusy = isCallBusy,
            hasActiveGroupCall = hasActiveGroupCall,
            groupCallEntryEnabled = isGroupCallEntryEnabled,
            groupCallActionLabel = if (hasActiveGroupCall) {
                groupCallEntryActionLabel(groupCallState.productState)
            } else {
                "视频"
            },
            onBack = onBack,
            onGroupCallClick = groupCallEntryClick
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isGroupChat && hasActiveGroupCall) {
                item(key = "active-group-call-card") {
                    GroupCallMessageCard(
                        groupCallState = groupCallState,
                        enabled = isGroupCallEntryEnabled,
                        onJoinGroupCall = groupCallEntryClick
                    )
                }
            }
            if (uiState.messages.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 72.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "还没有消息",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
            items(
                items = uiState.messages,
                key = { it.message.localMessageId }
            ) { item ->
                MessageBubble(
                    item = item,
                    isOutgoing = item.message.direction == MessageDirection.OUTGOING,
                    showSender = isGroupChat,
                    onImageAttachmentClick = { previewImageAttachment = it },
                    playingVoiceId = playingVoiceId,
                    onVoiceClick = { message, attachment ->
                        val local = attachment.localPath?.let(::File)?.takeIf { it.exists() }
                        if (local == null) {
                            viewModel.downloadAttachment(ownerUserId, attachment.attachmentId)
                        } else {
                            voicePlayer.toggle(message.localMessageId, local) {
                                playingVoiceId = message.localMessageId
                                markVoiceListened(context, ownerUserId, message.localMessageId)
                            }
                            playingVoiceId = voicePlayer.playingId()
                        }
                    },
                    onAttachmentAction = { attachment ->
                        if (!attachment.localPath.isNullOrBlank()) {
                            openAttachment(
                                context = context,
                                localPath = attachment.localPath,
                                mimeType = attachment.mimeType
                            )
                        } else {
                            viewModel.downloadAttachment(ownerUserId, attachment.attachmentId)
                        }
                    }
                )
            }
        }

        ComposerBar(
            draftText = uiState.draftText,
            isSending = uiState.isSending,
            audioRecording = audioRecorder.isRecording(),
            recordingElapsedMs = voiceRecordingElapsedMs,
            recordingCancelArmed = voiceCancelArmed,
            mediaEnabled = true,
            onDraftChanged = viewModel::onDraftChanged,
            onSendText = viewModel::sendText,
            onPickFile = { documentPicker.launch(arrayOf("*/*")) },
            onToggleAudio = {
                if (isCallBusy) {
                    Toast.makeText(context, "通话中暂不可发送语音消息", Toast.LENGTH_SHORT).show()
                } else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    beginAudioRecording()
                } else {
                    audioPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
            onAudioCancelHover = { voiceCancelArmed = it },
            onFinishAudio = { finishAudioRecording(cancel = voiceCancelArmed) },
            onCaptureVideo = {
                if (isCallBusy) {
                    Toast.makeText(context, "通话中暂不可发送视频消息", Toast.LENGTH_SHORT).show()
                } else {
                    val pending = videoRecorder.createPendingCapture()
                    pendingVideoCapture = pending
                    captureVideo.launch(pending.contentUri)
                }
            }
        )

        uiState.errorMessage?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }

    previewImageAttachment?.let { attachment ->
        ImagePreviewDialog(
            attachment = attachment,
            onDismiss = { previewImageAttachment = null },
            onSave = {
                scope.launch {
                    val saved = saveImageAttachmentToGallery(context, attachment)
                    Toast.makeText(
                        context,
                        if (saved) "图片已保存到相册" else "图片保存失败",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        )
    }
}

@Composable
private fun GroupCallMessageCard(
    groupCallState: GroupCallUiState,
    enabled: Boolean,
    onJoinGroupCall: () -> Unit
) {
    val session = groupCallState.session ?: return
    val memberStates = session.participants.map { it.state }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Videocam,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = groupCallEntryTitle(groupCallState.productState),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = groupCallEntrySubtitle(memberStates),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                )
            }
            Button(
                onClick = onJoinGroupCall,
                enabled = enabled,
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(groupCallEntryActionLabel(groupCallState.productState))
            }
        }
    }
}

@Composable
private fun ChatHeader(
    title: String,
    isGroupChat: Boolean,
    isCallBusy: Boolean,
    hasActiveGroupCall: Boolean,
    groupCallEntryEnabled: Boolean,
    groupCallActionLabel: String,
    onBack: () -> Unit,
    onGroupCallClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "返回")
            }
            AvatarCircle(name = title, modifier = Modifier.size(42.dp))
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isGroupChat) "群聊" else if (isCallBusy) "通话中" else "在线",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isGroupChat) {
                Button(
                    onClick = onGroupCallClick,
                    enabled = groupCallEntryEnabled,
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (hasActiveGroupCall) groupCallActionLabel else "视频")
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(
    item: MessageWithAttachment,
    isOutgoing: Boolean,
    showSender: Boolean,
    onImageAttachmentClick: (AttachmentEntity) -> Unit,
    playingVoiceId: String?,
    onVoiceClick: (com.example.sip0.data.local.entity.MessageEntity, AttachmentEntity) -> Unit,
    onAttachmentAction: (AttachmentEntity) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isOutgoing) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        if (!isOutgoing) {
            AvatarCircle(name = item.message.senderUserId, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(8.dp))
        }

        Column(horizontalAlignment = if (isOutgoing) Alignment.End else Alignment.Start) {
            if (showSender && !isOutgoing) {
                Text(
                    text = item.message.senderUserId,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)
                )
            }

            val bubbleShape = if (isOutgoing) {
                RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 5.dp)
            } else {
                RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 5.dp, bottomEnd = 18.dp)
            }
            val bubbleColor = if (isOutgoing) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surface
            }
            val textColor = if (isOutgoing) {
                Color.White
            } else {
                MaterialTheme.colorScheme.onSurface
            }

            Box(
                modifier = Modifier
                    .widthIn(max = 310.dp)
                    .clip(bubbleShape)
                    .background(bubbleColor)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                when (item.message.type) {
                    MessageType.TEXT -> Text(
                        text = item.message.textBody.orEmpty(),
                        color = textColor,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    else -> AttachmentPreview(
                        type = item.message.type,
                        attachment = item.attachment,
                        isOutgoing = isOutgoing,
                        messageLocalId = item.message.localMessageId,
                        isIncoming = item.message.direction == MessageDirection.INCOMING,
                        isVoicePlaying = playingVoiceId == item.message.localMessageId,
                        isVoiceListened = isVoiceListened(LocalContext.current, item.message.ownerUserId, item.message.localMessageId),
                        onImageAttachmentClick = onImageAttachmentClick,
                        onVoiceClick = { attachment -> onVoiceClick(item.message, attachment) },
                        onAttachmentAction = onAttachmentAction
                    )
                }
            }

            Row(
                modifier = Modifier.padding(top = 3.dp, start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = shortMessageTime(item.message.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                )
                if (isOutgoing) {
                    Text(
                        text = messageStatusLabel(item.message.status),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.82f)
                    )
                }
            }
        }

        if (isOutgoing) {
            Spacer(Modifier.width(8.dp))
            AvatarCircle(name = "我", modifier = Modifier.size(32.dp))
        }
    }
}

@Composable
private fun AttachmentPreview(
    type: MessageType,
    attachment: AttachmentEntity?,
    isOutgoing: Boolean,
    messageLocalId: String,
    isIncoming: Boolean,
    isVoicePlaying: Boolean,
    isVoiceListened: Boolean,
    onImageAttachmentClick: (AttachmentEntity) -> Unit,
    onVoiceClick: (AttachmentEntity) -> Unit,
    onAttachmentAction: (AttachmentEntity) -> Unit
) {
    if (attachment != null && isImageMimeType(attachment.mimeType)) {
        ImageAttachmentBubble(
            attachment = attachment,
            isOutgoing = isOutgoing,
            onClick = { onImageAttachmentClick(attachment) }
        )
        return
    }
    if (type == MessageType.AUDIO) {
        VoiceAttachmentBubble(
            attachment = attachment,
            isOutgoing = isOutgoing,
            isIncoming = isIncoming,
            isPlaying = isVoicePlaying,
            isListened = isVoiceListened,
            onClick = { attachment?.let(onVoiceClick) }
        )
        return
    }

    val textColor = if (isOutgoing) Color.White else MaterialTheme.colorScheme.onSurface
    val mutedColor = if (isOutgoing) Color.White.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .background(
                    if (isOutgoing) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.primaryContainer,
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = when (type) {
                    MessageType.AUDIO -> Icons.Default.Audiotrack
                    MessageType.VIDEO -> Icons.Default.Movie
                    MessageType.FILE -> Icons.Default.InsertDriveFile
                    MessageType.TEXT -> Icons.Default.AttachFile
                },
                contentDescription = null,
                tint = if (isOutgoing) Color.White else MaterialTheme.colorScheme.primary
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = attachment?.fileName ?: type.name,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = attachment?.let { formatFileSize(it.sizeBytes) } ?: "等待附件信息",
                style = MaterialTheme.typography.labelSmall,
                color = mutedColor
            )
        }

        attachment?.let {
            Button(
                onClick = { onAttachmentAction(it) },
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isOutgoing) Color.White.copy(alpha = 0.18f)
                    else MaterialTheme.colorScheme.primaryContainer,
                    contentColor = if (isOutgoing) Color.White else MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (it.localPath.isNullOrBlank()) "下载" else "打开")
            }
        }
    }
}

@Composable
private fun ImageAttachmentBubble(
    attachment: AttachmentEntity,
    isOutgoing: Boolean,
    onClick: () -> Unit
) {
    val imageModel = rememberImageAttachmentModel(attachment)
    Box(
        modifier = Modifier
            .widthIn(max = 230.dp)
            .heightIn(min = 120.dp, max = 260.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isOutgoing) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (imageModel != null) {
            AsyncImage(
                model = imageModel,
                contentDescription = attachment.fileName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 260.dp)
            )
        } else {
            Text(
                text = "图片加载中",
                color = if (isOutgoing) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(24.dp)
            )
        }
    }
}

@Composable
private fun VoiceAttachmentBubble(
    attachment: AttachmentEntity?,
    isOutgoing: Boolean,
    isIncoming: Boolean,
    isPlaying: Boolean,
    isListened: Boolean,
    onClick: () -> Unit
) {
    val textColor = if (isOutgoing) Color.White else MaterialTheme.colorScheme.onSurface
    val mutedColor = if (isOutgoing) Color.White.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant
    val durationMs = attachment?.durationMs ?: VoiceRecordingPolicy.MIN_DURATION_MS
    val seconds = ((durationMs + 999L) / 1_000L).coerceIn(1L, 120L)
    val bubbleWidth = (86 + seconds.coerceAtMost(45) * 3).toInt().dp
    Row(
        modifier = Modifier
            .widthIn(min = bubbleWidth, max = 230.dp)
            .clickable(enabled = attachment != null, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(
                    if (isOutgoing) Color.White.copy(alpha = 0.18f) else MaterialTheme.colorScheme.primaryContainer,
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = null,
                tint = if (isOutgoing) Color.White else MaterialTheme.colorScheme.primary
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = VoiceRecordingPolicy.formatDuration(attachment?.durationMs),
                color = textColor,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
            )
            Text(
                text = when {
                    attachment == null -> "等待语音"
                    attachment.localPath.isNullOrBlank() -> "缓存中"
                    isPlaying -> "播放中"
                    else -> "语音"
                },
                color = mutedColor,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
        if (isIncoming && !isListened) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(MaterialTheme.colorScheme.error, CircleShape)
            )
        }
    }
}

@Composable
private fun ImagePreviewDialog(
    attachment: AttachmentEntity,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    val imageModel = rememberImageAttachmentModel(attachment, preferOriginal = true)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (imageModel != null) {
                AsyncImage(
                    model = imageModel,
                    contentDescription = attachment.fileName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = "图片加载中",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(18.dp)
            ) {
                Icon(Icons.Default.Close, contentDescription = "关闭", tint = Color.White)
            }
            Button(
                onClick = onSave,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(24.dp)
            ) {
                Icon(Icons.Default.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("保存到本地")
            }
        }
    }
}

@Composable
private fun rememberImageAttachmentModel(
    attachment: AttachmentEntity,
    preferOriginal: Boolean = false
): Any? {
    val context = LocalContext.current
    var model by remember(
        attachment.attachmentId,
        attachment.localPath,
        attachment.thumbnailUrl,
        attachment.remoteUrl,
        preferOriginal
    ) {
        mutableStateOf<Any?>(localImageFile(attachment.localPath))
    }
    LaunchedEffect(
        attachment.attachmentId,
        attachment.localPath,
        attachment.thumbnailUrl,
        attachment.remoteUrl,
        preferOriginal
    ) {
        val local = localImageFile(attachment.localPath)
        if (local != null) {
            model = local
            return@LaunchedEffect
        }
        val remoteSource = if (preferOriginal) {
            attachment.remoteUrl?.takeIf { it.isNotBlank() }
                ?: attachment.thumbnailUrl?.takeIf { it.isNotBlank() }
        } else {
            bestImageSource(null, attachment.thumbnailUrl, attachment.remoteUrl)
        }
        model = null
        if (remoteSource != null) {
            model = runCatching { downloadAttachmentBytes(context, remoteSource) }
                .getOrElse { remoteSource }
        }
    }
    return model
}

@Composable
private fun ComposerBar(
    draftText: String,
    isSending: Boolean,
    audioRecording: Boolean,
    recordingElapsedMs: Long,
    recordingCancelArmed: Boolean,
    mediaEnabled: Boolean,
    onDraftChanged: (String) -> Unit,
    onSendText: () -> Unit,
    onPickFile: () -> Unit,
    onToggleAudio: () -> Unit,
    onAudioCancelHover: (Boolean) -> Unit,
    onFinishAudio: () -> Unit,
    onCaptureVideo: () -> Unit
) {
    val cancelDistancePx = with(LocalDensity.current) { 72.dp.toPx() }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MediaIconButton(
                icon = Icons.Default.AttachFile,
                description = "发送文件",
                enabled = mediaEnabled,
                onClick = onPickFile
            )
            MediaIconButton(
                icon = if (audioRecording) Icons.Default.MicOff else Icons.Default.Mic,
                description = if (audioRecording) "停止录音" else "语音消息",
                enabled = mediaEnabled,
                active = audioRecording,
                modifier = Modifier.pointerInput(mediaEnabled) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!mediaEnabled) return@awaitEachGesture
                        onToggleAudio()
                        var cancelArmed = false
                        var pressed = true
                        do {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change != null) {
                                val nextCancel = change.position.y < down.position.y - cancelDistancePx
                                if (nextCancel != cancelArmed) {
                                    cancelArmed = nextCancel
                                    onAudioCancelHover(cancelArmed)
                                }
                                pressed = change.pressed
                            } else {
                                pressed = false
                            }
                        } while (pressed)
                        onFinishAudio()
                    }
                },
                onClick = {}
            )
            MediaIconButton(
                icon = Icons.Default.Videocam,
                description = "视频消息",
                enabled = mediaEnabled,
                onClick = onCaptureVideo
            )

            if (audioRecording) {
                Text(
                    text = if (recordingCancelArmed) {
                        "松开取消"
                    } else {
                        "松开发送 ${VoiceRecordingPolicy.formatDuration(recordingElapsedMs)}"
                    },
                    color = if (recordingCancelArmed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            OutlinedTextField(
                value = draftText,
                onValueChange = onDraftChanged,
                placeholder = { Text("输入消息...") },
                shape = RoundedCornerShape(24.dp),
                maxLines = 4,
                modifier = Modifier.weight(1f)
            )

            Button(
                onClick = onSendText,
                enabled = !isSending && draftText.isNotBlank(),
                shape = CircleShape,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.size(46.dp)
            ) {
                Icon(Icons.Default.Send, contentDescription = "发送")
            }
        }
    }
}

@Composable
private fun MediaIconButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    active: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = if (active) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (active) MaterialTheme.colorScheme.secondary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
        ),
        modifier = modifier.size(42.dp)
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(20.dp))
    }
}

private fun formatFileSize(sizeBytes: Long): String {
    if (sizeBytes <= 0L) return "未知大小"
    val units = listOf("B", "KB", "MB", "GB")
    var size = sizeBytes.toDouble()
    var index = 0
    while (size >= 1024 && index < units.lastIndex) {
        size /= 1024
        index++
    }
    return if (index == 0) "${sizeBytes}B" else "%.1f%s".format(size, units[index])
}

private fun resolveDraft(context: Context, uri: Uri): AttachmentDraft? {
    val resolver = context.contentResolver
    val mimeType = resolver.getType(uri) ?: "application/octet-stream"
    var fileName = "attachment"
    var sizeBytes = 0L
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
        ?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0) fileName = cursor.getString(nameIndex) ?: fileName
                if (sizeIndex >= 0) sizeBytes = cursor.getLong(sizeIndex)
            }
        }
    return AttachmentDraft(uri = uri, fileName = fileName, mimeType = mimeType, sizeBytes = sizeBytes)
}

private fun finishAudioRecord(
    recorder: AudioMessageRecorder,
    context: Context,
    viewModel: ChatViewModel
) {
    if (recorder.isRecording()) {
        val result = recorder.stop() ?: return
        if (VoiceRecordingPolicy.decide(result.durationMs) == VoiceRecordingDecision.DiscardTooShort) {
            result.file.delete()
            Toast.makeText(context, "说话时间太短", Toast.LENGTH_SHORT).show()
            return
        }
        val file = result.file
        viewModel.sendAttachment(
            MessageType.AUDIO,
            AttachmentDraft(
                uri = Uri.fromFile(file),
                fileName = file.name,
                mimeType = "audio/mp4",
                sizeBytes = file.length(),
                durationMs = result.durationMs
            )
        )
    } else {
        return
        Toast.makeText(context, "正在录制语音消息...", Toast.LENGTH_SHORT).show()
    }
}

private fun voicePrefs(context: Context) =
    context.getSharedPreferences("voice_playback_states", Context.MODE_PRIVATE)

private fun markVoiceListened(context: Context, ownerUserId: String, localMessageId: String) {
    voicePrefs(context).edit().putBoolean("$ownerUserId:$localMessageId", true).apply()
}

private fun isVoiceListened(context: Context, ownerUserId: String, localMessageId: String): Boolean {
    return voicePrefs(context).getBoolean("$ownerUserId:$localMessageId", false)
}

private fun openAttachment(
    context: Context,
    localPath: String,
    mimeType: String
) {
    val file = File(localPath)
    if (!file.exists()) return
    val uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mimeType.ifBlank { "*/*" })
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "没有可打开该文件的应用", Toast.LENGTH_SHORT).show()
    }
}
private fun localImageFile(localPath: String?): File? {
    if (localPath.isNullOrBlank()) return null
    return File(localPath).takeIf { it.exists() }
}

private suspend fun downloadAttachmentBytes(context: Context, remoteUrl: String): ByteArray {
    return withContext(Dispatchers.IO) {
        val container = (context.applicationContext as Sip0Application).appContainer
        container.fileApi.downloadByUrl(remoteUrl).bytes()
    }
}

private suspend fun saveImageAttachmentToGallery(
    context: Context,
    attachment: AttachmentEntity
): Boolean {
    return withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val safeName = attachment.fileName
                .ifBlank { "image_${System.currentTimeMillis()}.jpg" }
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, safeName)
                put(MediaStore.Images.Media.MIME_TYPE, attachment.mimeType.ifBlank { "image/jpeg" })
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SIP0")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Unable to create image destination")
            try {
                resolver.openOutputStream(uri)?.use { output ->
                    val local = localImageFile(attachment.localPath)
                    if (local != null) {
                        FileInputStream(local).use { input -> input.copyTo(output) }
                    } else {
                        val remoteUrl = attachment.remoteUrl?.takeIf { it.isNotBlank() }
                            ?: attachment.thumbnailUrl?.takeIf { it.isNotBlank() }
                            ?: error("Image has no downloadable source")
                        output.write(downloadAttachmentBytes(context, remoteUrl))
                    }
                } ?: error("Unable to open image destination")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                true
            } catch (error: Throwable) {
                resolver.delete(uri, null, null)
                throw error
            }
        }.getOrDefault(false)
    }
}
