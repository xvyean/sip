package com.example.sip0.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.Card
import androidx.compose.material.Checkbox
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Shapes
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.Typography
import androidx.compose.material.lightColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.awt.SwingPanel
import com.example.sip0.messaging.contract.GroupCallEntryAction
import com.example.sip0.messaging.contract.GroupCallInviteCandidate
import com.example.sip0.messaging.contract.groupCallAdditionalInviteCandidates
import com.example.sip0.messaging.contract.groupCallEntryAction
import com.example.sip0.messaging.contract.groupCallEntryEnabled
import com.example.sip0.messaging.contract.groupCallInviteCandidates
import com.example.sip0.messaging.contract.hasActiveGroupCallForGroup
import com.example.sip0.messaging.contract.isInActiveGroupCallForGroup
import com.example.sip0.messaging.contract.selectedGroupCallInviteUserIds
import com.example.sip0.messaging.contract.setAllGroupCallInviteCandidatesSelected
import com.example.sip0.messaging.contract.toggleGroupCallInviteCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.StateFlow
import org.bytedeco.javacv.FFmpegLogCallback
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.swing.ImageIcon
import javax.swing.JLabel
import javax.swing.SwingConstants

internal enum class DesktopTab(val title: String) {
    CHATS("会话"),
    FRIENDS("好友"),
    CALL("通话"),
    MONITOR("\u76d1\u63a7")
}

internal fun nextDesktopTabForGroupCallState(
    currentTab: DesktopTab,
    inviteVisible: Boolean,
    inCall: Boolean,
    isMinimized: Boolean = false,
    wasInCall: Boolean = false,
    returnTab: DesktopTab = DesktopTab.CHATS,
    directCallActive: Boolean = false
): DesktopTab {
    return when {
        directCallActive && currentTab == DesktopTab.CALL -> DesktopTab.CALL
        inCall && !isMinimized -> DesktopTab.CALL
        inCall && isMinimized && currentTab == DesktopTab.CALL -> returnTab
        wasInCall && !inCall && currentTab == DesktopTab.CALL -> returnTab
        else -> currentTab
    }
}

internal fun desktopGroupCallReturnTab(currentTab: DesktopTab): DesktopTab {
    return if (currentTab == DesktopTab.CALL) DesktopTab.CHATS else currentTab
}

internal fun shouldShowGroupCallInvitePrompt(
    inviteVisible: Boolean,
    currentTab: DesktopTab
): Boolean {
    return inviteVisible && currentTab != DesktopTab.CALL
}

internal fun shouldShowGroupCallMiniPrompt(
    inCall: Boolean,
    isMinimized: Boolean,
    currentTab: DesktopTab
): Boolean {
    return inCall && isMinimized && currentTab != DesktopTab.CALL
}

internal fun isDesktopDirectCallBusy(callState: DesktopCallState): Boolean {
    return callState.incomingCallId != null || callState.isInCall
}

internal fun desktopGroupCallEntryEnabled(
    callState: DesktopCallState,
    groupCallInCall: Boolean,
    groupCallInCurrentChat: Boolean
): Boolean {
    return groupCallEntryEnabled(
        isDirectCallBusy = isDesktopDirectCallBusy(callState),
        groupCallInCall = groupCallInCall,
        groupCallInCurrentChat = groupCallInCurrentChat
    )
}

/**
 * Centralised desktop design tokens. The palette intentionally keeps the existing
 * ink-green / warm-orange / cream identity; this just gives it consistent shapes,
 * elevation and surface colours so the whole client feels like one design language.
 */
internal object DesktopPalette {
    val Primary = Color(0xFF19423A)
    val PrimaryDark = Color(0xFF0F2F29)
    val PrimarySoft = Color(0xFF2E6B5E)
    val Accent = Color(0xFFC86B24)
    val AccentSoft = Color(0xFF9E6B2E)

    val Canvas = Color(0xFFF1ECE3)          // app background
    val Surface = Color(0xFFFFFBF4)         // raised cards / panels
    val SurfaceMuted = Color(0xFFF6F2EA)    // insets, list backgrounds
    val SurfaceSelected = Color(0xFFE6EFEA) // selected list row

    val RailBackground = Color(0xFF15201D)
    val RailSelected = Color(0xFF26352F)
    val RailIcon = Color(0xFF8E9C97)
    val RailIconSelected = Color(0xFF9ED8C8)

    val TextPrimary = Color(0xFF17241F)
    val TextSecondary = Color(0xFF5C6B65)
    val TextMuted = Color(0xFF8A958F)
    val Divider = Color(0xFFE2DCD0)
    val Danger = Color(0xFFB3261E)

    // Modern gradient accents tuned to the green / teal / orange brand palette.
    val HeroGradient = listOf(Color(0xFF1F5346), Color(0xFF2C7A68), Color(0xFF2F6F83))
    val OrangeGradient = listOf(Color(0xFFD3781F), Color(0xFFB85C1B))
    val CanvasGradient = listOf(Color(0xFFF5F1E9), Color(0xFFE7F0EB))
}

private val DesktopShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp)
)

private val DesktopTypography = Typography().run {
    copy(
        h4 = h4.copy(fontWeight = FontWeight.Bold),
        h5 = h5.copy(fontWeight = FontWeight.Bold),
        h6 = h6.copy(fontWeight = FontWeight.SemiBold),
        subtitle1 = subtitle1.copy(fontWeight = FontWeight.SemiBold),
        button = button.copy(fontWeight = FontWeight.SemiBold)
    )
}

fun main() = application {
    runCatching { FFmpegLogCallback.set() }
    val appDir = desktopAppDir()
    val container = remember { DesktopContainer(appDir) }
    val recorder = remember { DesktopAudioMessageRecorder(appDir.resolve("cache").toFile()) }

    Window(
        onCloseRequest = ::exitApplication,
        title = "sip0 Desktop"
    ) {
        MaterialTheme(
            colors = lightColors(
                primary = Color(0xFF19423A),
                primaryVariant = Color(0xFF0F2F29),
                secondary = Color(0xFFC86B24),
                secondaryVariant = Color(0xFF9E6B2E),
                background = Color(0xFFF4F0E8),
                surface = Color(0xFFFFFBF4),
                onPrimary = Color.White,
                onSecondary = Color.White,
                onBackground = Color(0xFF1A201E),
                onSurface = Color(0xFF1A201E),
                error = Color(0xFFB3261E)
            ),
            shapes = DesktopShapes,
            typography = DesktopTypography
        ) {
            DesktopRoot(container, recorder)
        }
    }
}

@Composable
private fun DesktopRoot(
    container: DesktopContainer,
    recorder: DesktopAudioMessageRecorder
) {
    val scope = rememberCoroutineScope()
    val voicePlayer = remember { DesktopVoicePlayer() }
    val callState by container.callController.state.collectAsState()
    val messagingStatus by container.messagingService.status.collectAsState()
    val friends by container.messagingService.friends.collectAsState()
    val requests by container.messagingService.requests.collectAsState()
    val conversations by container.messagingService.conversations.collectAsState()
    val messages by container.messagingService.messages.collectAsState()
    val monitorSnapshot by container.messageMonitor.snapshot.collectAsState()
    val groupCallState by container.groupCallController.state.collectAsState()

    var selectedTab by remember { mutableStateOf(DesktopTab.CHATS) }
    var selectedConversation by remember { mutableStateOf<DesktopConversation?>(null) }
    var draftText by remember { mutableStateOf("") }
    var voiceRecordingStartedAt by remember { mutableStateOf<Long?>(null) }
    var voiceRecordingElapsedMs by remember { mutableStateOf(0L) }
    var voiceCancelArmed by remember { mutableStateOf(false) }
    var playingVoiceId by remember { mutableStateOf<String?>(null) }
    var addFriendId by remember { mutableStateOf("") }
    var addFriendMessage by remember { mutableStateOf("") }
    var groupCallReturnTab by remember { mutableStateOf(DesktopTab.CHATS) }
    var previousGroupCallInCall by remember { mutableStateOf(false) }
    var pendingGroupCallInviteSelection by remember {
        mutableStateOf<DesktopPendingGroupCallInviteSelection?>(null)
    }
    var pendingCreateGroup by remember { mutableStateOf<DesktopCreateGroupSelection?>(null) }

    LaunchedEffect(selectedConversation?.conversationId) {
        selectedConversation?.conversationId?.let { conversationId ->
            container.messagingService.selectConversation(conversationId)
        }
    }

    LaunchedEffect(voiceRecordingStartedAt) {
        val startedAt = voiceRecordingStartedAt ?: return@LaunchedEffect
        while (recorder.isRecording()) {
            voiceRecordingElapsedMs = System.currentTimeMillis() - startedAt
            if (voiceRecordingElapsedMs >= DESKTOP_VOICE_MAX_DURATION_MS) {
                val conversation = selectedConversation
                val result = recorder.stop()
                voiceRecordingStartedAt = null
                voiceRecordingElapsedMs = 0L
                voiceCancelArmed = false
                if (conversation != null && result != null) {
                    sendDesktopVoice(container, scope, conversation, result)
                }
                break
            }
            delay(120)
        }
    }

    LaunchedEffect(callState.callState, callState.incomingCallId) {
        if (callState.incomingCallId != null || callState.isInCall) {
            selectedTab = DesktopTab.CALL
        }
    }

    LaunchedEffect(groupCallState.inviteVisible, groupCallState.inCall, groupCallState.isMinimized) {
        if (!previousGroupCallInCall && groupCallState.inCall && !groupCallState.isMinimized) {
            groupCallReturnTab = desktopGroupCallReturnTab(selectedTab)
        }
        selectedTab = nextDesktopTabForGroupCallState(
            currentTab = selectedTab,
            inviteVisible = groupCallState.inviteVisible,
            inCall = groupCallState.inCall,
            isMinimized = groupCallState.isMinimized,
            wasInCall = previousGroupCallInCall,
            returnTab = groupCallReturnTab,
            directCallActive = isDesktopDirectCallBusy(callState)
        )
        previousGroupCallInCall = groupCallState.inCall
    }

    if (!callState.loggedIn) {
        LoginScreen(
            state = callState,
            messagingStatus = messagingStatus,
            onUsernameChanged = container.callController::onUsernameChanged,
            onPasswordChanged = container.callController::onPasswordChanged,
            onServerIpChanged = container.callController::onServerIpChanged,
            onLogin = {
                scope.launch {
                    container.callController.establishSipSession(
                        username = callState.username,
                        password = callState.password,
                        serverIp = callState.serverIp
                    ).onSuccess {
                        runCatching {
                            container.messagingService.establishSession(
                                sipUserId = callState.username,
                                password = callState.password,
                                serverHost = callState.serverIp
                            )
                        }
                    }
                }
            }
        )
        return
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(DesktopPalette.Canvas)
    ) {
        DesktopNavRail(
            username = callState.username.ifBlank { "User" },
            selectedTab = selectedTab,
            onTabSelected = { selectedTab = it },
            onRefresh = { scope.launch { container.messagingService.refreshAll() } },
            onLogout = {
                scope.launch {
                    container.messagingService.logout()
                    container.callController.logout()
                }
            }
        )
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(1.dp)
                .background(Color(0x14000000))
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(DesktopPalette.Canvas)
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            DesktopStatusHeader(
                selectedTab = selectedTab,
                sipStatus = desktopCallStatusLabel(callState.status),
                messagingStatus = messagingStatus
            )
            if (shouldShowGroupCallInvitePrompt(groupCallState.inviteVisible, selectedTab)) {
                Spacer(modifier = Modifier.height(12.dp))
                DesktopGroupCallInvitePrompt(
                    state = groupCallState,
                    onJoin = {
                        groupCallReturnTab = desktopGroupCallReturnTab(selectedTab)
                        container.groupCallController.joinCurrentCall()
                    },
                    onReject = container.groupCallController::rejectCurrentCall,
                    onIgnore = container.groupCallController::ignoreInvite
                )
            }
            if (shouldShowGroupCallMiniPrompt(groupCallState.inCall, groupCallState.isMinimized, selectedTab)) {
                Spacer(modifier = Modifier.height(12.dp))
                DesktopGroupCallMiniPrompt(
                    state = groupCallState,
                    onRestore = {
                        groupCallReturnTab = desktopGroupCallReturnTab(selectedTab)
                        container.groupCallController.restoreCall()
                        selectedTab = DesktopTab.CALL
                    },
                    onLeave = container.groupCallController::leaveCurrentCall
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (selectedTab) {
            DesktopTab.CHATS -> ChatsScreen(
                conversations = conversations,
                selectedConversation = selectedConversation,
                messages = messages,
                draftText = draftText,
                currentUserId = callState.username,
                groupCallState = groupCallState,
                callState = callState,
                onConversationSelected = {
                    selectedConversation = it
                    if (it.conversationId.startsWith("group:")) {
                        container.groupCallController.refreshActiveCall(it.conversationId.removePrefix("group:"))
                    }
                },
                onDraftChanged = { draftText = it },
                onSendText = {
                    val conversation = selectedConversation ?: return@ChatsScreen
                    scope.launch {
                        if (conversation.conversationId.startsWith("group:")) {
                            container.messagingService.sendGroupText(
                                groupId = conversation.conversationId.removePrefix("group:"),
                                conversationId = conversation.conversationId,
                                text = draftText
                            )
                        } else {
                            container.messagingService.sendText(conversation.peerUserId, draftText)
                        }
                        draftText = ""
                    }
                },
                onSendFile = { type ->
                    val conversation = selectedConversation ?: return@ChatsScreen
                    val selected = pickFile() ?: return@ChatsScreen
                    scope.launch {
                        if (conversation.conversationId.startsWith("group:")) {
                            container.messagingService.sendGroupAttachment(
                                groupId = conversation.conversationId.removePrefix("group:"),
                                conversationId = conversation.conversationId,
                                type = type,
                                file = selected,
                                mimeType = detectMime(selected)
                            )
                        } else {
                            container.messagingService.sendAttachment(
                                peerUserId = conversation.peerUserId,
                                type = type,
                                file = selected,
                                mimeType = detectMime(selected)
                            )
                        }
                    }
                },
                onStartAudioRecord = {
                    if (!recorder.isRecording()) {
                        recorder.start()
                        voiceRecordingStartedAt = System.currentTimeMillis()
                        voiceRecordingElapsedMs = 0L
                        voiceCancelArmed = false
                    }
                },
                onAudioCancelHover = { voiceCancelArmed = it },
                onFinishAudioRecord = {
                    val conversation = selectedConversation ?: return@ChatsScreen
                    if (!recorder.isRecording()) return@ChatsScreen
                    if (voiceCancelArmed) {
                        recorder.cancel()
                    } else {
                        val result = recorder.stop() ?: return@ChatsScreen
                        if (result.durationMs >= DESKTOP_VOICE_MIN_DURATION_MS) {
                            sendDesktopVoice(container, scope, conversation, result)
                        } else {
                            result.file.delete()
                        }
                    }
                    voiceRecordingStartedAt = null
                    voiceRecordingElapsedMs = 0L
                    voiceCancelArmed = false
                },
                audioRecording = recorder.isRecording(),
                recordingElapsedMs = voiceRecordingElapsedMs,
                recordingCancelArmed = voiceCancelArmed,
                playingVoiceId = playingVoiceId,
                onPlayVoice = { message, attachment ->
                    scope.launch {
                        val file = withContext(Dispatchers.IO) {
                            if (!attachment.localPath.isNullOrBlank()) {
                                File(attachment.localPath)
                            } else {
                                container.messagingService.downloadAttachment(attachment)
                            }
                        }
                        voicePlayer.toggle(
                            message.serverMessageId,
                            file,
                            onStarted = {
                                playingVoiceId = message.serverMessageId
                                container.messagingService.markVoiceListened(message.serverMessageId)
                            },
                            onEnded = { playingVoiceId = null }
                        )
                        playingVoiceId = voicePlayer.playingId()
                    }
                },
                onOpenAttachment = { attachment ->
                    scope.launch {
                        runCatching { container.messagingService.openAttachment(attachment) }
                    }
                },
                onLoadAttachmentPreview = { attachment ->
                    withContext(Dispatchers.IO) { container.messagingService.downloadAttachment(attachment) }
                },
                onStartGroupCall = { conversation ->
                    groupCallReturnTab = desktopGroupCallReturnTab(selectedTab)
                    val groupId = conversation.conversationId.removePrefix("group:")
                    scope.launch {
                        val candidates = runCatching {
                            withContext(Dispatchers.IO) {
                                groupCallInviteCandidates(
                                    members = container.groupApi.getGroup(groupId).members,
                                    selfUserId = container.sessionStore.cached.sipUserId
                                )
                            }
                        }.getOrNull()
                        if (candidates == null) {
                            container.groupCallController.startCall(groupId)
                        } else {
                            pendingGroupCallInviteSelection = DesktopPendingGroupCallInviteSelection(
                                groupId = groupId,
                                candidates = candidates,
                                action = DesktopGroupCallInviteAction.START_CALL
                            )
                        }
                    }
                },
                onJoinGroupCall = { conversation ->
                    groupCallReturnTab = desktopGroupCallReturnTab(selectedTab)
                    container.groupCallController.joinActiveCall(conversation.conversationId.removePrefix("group:"))
                },
                onRestoreGroupCall = {
                    groupCallReturnTab = desktopGroupCallReturnTab(selectedTab)
                    container.groupCallController.restoreCall()
                    selectedTab = DesktopTab.CALL
                }
            )

            DesktopTab.FRIENDS -> FriendsScreen(
                friends = friends,
                requests = requests,
                addFriendId = addFriendId,
                addFriendMessage = addFriendMessage,
                onAddFriendIdChanged = { addFriendId = it },
                onAddFriendMessageChanged = { addFriendMessage = it },
                onSendRequest = {
                    scope.launch {
                        container.messagingService.sendFriendRequest(addFriendId, addFriendMessage)
                        addFriendId = ""
                        addFriendMessage = ""
                    }
                },
                onAccept = { request ->
                    scope.launch { container.messagingService.acceptRequest(request) }
                },
                onReject = { request ->
                    scope.launch { container.messagingService.rejectRequest(request) }
                },
                onCreateGroup = {
                    pendingCreateGroup = DesktopCreateGroupSelection(mode = DesktopCreateGroupMode.CHAT)
                },
                onStartGroupCall = {
                    pendingCreateGroup = DesktopCreateGroupSelection(mode = DesktopCreateGroupMode.CALL)
                }
            )

            DesktopTab.CALL -> {
                if (groupCallState.inviteVisible || groupCallState.inCall) {
                    DesktopGroupCallPanel(
                        state = groupCallState,
                        localPreviewFlow = container.groupCallController.localPreview,
                        remotePreviewsFlow = container.groupCallController.remotePreviews,
                        onJoin = {
                            groupCallReturnTab = desktopGroupCallReturnTab(selectedTab)
                            container.groupCallController.joinCurrentCall()
                        },
                        onReject = container.groupCallController::rejectCurrentCall,
                        onIgnore = container.groupCallController::ignoreInvite,
                        onLeave = container.groupCallController::leaveCurrentCall,
                        onToggleMic = container.groupCallController::toggleMic,
                        onToggleCamera = container.groupCallController::toggleCamera,
                        onInviteMissing = {
                            val session = groupCallState.session
                            if (session == null) {
                                container.groupCallController.inviteMissingParticipants()
                            } else {
                                scope.launch {
                                    val candidates = runCatching {
                                        withContext(Dispatchers.IO) {
                                            groupCallAdditionalInviteCandidates(
                                                members = container.groupApi.getGroup(session.groupId).members,
                                                session = session,
                                                selfUserId = container.sessionStore.cached.sipUserId
                                            )
                                        }
                                    }.getOrNull()
                                    if (candidates == null) {
                                        container.groupCallController.inviteMissingParticipants()
                                    } else {
                                        pendingGroupCallInviteSelection = DesktopPendingGroupCallInviteSelection(
                                            groupId = session.groupId,
                                            candidates = candidates,
                                            action = DesktopGroupCallInviteAction.INVITE_MORE
                                        )
                                    }
                                }
                            }
                        },
                        onMinimize = {
                            container.groupCallController.minimizeCall()
                            selectedTab = nextDesktopTabForGroupCallState(
                                currentTab = selectedTab,
                                inviteVisible = groupCallState.inviteVisible,
                                inCall = groupCallState.inCall,
                                isMinimized = true,
                                wasInCall = true,
                                returnTab = groupCallReturnTab,
                                directCallActive = isDesktopDirectCallBusy(callState)
                            )
                        }
                    )
                } else {
                    CallScreen(
                        state = callState,
                        localPreviewFlow = container.callController.localPreview,
                        remotePreviewFlow = container.callController.remotePreview,
                        onTargetChanged = container.callController::onTargetChanged,
                        onMakeAudioCall = container.callController::makeAudioCall,
                        onMakeVideoCall = container.callController::makeVideoCall,
                        onAnswer = container.callController::answerIncomingCall,
                        onReject = container.callController::rejectIncomingCall,
                        onHangup = container.callController::hangup,
                        onToggleMute = container.callController::toggleMute
                    )
                }
            }

            DesktopTab.MONITOR -> MonitorScreen(
                snapshot = monitorSnapshot,
                onReset = container.messageMonitor::reset
            )
        }
            }
        }
    }
    pendingGroupCallInviteSelection?.let { selection ->
        DesktopGroupCallInviteSelectorDialog(
            candidates = selection.candidates,
            title = selection.action.title,
            confirmLabel = selection.action.confirmLabel,
            onCandidatesChange = { candidates ->
                pendingGroupCallInviteSelection = selection.copy(candidates = candidates)
            },
            onConfirm = {
                val invitedUserIds = selectedGroupCallInviteUserIds(selection.candidates)
                pendingGroupCallInviteSelection = null
                when (selection.action) {
                    DesktopGroupCallInviteAction.START_CALL ->
                        container.groupCallController.startCall(selection.groupId, invitedUserIds)
                    DesktopGroupCallInviteAction.INVITE_MORE ->
                        container.groupCallController.inviteParticipants(invitedUserIds)
                }
            },
            onDismiss = {
                pendingGroupCallInviteSelection = null
            }
        )
    }
    pendingCreateGroup?.let { selection ->
        DesktopCreateGroupDialog(
            friends = friends,
            selection = selection,
            onSelectionChange = { pendingCreateGroup = it },
            onConfirm = {
                val chosen = friends.filter { it.userId in selection.selectedUserIds }
                if (chosen.isNotEmpty()) {
                    val name = selection.name.trim().ifBlank {
                        chosen.joinToString(limit = 3) { it.alias ?: it.displayName }
                    }
                    val mode = selection.mode
                    pendingCreateGroup = null
                    when (mode) {
                        DesktopCreateGroupMode.CHAT -> scope.launch {
                            container.messagingService.createGroupWithFriends(name, chosen)
                        }
                        DesktopCreateGroupMode.CALL -> {
                            groupCallReturnTab = desktopGroupCallReturnTab(selectedTab)
                            scope.launch {
                                val groupId = runCatching {
                                    withContext(Dispatchers.IO) {
                                        container.messagingService.createGroupWithFriends(name, chosen)
                                    }
                                }.getOrNull()
                                if (!groupId.isNullOrBlank()) {
                                    container.groupCallController.startCall(groupId, chosen.map { it.userId })
                                }
                            }
                        }
                    }
                }
            },
            onDismiss = { pendingCreateGroup = null }
        )
    }
}

private enum class DesktopCreateGroupMode { CHAT, CALL }

private data class DesktopCreateGroupSelection(
    val mode: DesktopCreateGroupMode = DesktopCreateGroupMode.CHAT,
    val name: String = "",
    val selectedUserIds: Set<String> = emptySet()
)

private data class DesktopPendingGroupCallInviteSelection(
    val groupId: String,
    val candidates: List<GroupCallInviteCandidate>,
    val action: DesktopGroupCallInviteAction
)

private enum class DesktopGroupCallInviteAction(
    val title: String,
    val confirmLabel: String
) {
    START_CALL(title = "选择邀请成员", confirmLabel = "发起"),
    INVITE_MORE(title = "邀请更多成员", confirmLabel = "邀请")
}

@Composable
private fun DesktopGroupCallInviteSelectorDialog(
    candidates: List<GroupCallInviteCandidate>,
    title: String,
    confirmLabel: String,
    onCandidatesChange: (List<GroupCallInviteCandidate>) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = {
                            onCandidatesChange(setAllGroupCallInviteCandidatesSelected(candidates, selected = true))
                        }
                    ) {
                        Text("全选")
                    }
                    TextButton(
                        onClick = {
                            onCandidatesChange(setAllGroupCallInviteCandidatesSelected(candidates, selected = false))
                        }
                    ) {
                        Text("清空")
                    }
                }
                if (candidates.isEmpty()) {
                    Text(
                        text = "当前没有可邀请成员",
                        color = Color(0xFF6B7270),
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        items(candidates) { candidate ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onCandidatesChange(
                                            toggleGroupCallInviteCandidate(candidates, candidate.userId)
                                        )
                                    }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = candidate.selected,
                                    onCheckedChange = {
                                        onCandidatesChange(
                                            toggleGroupCallInviteCandidate(candidates, candidate.userId)
                                        )
                                    }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = candidate.displayName.ifBlank { candidate.userId },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun DesktopCreateGroupDialog(
    friends: List<DesktopFriend>,
    selection: DesktopCreateGroupSelection,
    onSelectionChange: (DesktopCreateGroupSelection) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    fun toggle(userId: String) {
        val updated = selection.selectedUserIds.toMutableSet().apply {
            if (!add(userId)) remove(userId)
        }
        onSelectionChange(selection.copy(selectedUserIds = updated))
    }
    val isCall = selection.mode == DesktopCreateGroupMode.CALL
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isCall) "发起群聊通话" else "创建群聊", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().height(440.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = selection.name,
                    onValueChange = { onSelectionChange(selection.copy(name = it)) },
                    label = { Text("群名称（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "选择成员 · 已选 ${selection.selectedUserIds.size} 人",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.caption,
                        color = Color(0xFF6B7270)
                    )
                    TextButton(
                        onClick = {
                            onSelectionChange(selection.copy(selectedUserIds = friends.map { it.userId }.toSet()))
                        }
                    ) {
                        Text("全选")
                    }
                    TextButton(onClick = { onSelectionChange(selection.copy(selectedUserIds = emptySet())) }) {
                        Text("清空")
                    }
                }
                if (friends.isEmpty()) {
                    Text(
                        text = "暂无好友可添加",
                        color = Color(0xFF6B7270),
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        items(friends) { friend ->
                            val name = friend.alias ?: friend.displayName
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { toggle(friend.userId) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = friend.userId in selection.selectedUserIds,
                                    onCheckedChange = { toggle(friend.userId) }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(name, fontWeight = FontWeight.Medium)
                                    Text(
                                        friend.userId,
                                        style = MaterialTheme.typography.caption,
                                        color = Color(0xFF8A958F)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = selection.selectedUserIds.isNotEmpty()) {
                Text(if (isCall) "发起通话" else "创建")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun DesktopGradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    gradient: List<Color> = DesktopPalette.HeroGradient
) {
    val brush = if (enabled) {
        Brush.linearGradient(gradient)
    } else {
        Brush.linearGradient(gradient.map { it.copy(alpha = 0.35f) })
    }
    Box(
        modifier = modifier
            .heightIn(min = 46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(brush)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = Color.White, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun DesktopNavRail(
    username: String,
    selectedTab: DesktopTab,
    onTabSelected: (DesktopTab) -> Unit,
    onRefresh: () -> Unit,
    onLogout: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(72.dp)
            .fillMaxHeight()
            .background(DesktopPalette.RailBackground)
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            DesktopAvatar(name = username, modifier = Modifier.size(46.dp))
            Spacer(modifier = Modifier.height(28.dp))
            DesktopTab.entries.forEach { tab ->
                DesktopNavButton(
                    tab = tab,
                    icon = desktopTabIcon(tab),
                    selected = selectedTab == tab,
                    onClick = { onTabSelected(tab) }
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            IconButton(onClick = onRefresh, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新", tint = DesktopPalette.RailIcon)
            }
            IconButton(onClick = onLogout, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Default.Logout, contentDescription = "退出", tint = DesktopPalette.RailIcon)
            }
        }
    }
}

@Composable
private fun DesktopNavButton(
    tab: DesktopTab,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .padding(vertical = 6.dp)
            .height(48.dp)
            .width(58.dp),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(3.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(DesktopPalette.RailIconSelected)
            )
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (selected) DesktopPalette.RailSelected else Color.Transparent)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = tab.title,
                tint = if (selected) DesktopPalette.RailIconSelected else DesktopPalette.RailIcon
            )
        }
    }
}

private fun desktopTabIcon(tab: DesktopTab): ImageVector {
    return when (tab) {
        DesktopTab.CHATS -> Icons.Default.Chat
        DesktopTab.FRIENDS -> Icons.Default.People
        DesktopTab.CALL -> Icons.Default.Phone
        DesktopTab.MONITOR -> Icons.Default.Assessment
    }
}

@Composable
private fun DesktopStatusHeader(
    selectedTab: DesktopTab,
    sipStatus: String,
    messagingStatus: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(selectedTab.title, style = MaterialTheme.typography.h5, color = DesktopPalette.TextPrimary)
            Text("SIP: $sipStatus", color = DesktopPalette.TextSecondary, style = MaterialTheme.typography.caption)
        }
        DesktopStatusPill(text = messagingStatus)
    }
}

@Composable
private fun DesktopStatusPill(text: String) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(DesktopPalette.SurfaceMuted)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(DesktopPalette.PrimarySoft)
        )
        Text(text, color = DesktopPalette.TextSecondary, style = MaterialTheme.typography.caption)
    }
}

@Composable
private fun DesktopAvatar(
    name: String,
    modifier: Modifier = Modifier,
    backgroundColor: Color = Color(0xFF2E6B5E),
    textColor: Color = Color.White
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(backgroundColor),
        contentAlignment = Alignment.Center
    ) {
        Text(
            desktopAvatarInitial(name),
            color = textColor,
            style = MaterialTheme.typography.subtitle1.copy(fontWeight = FontWeight.Bold)
        )
    }
}

@Composable
private fun MonitorScreen(
    snapshot: DesktopMessageMonitorSnapshot,
    onReset: () -> Unit
) {
    var resetDialogVisible by remember { mutableStateOf(false) }
    if (resetDialogVisible) {
        AlertDialog(
            onDismissRequest = { resetDialogVisible = false },
            title = { Text("\u786e\u8ba4\u6e05\u7a7a\u76d1\u63a7\u6570\u636e\uff1f") },
            text = { Text("\u6e05\u7a7a\u540e\u5f53\u524d\u6d88\u606f\u7edf\u8ba1\u548c\u901a\u8bdd\u6458\u8981\u4f1a\u5f52\u96f6\u3002") },
            confirmButton = {
                Button(onClick = {
                    resetDialogVisible = false
                    onReset()
                }) {
                    Text("\u6e05\u7a7a")
                }
            },
            dismissButton = {
                TextButton(onClick = { resetDialogVisible = false }) {
                    Text("\u53d6\u6d88")
                }
            }
        )
    }
    Card(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("\u6d88\u606f\u76d1\u63a7", style = MaterialTheme.typography.h5)
                Button(onClick = { resetDialogVisible = true }) {
                    Text("\u91cd\u7f6e")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                MonitorTotal("\u53d1\u9001\u6d88\u606f", snapshot.sentTotal)
                MonitorTotal("\u63a5\u6536\u6d88\u606f", snapshot.receivedTotal)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MonitorTypeColumn(
                    title = "\u53d1\u9001\u7c7b\u578b",
                    counts = snapshot.sentByType,
                    lastTimes = snapshot.sentLastAtByType,
                    modifier = Modifier.weight(1f)
                )
                MonitorTypeColumn(
                    title = "\u63a5\u6536\u7c7b\u578b",
                    counts = snapshot.receivedByType,
                    lastTimes = snapshot.receivedLastAtByType,
                    modifier = Modifier.weight(1f)
                )
            }
            Text("\u6700\u8fd1\u89c6\u9891\u901a\u8bdd", style = MaterialTheme.typography.h6)
            if (snapshot.recentVideoCalls.isEmpty()) {
                Text("\u6682\u65e0\u89c6\u9891\u901a\u8bdd\u8bb0\u5f55")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(snapshot.recentVideoCalls) { record ->
                        VideoCallMonitorRow(record)
                    }
                }
            }
        }
    }
}

@Composable
private fun MonitorTotal(label: String, value: Int) {
    Column {
        Text(label, style = MaterialTheme.typography.subtitle1, color = Color(0xFF4C5A55))
        Text(value.toString(), style = MaterialTheme.typography.h4, color = Color(0xFF12312B))
    }
}

@Composable
private fun MonitorTypeColumn(
    title: String,
    counts: Map<DesktopMonitoredMessageType, Int>,
    lastTimes: Map<DesktopMonitoredMessageType, Long>,
    modifier: Modifier = Modifier
) {
    Card(modifier = modifier, backgroundColor = Color(0xFFF8F5EE)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.h6)
            DesktopMonitoredMessageType.entries.forEach { type ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(type.displayLabel())
                    Column(horizontalAlignment = Alignment.End) {
                        Text((counts[type] ?: 0).toString())
                        Text(
                            "\u4e0a\u6b21 ${formatMonitorTime(lastTimes[type] ?: 0L)}",
                            style = MaterialTheme.typography.caption
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoCallMonitorRow(record: DesktopVideoCallMonitorRecord) {
    Card(backgroundColor = Color(0xFFF8F5EE)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${record.direction.displayLabel()} \u00b7 \u5bf9\u7aef ${record.peerUserId}")
                Text(record.result.displayLabel(), fontWeight = FontWeight.SemiBold)
            }
            Text(record.summaryLabel(), style = MaterialTheme.typography.body2, color = Color(0xFF4C5A55))
            Text("\u8bf7\u6c42: ${formatMonitorTime(record.requestedAt)}", style = MaterialTheme.typography.caption)
            Text("\u63a5\u542c: ${formatMonitorTime(record.answeredAt ?: 0L)}", style = MaterialTheme.typography.caption)
            Text("\u9996\u5e27: ${formatMonitorTime(record.firstRemoteFrameAt ?: 0L)}", style = MaterialTheme.typography.caption)
            Text("\u7ed3\u675f: ${formatMonitorTime(record.endedAt ?: 0L)}", style = MaterialTheme.typography.caption)
            if (!record.failureReason.isNullOrBlank()) {
                Text("\u539f\u56e0: ${record.failureReason}", style = MaterialTheme.typography.caption, color = Color(0xFF8A2F20))
            }
        }
    }
}

@Composable
private fun LoginScreen(
    state: DesktopCallState,
    messagingStatus: String,
    onUsernameChanged: (String) -> Unit,
    onPasswordChanged: (String) -> Unit,
    onServerIpChanged: (String) -> Unit,
    onLogin: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(DesktopPalette.CanvasGradient)),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier.width(430.dp).clip(RoundedCornerShape(26.dp)),
            backgroundColor = DesktopPalette.Surface,
            shape = RoundedCornerShape(26.dp),
            elevation = 12.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.linearGradient(DesktopPalette.HeroGradient))
                        .padding(horizontal = 30.dp, vertical = 30.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.White.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Videocam,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "\u684c\u9762\u7aef\u767b\u5f55",
                            style = MaterialTheme.typography.h5,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            "\u8fde\u63a5\u684c\u9762\u7aef SIP \u4e0e\u6d88\u606f\u670d\u52a1",
                            style = MaterialTheme.typography.body2,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
                Column(
                    modifier = Modifier.padding(horizontal = 30.dp, vertical = 26.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("\u8d26\u53f7\u4fe1\u606f", style = MaterialTheme.typography.subtitle2, color = DesktopPalette.TextSecondary)
                    OutlinedTextField(
                        value = state.username,
                        onValueChange = onUsernameChanged,
                        label = { Text("SIP \u7528\u6237") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = state.password,
                        onValueChange = onPasswordChanged,
                        label = { Text("\u5bc6\u7801") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("\u670d\u52a1\u5730\u5740", style = MaterialTheme.typography.subtitle2, color = DesktopPalette.TextSecondary)
                    OutlinedTextField(
                        value = state.serverIp,
                        onValueChange = onServerIpChanged,
                        label = { Text("\u670d\u52a1\u5668 IP") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Card(
                        backgroundColor = DesktopPalette.SurfaceMuted,
                        elevation = 0.dp,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("\u767b\u5f55\u72b6\u6001: ${desktopCallStatusLabel(state.status)}", style = MaterialTheme.typography.body2)
                            Text("\u6d88\u606f\u72b6\u6001: ${desktopCallStatusLabel(messagingStatus)}", style = MaterialTheme.typography.body2)
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    DesktopGradientButton(
                        text = "\u767b\u5f55",
                        onClick = onLogin,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = state.username.isNotBlank() && state.password.isNotBlank() && state.serverIp.isNotBlank()
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatsScreen(
    conversations: List<DesktopConversation>,
    selectedConversation: DesktopConversation?,
    messages: List<DesktopMessage>,
    draftText: String,
    currentUserId: String,
    groupCallState: DesktopGroupCallState,
    callState: DesktopCallState,
    onConversationSelected: (DesktopConversation) -> Unit,
    onDraftChanged: (String) -> Unit,
    onSendText: () -> Unit,
    onSendFile: (String) -> Unit,
    onStartAudioRecord: () -> Unit,
    onAudioCancelHover: (Boolean) -> Unit,
    onFinishAudioRecord: () -> Unit,
    audioRecording: Boolean,
    recordingElapsedMs: Long,
    recordingCancelArmed: Boolean,
    playingVoiceId: String?,
    onPlayVoice: (DesktopMessage, DesktopAttachment) -> Unit,
    onOpenAttachment: (DesktopAttachment) -> Unit,
    onLoadAttachmentPreview: suspend (DesktopAttachment) -> File,
    onStartGroupCall: (DesktopConversation) -> Unit,
    onJoinGroupCall: (DesktopConversation) -> Unit,
    onRestoreGroupCall: () -> Unit
) {
    Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            modifier = Modifier.width(300.dp).fillMaxHeight(),
            backgroundColor = DesktopPalette.Surface,
            shape = RoundedCornerShape(18.dp),
            elevation = 1.dp
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(conversations) { conversation ->
                    DesktopConversationItem(
                        conversation = conversation,
                        selected = selectedConversation?.conversationId == conversation.conversationId,
                        onClick = { onConversationSelected(conversation) }
                    )
                }
            }
        }

        Card(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            backgroundColor = DesktopPalette.Surface,
            shape = RoundedCornerShape(18.dp),
            elevation = 1.dp
        ) {
            if (selectedConversation == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("选择一个会话开始聊天", color = Color(0xFF6B7270))
                }
            } else {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            DesktopAvatar(
                                name = selectedConversation.title,
                                modifier = Modifier.size(42.dp),
                                backgroundColor = if (selectedConversation.conversationId.startsWith("group:")) {
                                    Color(0xFF2E6B5E)
                                } else {
                                    Color(0xFF9E6B2E)
                                }
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    selectedConversation.title,
                                    style = MaterialTheme.typography.h6.copy(fontWeight = FontWeight.Bold),
                                    color = Color(0xFF1A201E)
                                )
                                Text(
                                    if (selectedConversation.conversationId.startsWith("group:")) "群聊" else "单聊",
                                    style = MaterialTheme.typography.caption,
                                    color = Color(0xFF6B7270)
                                )
                            }
                        }
                        if (selectedConversation.conversationId.startsWith("group:")) {
                            val selectedGroupId = selectedConversation.conversationId.removePrefix("group:")
                            val active = hasActiveGroupCallForGroup(groupCallState.session, selectedGroupId)
                            val groupCallInCurrentChat = isInActiveGroupCallForGroup(
                                session = groupCallState.session,
                                groupId = selectedGroupId,
                                inCall = groupCallState.inCall
                            )
                            val entryEnabled = desktopGroupCallEntryEnabled(
                                callState = callState,
                                groupCallInCall = groupCallState.inCall,
                                groupCallInCurrentChat = groupCallInCurrentChat
                            )
                            val entryAction = groupCallEntryAction(
                                hasActiveGroupCall = active,
                                groupCallInCall = groupCallState.inCall
                            )
                            Button(
                                enabled = entryEnabled,
                                onClick = {
                                    when (entryAction) {
                                        GroupCallEntryAction.START -> onStartGroupCall(selectedConversation)
                                        GroupCallEntryAction.JOIN -> onJoinGroupCall(selectedConversation)
                                        GroupCallEntryAction.RESTORE -> onRestoreGroupCall()
                                    }
                                }
                            ) {
                                Text(
                                    if (active) {
                                        desktopGroupCallEntryActionLabel(groupCallState.productState)
                                    } else {
                                        "发起群视频"
                                    }
                                )
                            }
                        }
                    }
                    val hasActiveGroupCall = selectedConversation.conversationId.startsWith("group:") &&
                        hasActiveGroupCallForGroup(
                            groupCallState.session,
                            selectedConversation.conversationId.removePrefix("group:")
                        )
                    if (hasActiveGroupCall) {
                        val selectedGroupId = selectedConversation.conversationId.removePrefix("group:")
                        val groupCallInCurrentChat = isInActiveGroupCallForGroup(
                            session = groupCallState.session,
                            groupId = selectedGroupId,
                            inCall = groupCallState.inCall
                        )
                        val entryEnabled = desktopGroupCallEntryEnabled(
                            callState = callState,
                            groupCallInCall = groupCallState.inCall,
                            groupCallInCurrentChat = groupCallInCurrentChat
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        DesktopGroupCallMessageCard(
                            state = groupCallState,
                            enabled = entryEnabled,
                            onJoin = {
                                when (
                                    groupCallEntryAction(
                                        hasActiveGroupCall = true,
                                        groupCallInCall = groupCallState.inCall
                                    )
                                ) {
                                    GroupCallEntryAction.START -> onStartGroupCall(selectedConversation)
                                    GroupCallEntryAction.JOIN -> onJoinGroupCall(selectedConversation)
                                    GroupCallEntryAction.RESTORE -> onRestoreGroupCall()
                                }
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(messages) { message ->
                            val outgoing = message.senderUserId == currentUserId
                            DesktopMessageBubble(
                                message = message,
                                outgoing = outgoing,
                                playingVoiceId = playingVoiceId,
                                onPlayVoice = onPlayVoice,
                                onOpenAttachment = onOpenAttachment,
                                onLoadAttachmentPreview = onLoadAttachmentPreview
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DesktopMediaToolButton(Icons.Default.AttachFile, "文件", true) { onSendFile("FILE") }
                        DesktopMediaToolButton(Icons.Default.Movie, "视频文件", true) { onSendFile("VIDEO") }
                        DesktopMediaToolButton(
                            if (audioRecording) Icons.Default.MicOff else Icons.Default.Mic,
                            if (audioRecording) "停止录音" else "语音消息",
                            true,
                            active = audioRecording,
                            modifier = Modifier.pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    onStartAudioRecord()
                                    var cancelArmed = false
                                    var pressed = true
                                    do {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                        if (change != null) {
                                            val nextCancel = change.position.y < down.position.y - 72.dp.toPx()
                                            if (nextCancel != cancelArmed) {
                                                cancelArmed = nextCancel
                                                onAudioCancelHover(cancelArmed)
                                            }
                                            pressed = change.pressed
                                        } else {
                                            pressed = false
                                        }
                                    } while (pressed)
                                    onFinishAudioRecord()
                                }
                            },
                            onClick = {}
                        )
                        if (audioRecording) {
                            Text(
                                if (recordingCancelArmed) "松开取消" else "松开发送 ${desktopVoiceDurationLabel(recordingElapsedMs)}",
                                color = if (recordingCancelArmed) Color(0xFFB3261E) else Color(0xFF19423A),
                                style = MaterialTheme.typography.caption
                            )
                        }
                        OutlinedTextField(
                            value = draftText,
                            onValueChange = onDraftChanged,
                            label = { Text("输入消息") },
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = onSendText, enabled = draftText.isNotBlank()) {
                            Icon(Icons.Default.Send, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("发送")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopGroupCallMessageCard(
    state: DesktopGroupCallState,
    enabled: Boolean,
    onJoin: () -> Unit
) {
    val session = state.session ?: return
    val memberStates = session.participants.map { it.state }
    Card(
        modifier = Modifier.fillMaxWidth(),
        backgroundColor = Color(0xFFE8F1ED),
        shape = RoundedCornerShape(8.dp),
        elevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF2E6B5E)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Videocam, contentDescription = null, tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    desktopGroupCallEntryTitle(state.productState),
                    style = MaterialTheme.typography.subtitle1.copy(fontWeight = FontWeight.Bold),
                    color = Color(0xFF17352F)
                )
                Text(
                    desktopGroupCallEntrySubtitle(memberStates),
                    style = MaterialTheme.typography.caption,
                    color = Color(0xFF49625C)
                )
            }
            Button(onClick = onJoin, enabled = enabled) {
                Text(desktopGroupCallEntryActionLabel(state.productState))
            }
        }
    }
}

@Composable
private fun DesktopGroupCallInvitePrompt(
    state: DesktopGroupCallState,
    onJoin: () -> Unit,
    onReject: () -> Unit,
    onIgnore: () -> Unit
) {
    val session = state.session ?: return
    Card(
        modifier = Modifier.fillMaxWidth(),
        backgroundColor = Color(0xFF17352F),
        shape = RoundedCornerShape(8.dp),
        elevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFE8F1ED)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Videocam, contentDescription = null, tint = Color(0xFF17352F))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    desktopGroupCallEntryTitle(state.productState),
                    style = MaterialTheme.typography.subtitle1.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
                Text(
                    "${session.groupTitle} · ${desktopGroupCallMemberSummary(session.participants.map { it.state })}",
                    style = MaterialTheme.typography.caption,
                    color = Color(0xFFD9E7E1),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(onClick = onJoin) { Text(desktopGroupCallEntryActionLabel(state.productState)) }
            Button(onClick = onReject) { Text("拒绝") }
            Button(onClick = onIgnore) { Text("稍后") }
        }
    }
}

@Composable
private fun DesktopGroupCallMiniPrompt(
    state: DesktopGroupCallState,
    onRestore: () -> Unit,
    onLeave: () -> Unit
) {
    val session = state.session ?: return
    Card(
        modifier = Modifier.fillMaxWidth(),
        backgroundColor = Color(0xFFE8F1ED),
        shape = RoundedCornerShape(8.dp),
        elevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF2E6B5E)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Videocam, contentDescription = null, tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    desktopGroupCallEntryTitle(state.productState),
                    style = MaterialTheme.typography.subtitle1.copy(fontWeight = FontWeight.Bold),
                    color = Color(0xFF17352F)
                )
                Text(
                    "${session.groupTitle} · ${desktopGroupCallMemberSummary(session.participants.map { it.state })}",
                    style = MaterialTheme.typography.caption,
                    color = Color(0xFF49625C),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(onClick = onRestore) { Text(desktopGroupCallEntryActionLabel(state.productState)) }
            Button(onClick = onLeave) { Text("退出") }
        }
    }
}

@Composable
private fun DesktopConversationItem(
    conversation: DesktopConversation,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) DesktopPalette.SurfaceSelected else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val isGroup = conversation.conversationId.startsWith("group:")
        DesktopAvatar(
            name = conversation.title,
            modifier = Modifier.size(46.dp),
            backgroundColor = if (isGroup) Color(0xFF2E6B5E) else Color(0xFF9E6B2E)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                text = conversation.title,
                style = MaterialTheme.typography.subtitle1.copy(fontWeight = FontWeight.Bold),
                color = Color(0xFF1A201E),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = conversation.lastMessagePreview.ifBlank { "暂无消息" },
                style = MaterialTheme.typography.body2,
                color = Color(0xFF6B7270),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
            Text(
                text = desktopShortMessageTime(conversation.lastMessageAt),
                style = MaterialTheme.typography.caption,
                color = Color(0xFF6B7270)
            )
            if (conversation.unreadCount > 0) {
                Box(
                    modifier = Modifier
                        .padding(top = 5.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFC86B24))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = conversation.unreadCount.coerceAtMost(99).toString(),
                        style = MaterialTheme.typography.caption,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopMessageBubble(
    message: DesktopMessage,
    outgoing: Boolean,
    playingVoiceId: String?,
    onPlayVoice: (DesktopMessage, DesktopAttachment) -> Unit,
    onOpenAttachment: (DesktopAttachment) -> Unit,
    onLoadAttachmentPreview: suspend (DesktopAttachment) -> File
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (outgoing) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        if (!outgoing) {
            DesktopAvatar(name = message.senderUserId, modifier = Modifier.size(32.dp), backgroundColor = Color(0xFF2E6B5E))
            Spacer(modifier = Modifier.width(8.dp))
        }
        Column(horizontalAlignment = if (outgoing) Alignment.End else Alignment.Start) {
            if (!outgoing) {
                Text(
                    message.senderUserId,
                    style = MaterialTheme.typography.caption,
                    color = Color(0xFF6B7270),
                    modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)
                )
            }
            Card(
                backgroundColor = if (outgoing) Color(0xFF19423A) else Color.White,
                shape = if (outgoing) {
                    RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)
                } else {
                    RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)
                },
                elevation = 1.dp,
                modifier = Modifier.widthIn(max = 440.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    if (message.type == "TEXT") {
                        Text(
                            message.textBody.orEmpty(),
                            color = if (outgoing) Color.White else Color(0xFF1A201E)
                        )
                    } else {
                        DesktopAttachmentPreview(
                            message = message,
                            outgoing = outgoing,
                            isPlaying = playingVoiceId == message.serverMessageId,
                            onPlayVoice = { attachment -> onPlayVoice(message, attachment) },
                            onOpenAttachment = onOpenAttachment,
                            onLoadAttachmentPreview = onLoadAttachmentPreview
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.padding(top = 3.dp, start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    desktopShortMessageTime(message.createdAt),
                    style = MaterialTheme.typography.caption,
                    color = Color(0xFF6B7270)
                )
                if (outgoing) {
                    Text(
                        messageStatusLabel(message),
                        style = MaterialTheme.typography.caption,
                        color = Color(0xFF19423A)
                    )
                }
            }
        }
        if (outgoing) {
            Spacer(modifier = Modifier.width(8.dp))
            DesktopAvatar(name = "我", modifier = Modifier.size(32.dp), backgroundColor = Color(0xFFC86B24))
        }
    }
}

@Composable
private fun DesktopAttachmentPreview(
    message: DesktopMessage,
    outgoing: Boolean,
    isPlaying: Boolean,
    onPlayVoice: (DesktopAttachment) -> Unit,
    onOpenAttachment: (DesktopAttachment) -> Unit,
    onLoadAttachmentPreview: suspend (DesktopAttachment) -> File
) {
    val attachment = message.attachment
    if (attachment != null && isDesktopImageMimeType(attachment.mimeType)) {
        DesktopImageAttachmentPreview(
            attachment = attachment,
            outgoing = outgoing,
            onOpenAttachment = onOpenAttachment,
            onLoadAttachmentPreview = onLoadAttachmentPreview
        )
        return
    }
    if (message.type.equals("AUDIO", ignoreCase = true)) {
        DesktopVoiceAttachmentPreview(
            message = message,
            outgoing = outgoing,
            isPlaying = isPlaying,
            onPlayVoice = onPlayVoice
        )
        return
    }
    val textColor = if (outgoing) Color.White else Color(0xFF1A201E)
    val mutedColor = if (outgoing) Color.White.copy(alpha = 0.76f) else Color(0xFF6B7270)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (outgoing) Color.White.copy(alpha = 0.16f) else Color(0xFFD9E9E1)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = when (message.type.uppercase()) {
                    "AUDIO" -> Icons.Default.Audiotrack
                    "VIDEO" -> Icons.Default.Movie
                    else -> Icons.Default.InsertDriveFile
                },
                contentDescription = null,
                tint = if (outgoing) Color.White else Color(0xFF19423A)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                attachment?.fileName ?: message.type,
                color = textColor,
                style = MaterialTheme.typography.body1.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (attachment == null) "等待附件信息" else desktopFileSize(attachment.size),
                color = mutedColor,
                style = MaterialTheme.typography.caption
            )
        }
        attachment?.let {
            Button(onClick = { onOpenAttachment(it) }) {
                Text(if (!it.localPath.isNullOrBlank()) "打开" else "下载")
            }
        }
    }
}

@Composable
private fun DesktopVoiceAttachmentPreview(
    message: DesktopMessage,
    outgoing: Boolean,
    isPlaying: Boolean,
    onPlayVoice: (DesktopAttachment) -> Unit
) {
    val attachment = message.attachment
    val textColor = if (outgoing) Color.White else Color(0xFF1A201E)
    val mutedColor = if (outgoing) Color.White.copy(alpha = 0.76f) else Color(0xFF6B7270)
    val seconds = (((attachment?.durationMs ?: DESKTOP_VOICE_MIN_DURATION_MS) + 999L) / 1_000L)
        .coerceIn(1L, 120L)
    val width = (96 + seconds.coerceAtMost(48) * 3).toInt().dp
    Row(
        modifier = Modifier
            .widthIn(min = width, max = 260.dp)
            .clickable(enabled = attachment != null) {
                attachment?.let(onPlayVoice)
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (outgoing) Color.White.copy(alpha = 0.16f) else Color(0xFFD9E9E1)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (isPlaying) Icons.Default.MicOff else Icons.Default.Audiotrack,
                contentDescription = null,
                tint = if (outgoing) Color.White else Color(0xFF19423A)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                desktopVoiceDurationLabel(attachment?.durationMs),
                color = textColor,
                style = MaterialTheme.typography.body1.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                when {
                    attachment == null -> "等待语音"
                    attachment.localPath.isNullOrBlank() -> "缓存中"
                    isPlaying -> "播放中"
                    else -> "语音"
                },
                color = mutedColor,
                style = MaterialTheme.typography.caption
            )
        }
        if (!outgoing && !message.voiceListened) {
            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Color(0xFFC86B24)))
        }
    }
}

@Composable
private fun DesktopImageAttachmentPreview(
    attachment: DesktopAttachment,
    outgoing: Boolean,
    onOpenAttachment: (DesktopAttachment) -> Unit,
    onLoadAttachmentPreview: suspend (DesktopAttachment) -> File
) {
    var image by remember(attachment.fileId, attachment.localPath, attachment.remoteUrl) {
        mutableStateOf<BufferedImage?>(null)
    }
    var failed by remember(attachment.fileId, attachment.localPath, attachment.remoteUrl) {
        mutableStateOf(false)
    }
    LaunchedEffect(attachment.fileId, attachment.localPath, attachment.remoteUrl) {
        failed = false
        image = loadDesktopImageAttachmentPreview(attachment, onLoadAttachmentPreview)
        failed = image == null
    }
    Box(
        modifier = Modifier
            .width(220.dp)
            .height(160.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (outgoing) Color.White.copy(alpha = 0.16f) else Color(0xFFE7EFEA))
            .clickable { onOpenAttachment(attachment) },
        contentAlignment = Alignment.Center
    ) {
        val current = image
        if (current == null) {
            Text(
                if (failed) "图片无法加载" else "图片加载中",
                color = if (outgoing) Color.White else Color(0xFF6B7270),
                style = MaterialTheme.typography.caption
            )
        } else {
            SwingPanel(
                modifier = Modifier.fillMaxSize(),
                factory = {
                    JLabel("", SwingConstants.CENTER).apply {
                        isOpaque = false
                    }
                },
                update = { label ->
                    label.icon = ImageIcon(
                        current.getScaledInstance(
                            220,
                            160,
                            java.awt.Image.SCALE_SMOOTH
                        )
                    )
                }
            )
        }
    }
}

@Composable
private fun DesktopMediaToolButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    active: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .size(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    !enabled -> Color(0xFFE0E4E1)
                    active -> Color(0xFFFFE0C2)
                    else -> Color(0xFFE5ECE7)
                }
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = when {
                !enabled -> Color(0xFF9AA39F)
                active -> Color(0xFFC86B24)
                else -> Color(0xFF19423A)
            }
        )
    }
}

private fun desktopFileSize(sizeBytes: Long): String {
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

@Composable
private fun FriendsScreen(
    friends: List<DesktopFriend>,
    requests: List<DesktopFriendRequest>,
    addFriendId: String,
    addFriendMessage: String,
    onAddFriendIdChanged: (String) -> Unit,
    onAddFriendMessageChanged: (String) -> Unit,
    onSendRequest: () -> Unit,
    onAccept: (DesktopFriendRequest) -> Unit,
    onReject: (DesktopFriendRequest) -> Unit,
    onCreateGroup: () -> Unit,
    onStartGroupCall: () -> Unit
) {
    Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(modifier = Modifier.weight(1f).fillMaxHeight()) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("\u6dfb\u52a0\u597d\u53cb", style = MaterialTheme.typography.h6)
                OutlinedTextField(
                    value = addFriendId,
                    onValueChange = onAddFriendIdChanged,
                    label = { Text("\u597d\u53cb SIP \u7528\u6237 ID") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = addFriendMessage,
                    onValueChange = onAddFriendMessageChanged,
                    label = { Text("\u7533\u8bf7\u7559\u8a00") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(onClick = onSendRequest, enabled = addFriendId.isNotBlank()) {
                    Text("\u53d1\u9001\u7533\u8bf7")
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DesktopGradientButton(
                        text = "\u521b\u5efa\u7fa4\u804a",
                        onClick = onCreateGroup,
                        modifier = Modifier.weight(1f),
                        enabled = friends.isNotEmpty(),
                        gradient = DesktopPalette.HeroGradient
                    )
                    DesktopGradientButton(
                        text = "\u53d1\u8d77\u7fa4\u804a\u901a\u8bdd",
                        onClick = onStartGroupCall,
                        modifier = Modifier.weight(1f),
                        enabled = friends.isNotEmpty(),
                        gradient = DesktopPalette.OrangeGradient
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text("\u597d\u53cb\u5217\u8868 (${friends.size})", style = MaterialTheme.typography.h6)
                if (friends.isEmpty()) {
                    DesktopEmptyState(
                        title = "\u6682\u65e0\u597d\u53cb",
                        subtitle = "\u6dfb\u52a0\u597d\u53cb\u540e\u4f1a\u663e\u793a\u5728\u8fd9\u91cc\u3002"
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(friends) { friend ->
                            DesktopFriendRow(friend)
                        }
                    }
                }
            }
        }

        Card(modifier = Modifier.weight(1f).fillMaxHeight()) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Text("\u597d\u53cb\u8bf7\u6c42 (${requests.size})", style = MaterialTheme.typography.h6)
                Spacer(modifier = Modifier.height(8.dp))
                if (requests.isEmpty()) {
                    DesktopEmptyState(
                        title = "\u6682\u65e0\u597d\u53cb\u8bf7\u6c42",
                        subtitle = "\u65b0\u7684\u597d\u53cb\u7533\u8bf7\u4f1a\u663e\u793a\u5728\u8fd9\u91cc\u3002"
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(requests) { request ->
                            Card(backgroundColor = Color(0xFFF8F5EE)) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("${request.peerDisplayName} (${request.peerUserId})", fontWeight = FontWeight.SemiBold)
                                    if (!request.message.isNullOrBlank()) {
                                        Text("\u7559\u8a00\uff1a${request.message}", style = MaterialTheme.typography.caption)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(onClick = { onAccept(request) }) {
                                            Text("\u63a5\u53d7")
                                        }
                                        Button(onClick = { onReject(request) }) {
                                            Text("\u62d2\u7edd")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopGroupCallPanel(
    state: DesktopGroupCallState,
    localPreviewFlow: StateFlow<BufferedImage?>,
    remotePreviewsFlow: StateFlow<Map<String, BufferedImage?>>,
    onJoin: () -> Unit,
    onReject: () -> Unit,
    onIgnore: () -> Unit,
    onLeave: () -> Unit,
    onToggleMic: () -> Unit,
    onToggleCamera: () -> Unit,
    onInviteMissing: () -> Unit,
    onMinimize: () -> Unit
) {
    val session = state.session
    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0F1413))) {
        if (session == null) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("群视频通话", style = MaterialTheme.typography.h5, color = Color.White)
                Text("暂无群通话", color = Color.White.copy(alpha = 0.72f))
            }
            return@Box
        }

        if (state.inviteVisible) {
            Card(
                modifier = Modifier.align(Alignment.Center).width(440.dp),
                backgroundColor = Color(0xFF17211F),
                shape = RoundedCornerShape(18.dp),
                elevation = 8.dp
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("收到群视频邀请", style = MaterialTheme.typography.h5, color = Color.White)
                    Text("${session.groupTitle} · 发起人 ${session.initiatorUserId}", color = Color.White.copy(alpha = 0.72f))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onReject) { Text("拒绝") }
                        Button(onClick = onIgnore) { Text("稍后") }
                        Button(onClick = onJoin) { Text("加入") }
                    }
                }
            }
            return@Box
        }

        if (!state.inCall) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("${session.groupTitle} · 群视频通话", style = MaterialTheme.typography.h5, color = Color.White)
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(session.participants) { participant ->
                        Card(backgroundColor = Color(0xFF1B2422), elevation = 0.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(participant.displayName, color = Color.White)
                                Text(groupParticipantStatus(participant), color = Color.White.copy(alpha = 0.72f))
                            }
                        }
                    }
                }
                Button(onClick = onLeave) { Text("退出") }
            }
            return@Box
        }

        val localPreview by localPreviewFlow.collectAsState()
        val remotePreviews by remotePreviewsFlow.collectAsState()
        var localPreviewPosition by remember(session.callId) { mutableStateOf<Pair<Int, Int>?>(null) }
        val density = LocalDensity.current
        val localPreviewBounds = with(density) {
            DesktopLocalPreviewBounds(
                width = 120.dp.roundToPx(),
                height = 156.dp.roundToPx(),
                startPadding = 18.dp.roundToPx(),
                bottomPadding = 18.dp.roundToPx(),
                x = localPreviewPosition?.first,
                y = localPreviewPosition?.second
            )
        }

        val remoteImagesByParticipant = linkedMapOf<String, BufferedImage?>()
        val remotePlaceholdersByParticipant = linkedMapOf<String, String>()
        session.participants
            .filter { it.userId != state.selfUserId }
            .forEach { participant ->
                val hasMediaPeer = participant.userId in state.mediaPeerUserIds ||
                    participant.userId in remotePreviews
                val isRemoteReady = participant.userId in state.remoteVideoReadyUserIds ||
                    remotePreviews[participant.userId] != null
                val shouldShowRemoteImage = participant.state.equals("JOINED", ignoreCase = true) &&
                    participant.cameraEnabled &&
                    hasMediaPeer
                remoteImagesByParticipant[participant.userId] =
                    if (shouldShowRemoteImage) remotePreviews[participant.userId] else null
                remotePlaceholdersByParticipant[participant.userId] =
                    desktopGroupCallParticipantTileLabel(
                        displayName = participant.displayName,
                        state = participant.state,
                        cameraEnabled = participant.cameraEnabled,
                        hasMediaPeer = hasMediaPeer,
                        isRemoteVideoReady = isRemoteReady
                    )
            }

        Column(modifier = Modifier.fillMaxSize().background(Color(0xFF0F1413))) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("${session.groupTitle} · 群视频通话", style = MaterialTheme.typography.h5, color = Color.White)
                Text(
                    "${desktopGroupCallMemberSummary(session.participants.map { it.state })} · ${desktopCallStatusLabel(state.status)}",
                    color = Color.White.copy(alpha = 0.78f),
                    style = MaterialTheme.typography.body2
                )
                if (!state.videoErrorMessage.isNullOrBlank()) {
                    Text(state.videoErrorMessage.orEmpty(), color = Color(0xFFFFD4CF), style = MaterialTheme.typography.caption)
                }
            }

            DesktopGroupVideoPanel(
                remoteImages = remoteImagesByParticipant,
                remotePlaceholders = remotePlaceholdersByParticipant,
                localImage = localPreview,
                localPreviewBounds = localPreviewBounds,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                placeholder = groupVideoPlaceholder(state),
                onLocalPreviewMoved = { x, y -> localPreviewPosition = x to y }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF101312))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DesktopCallControlIcon(
                    icon = if (state.micEnabled) Icons.Default.Mic else Icons.Default.MicOff,
                    label = if (state.micEnabled) "静音" else "取消静音",
                    active = !state.micEnabled,
                    enabled = true,
                    onClick = onToggleMic
                )
                DesktopCallControlIcon(
                    icon = Icons.Default.Videocam,
                    label = if (state.cameraEnabled) "关闭摄像头" else "开启摄像头",
                    active = !state.cameraEnabled,
                    enabled = true,
                    onClick = onToggleCamera
                )
                DesktopCallControlIcon(
                    icon = Icons.Default.People,
                    label = "邀请成员",
                    active = false,
                    enabled = true,
                    onClick = onInviteMissing
                )
                DesktopCallControlIcon(
                    icon = Icons.Default.Refresh,
                    label = "最小化",
                    active = false,
                    enabled = true,
                    onClick = onMinimize
                )
                DesktopCallEndControl(label = "退出", enabled = true, onClick = onLeave)
            }
        }
    }
}

@Composable
private fun DesktopFriendRow(friend: DesktopFriend) {
    val title = friend.alias ?: friend.displayName
    Card(backgroundColor = Color(0xFFF8F5EE), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier.size(34.dp).clip(CircleShape).background(Color(0xFFDDE8E1)),
                contentAlignment = Alignment.Center
            ) {
                Text(title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?", fontWeight = FontWeight.Bold)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(friend.userId, style = MaterialTheme.typography.caption, color = Color(0xFF4C5A55))
            }
        }
    }
}

@Composable
private fun DesktopEmptyState(title: String, subtitle: String) {
    Card(backgroundColor = Color(0xFFF8F5EE), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.caption, color = Color(0xFF4C5A55))
        }
    }
}

@Composable
private fun DesktopGroupCallMemberStatusList(
    participants: List<com.example.sip0.messaging.contract.GroupCallParticipantDto>,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(participants) { participant ->
            Card(backgroundColor = Color(0xFFF8F5EE), elevation = 0.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        desktopGroupCallMemberRowLabel(
                            displayName = participant.displayName,
                            state = participant.state,
                            micEnabled = participant.micEnabled,
                            cameraEnabled = participant.cameraEnabled
                        ),
                        style = MaterialTheme.typography.body2,
                        color = Color(0xFF1A201E),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

private fun groupParticipantStatus(participant: com.example.sip0.messaging.contract.GroupCallParticipantDto): String {
    return desktopGroupParticipantStatusLabel(
        state = participant.state,
        micEnabled = participant.micEnabled,
        cameraEnabled = participant.cameraEnabled
    )
}

private fun groupVideoPlaceholder(state: DesktopGroupCallState): String {
    return desktopGroupVideoPlaceholderLabel(
        hasError = !state.videoErrorMessage.isNullOrBlank(),
        isStarting = state.videoStarting,
        hasPeer = state.mediaPeerUserIds.isNotEmpty() || state.mediaPeerUserId != null,
        isRemoteReady = state.isRemoteVideoReady
    )
}

@Composable
private fun DesktopGroupVideoPanel(
    remoteImages: Map<String, BufferedImage?>,
    remotePlaceholders: Map<String, String>,
    localImage: BufferedImage?,
    localPreviewBounds: DesktopLocalPreviewBounds,
    modifier: Modifier,
    placeholder: String,
    onLocalPreviewMoved: (Int, Int) -> Unit
) {
    SwingPanel(
        modifier = modifier.background(Color.Black),
        factory = {
            DesktopGroupVideoGridPanel(
                remoteImages = remoteImages,
                remotePlaceholders = remotePlaceholders,
                localImage = localImage,
                localPreviewBounds = localPreviewBounds,
                placeholder = placeholder,
                onLocalPreviewMoved = onLocalPreviewMoved
            )
        },
        update = { panel ->
            panel.updateLocalPreviewMoveHandler(onLocalPreviewMoved)
            if (panel.updateImages(remoteImages, remotePlaceholders, localImage, localPreviewBounds, placeholder)) {
                panel.repaint()
            }
        }
    )
}

@Composable
private fun CallScreen(
    state: DesktopCallState,
    localPreviewFlow: StateFlow<BufferedImage?>,
    remotePreviewFlow: StateFlow<BufferedImage?>,
    onTargetChanged: (String) -> Unit,
    onMakeAudioCall: () -> Unit,
    onMakeVideoCall: () -> Unit,
    onAnswer: () -> Unit,
    onReject: () -> Unit,
    onHangup: () -> Unit,
    onToggleMute: () -> Unit
) {
    Card(modifier = Modifier.fillMaxSize()) {
        if (state.videoEnabled && state.isInCall) {
            val localPreview by localPreviewFlow.collectAsState()
            val remotePreview by remotePreviewFlow.collectAsState()
            var localPreviewPosition by remember(state.isInCall, state.remoteUser) { mutableStateOf<Pair<Int, Int>?>(null) }
            val videoPlaceholder = when {
                !state.videoErrorMessage.isNullOrBlank() -> "视频失败"
                state.videoStarting -> "视频启动中"
                !state.isRemoteVideoReady -> "对方视频未就绪"
                else -> "视频通话中"
            }
            val density = LocalDensity.current
            val localPreviewBounds = with(density) {
                DesktopLocalPreviewBounds(
                    width = 110.dp.roundToPx(),
                    height = 146.dp.roundToPx(),
                    startPadding = 16.dp.roundToPx(),
                    bottomPadding = 16.dp.roundToPx(),
                    x = localPreviewPosition?.first,
                    y = localPreviewPosition?.second
                )
            }

            Column(modifier = Modifier.fillMaxSize().background(Color(0xFF101312))) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(state.remoteUser, style = MaterialTheme.typography.h6, color = Color.White)
                    Text(
                        desktopCallStatusLabel(state.status),
                        color = Color.White.copy(alpha = 0.84f),
                        style = MaterialTheme.typography.body2
                    )
                    if (!state.videoErrorMessage.isNullOrBlank()) {
                        Text(state.videoErrorMessage.orEmpty(), color = Color(0xFFFFD4CF), style = MaterialTheme.typography.caption)
                    }
                }

                DesktopCallVideoPanel(
                    remoteImage = remotePreview,
                    localImage = localPreview,
                    localPreviewBounds = localPreviewBounds,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    placeholder = videoPlaceholder,
                    onLocalPreviewMoved = { x, y -> localPreviewPosition = x to y }
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF101312))
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    DesktopCallControls(
                        isMuted = state.isMuted,
                        isInCall = state.isInCall,
                        onToggleMute = onToggleMute,
                        onHangup = onHangup
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(DesktopPalette.Canvas)
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    modifier = Modifier.width(560.dp),
                    shape = RoundedCornerShape(22.dp),
                    backgroundColor = DesktopPalette.Surface,
                    elevation = 4.dp
                ) {
                    Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("SIP 通话控制", style = MaterialTheme.typography.h5, color = Color(0xFF12312B))
                        Text(desktopCallStatusLabel(state.status), color = Color(0xFF4C5A55))
                        OutlinedTextField(
                            value = state.targetNumber,
                            onValueChange = onTargetChanged,
                            label = { Text("目标 SIP 用户") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = onMakeAudioCall, enabled = !state.isInCall) {
                                Icon(Icons.Default.Phone, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("语音通话")
                            }
                            Button(onClick = onMakeVideoCall, enabled = !state.isInCall) {
                                Icon(Icons.Default.Videocam, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("视频通话")
                            }
                        }
                        if (state.isInCall) {
                            DesktopCallControls(
                                isMuted = state.isMuted,
                                isInCall = state.isInCall,
                                onToggleMute = onToggleMute,
                                onHangup = onHangup
                            )
                        }
                        if (state.incomingCallId != null) {
                            Card(backgroundColor = Color(0xFFFFE0C2), shape = RoundedCornerShape(14.dp), elevation = 0.dp) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        if (state.videoEnabled) {
                                            "来自 ${state.incomingCaller} 的视频来电"
                                        } else {
                                            "来自 ${state.incomingCaller} 的语音来电"
                                        },
                                        color = Color(0xFF4A2400),
                                        style = MaterialTheme.typography.subtitle1.copy(fontWeight = FontWeight.Bold)
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(onClick = onAnswer) { Text("接听") }
                                        Button(onClick = onReject) { Text("拒绝") }
                                    }
                                }
                            }
                        }
                        Text(
                            "当前状态：${desktopCallStateLabel(state.callState)}",
                            color = Color(0xFF6B7270),
                            style = MaterialTheme.typography.caption
                        )
                        Text(
                            text = if (state.videoEnabled) {
                                when {
                                    !state.videoErrorMessage.isNullOrBlank() -> "视频失败：${state.videoErrorMessage}"
                                    state.videoStarting -> "视频启动中"
                                    state.videoReady -> "视频通话中"
                                    else -> "已协商视频"
                                }
                            } else {
                                "当前是语音通话模式"
                            },
                            color = Color(0xFF6B7270),
                            style = MaterialTheme.typography.caption
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopCallControls(
    isMuted: Boolean,
    isInCall: Boolean,
    onToggleMute: () -> Unit,
    onHangup: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(28.dp))
            .background(Color.Black.copy(alpha = 0.62f))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DesktopCallControlIcon(
            icon = if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
            label = if (isMuted) "取消静音" else "静音",
            active = isMuted,
            enabled = isInCall,
            onClick = onToggleMute
        )
        DesktopCallEndControl(label = "挂断", enabled = isInCall, onClick = onHangup)
    }
}

@Composable
private fun DesktopCallEndControl(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(if (enabled) Color(0xFFE53935) else Color.White.copy(alpha = 0.08f))
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.CallEnd, contentDescription = label, tint = Color.White)
        }
        Text(label, color = Color.White.copy(alpha = 0.88f), style = MaterialTheme.typography.caption)
    }
}

@Composable
private fun DesktopCallControlIcon(
    icon: ImageVector,
    label: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(
                    when {
                        !enabled -> Color.White.copy(alpha = 0.08f)
                        active -> Color.White
                        else -> Color.White.copy(alpha = 0.16f)
                    }
                )
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = if (active) Color.Black else Color.White)
        }
        Text(label, color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.caption)
    }
}

@Composable
private fun DesktopCallVideoPanel(
    remoteImage: BufferedImage?,
    localImage: BufferedImage?,
    localPreviewBounds: DesktopLocalPreviewBounds,
    modifier: Modifier,
    placeholder: String,
    onLocalPreviewMoved: (Int, Int) -> Unit
) {
    SwingPanel(
        modifier = modifier.background(Color.Black),
        factory = {
            DesktopCallVideoImagePanel(
                remoteImage = remoteImage,
                localImage = localImage,
                localPreviewBounds = localPreviewBounds,
                placeholder = placeholder,
                onLocalPreviewMoved = onLocalPreviewMoved
            )
        },
        update = { panel ->
            panel.updateLocalPreviewMoveHandler(onLocalPreviewMoved)
            if (panel.updateImages(remoteImage, localImage, localPreviewBounds, placeholder)) {
                panel.repaint()
            }
        }
    )
}

private fun pickFile(): File? {
    return runCatching {
        val dialog = FileDialog(null as Frame?, "Select file", FileDialog.LOAD).apply {
            isMultipleMode = false
        }
        dialog.isVisible = true
        selectedNativeDialogFile(dialog.directory, dialog.file)
    }.getOrNull()
}

internal fun selectedNativeDialogFile(directory: String?, file: String?): File? {
    if (file.isNullOrBlank()) return null
    return File(directory.orEmpty(), file)
}

private fun detectMime(file: File): String {
    return Files.probeContentType(file.toPath()) ?: "application/octet-stream"
}

private fun sendDesktopVoice(
    container: DesktopContainer,
    scope: kotlinx.coroutines.CoroutineScope,
    conversation: DesktopConversation,
    result: DesktopVoiceRecordingResult
) {
    scope.launch {
        if (conversation.conversationId.startsWith("group:")) {
            container.messagingService.sendGroupAttachment(
                groupId = conversation.conversationId.removePrefix("group:"),
                conversationId = conversation.conversationId,
                type = "AUDIO",
                file = result.file,
                mimeType = "audio/wav",
                durationMs = result.durationMs
            )
        } else {
            container.messagingService.sendAttachment(
                peerUserId = conversation.peerUserId,
                type = "AUDIO",
                file = result.file,
                mimeType = "audio/wav",
                durationMs = result.durationMs
            )
        }
    }
}

private fun desktopAppDir(): Path {
    val base = Path.of(System.getProperty("user.home"), ".sip0-desktop")
    Files.createDirectories(base)
    return base
}

private val monitorTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())

private fun formatMonitorTime(epochMillis: Long): String {
    if (epochMillis <= 0L) return "-"
    return monitorTimeFormatter.format(Instant.ofEpochMilli(epochMillis))
}

private fun messageStatusLabel(message: DesktopMessage): String {
    val status = when {
        message.readAt != null -> "READ"
        message.deliveredAt != null -> "DELIVERED"
        else -> "SENT"
    }
    return desktopMessageStatusLabel(status)
}
