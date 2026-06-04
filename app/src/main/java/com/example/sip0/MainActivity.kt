package com.example.sip0

import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.Surface
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.sip0.app.AppViewModelFactory
import com.example.sip0.app.session.SessionViewModel
import com.example.sip0.feature.call.CallHomeRoute
import com.example.sip0.feature.call.CallOverlay
import com.example.sip0.feature.call.CallViewModel
import com.example.sip0.feature.chat.ChatScreenRoute
import com.example.sip0.feature.chat.ChatViewModel
import com.example.sip0.feature.chat.ConversationListViewModel
import com.example.sip0.feature.chat.ConversationsRoute
import com.example.sip0.feature.friends.AddFriendScreen
import com.example.sip0.feature.friends.AddFriendViewModel
import com.example.sip0.feature.friends.FriendListViewModel
import com.example.sip0.feature.friends.FriendRequestsScreen
import com.example.sip0.feature.friends.FriendsRoute
import com.example.sip0.feature.groupcall.groupVideoCallPermissionResultGranted
import com.example.sip0.feature.groupcall.groupVideoCallRuntimePermissions
import com.example.sip0.feature.groupcall.GroupCallOverlayBackAction
import com.example.sip0.feature.groupcall.GroupCallOverlayMode
import com.example.sip0.feature.groupcall.groupCallLeaveControlVisible
import com.example.sip0.feature.groupcall.groupCallMemberStatusListShouldScroll
import com.example.sip0.feature.groupcall.groupCallMinimizeControlEnabled
import com.example.sip0.feature.groupcall.groupCallOverlayBackAction
import com.example.sip0.feature.groupcall.groupCallOverlayMode
import com.example.sip0.feature.groupcall.groupCallRemoteGridColumns
import com.example.sip0.feature.groupcall.groupCallRemoteGridShouldScroll
import com.example.sip0.feature.groupcall.groupCallVideoGridDimensions
import com.example.sip0.feature.groupcall.groupCallSwitchCameraEnabled
import com.example.sip0.feature.groupcall.hasGroupVideoCallRuntimePermissions
import com.example.sip0.domain.model.MessageType
import com.example.sip0.domain.service.GroupCallUiState
import com.example.sip0.messaging.contract.GroupCallInviteCandidate
import com.example.sip0.messaging.contract.GroupCallParticipantDto
import com.example.sip0.messaging.contract.groupCallAdditionalInviteCandidates
import com.example.sip0.messaging.contract.groupCallInviteCandidates
import com.example.sip0.messaging.contract.selectedGroupCallInviteUserIds
import com.example.sip0.messaging.contract.setAllGroupCallInviteCandidatesSelected
import com.example.sip0.messaging.contract.toggleGroupCallInviteCandidate
import com.example.sip0.monitor.MessageMonitorSnapshot
import com.example.sip0.monitor.displayLabel
import com.example.sip0.ui.VideoScaleMode
import com.example.sip0.ui.VideoSurface
import com.example.sip0.ui.brandHeroBrush
import com.example.sip0.ui.groupCallParticipantTileLabel
import com.example.sip0.ui.theme.Sip0Theme
import com.example.sip0.ui.groupCallMemberRowLabel
import com.example.sip0.ui.groupCallMemberSummary
import com.example.sip0.ui.groupCallEntrySubtitle
import kotlinx.coroutines.launch
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import com.example.sip0.ui.AvatarCircle
import com.example.sip0.ui.PipCorner
import com.example.sip0.ui.PipPoint
import com.example.sip0.ui.PipSafeArea
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.example.sip0.ui.pipOffsetForCorner
import kotlin.math.roundToInt

private const val ROUTE_DIAL = "dial"
private const val ROUTE_CONVERSATIONS = "conversations"
private const val ROUTE_FRIENDS = "friends"
private const val ROUTE_MONITOR = "monitor"
private const val ROUTE_ADD_FRIEND = "add_friend"
private const val ROUTE_FRIEND_REQUESTS = "friend_requests"
private const val ROUTE_CHAT = "chat/{conversationId}/{conversationType}/{targetId}/{title}"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            Sip0Theme {
                Sip0App()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sip0App() {
    val context = LocalContext.current
    val app = context.applicationContext as Sip0Application
    val container = app.appContainer
    val callViewModel: CallViewModel = viewModel(
        factory = AppViewModelFactory { CallViewModel(context.applicationContext as Application) }
    )
    val sessionViewModel: SessionViewModel = viewModel(
        factory = AppViewModelFactory {
            SessionViewModel(
                sessionStore = container.sessionStore,
                socketManager = container.socketManager,
                messageService = container.messageService,
                messagingSessionManager = container.messagingSessionManager
            )
        }
    )

    val callUiState by callViewModel.uiState.collectAsState()
    val sessionUiState by sessionViewModel.uiState.collectAsState()
    val groupCallState by container.groupCallCoordinator.state.collectAsState()
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val messagingEnabled = sessionUiState.session.isLoggedIn
    var pendingGroupVideoCallAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingGroupCallInviteSelection by remember {
        mutableStateOf<PendingGroupCallInviteSelection?>(null)
    }
    val groupVideoPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val action = pendingGroupVideoCallAction
        if (action != null && groupVideoCallPermissionResultGranted(result)) {
            action()
        } else if (action != null) {
            Toast.makeText(context, context.getString(R.string.call_permission_denied), Toast.LENGTH_SHORT).show()
        }
        pendingGroupVideoCallAction = null
    }

    fun withGroupVideoCallPermissions(action: () -> Unit) {
        val granted = hasGroupVideoCallRuntimePermissions { permission ->
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        }
        if (granted) {
            action()
        } else {
            pendingGroupVideoCallAction = action
            groupVideoPermissionLauncher.launch(groupVideoCallRuntimePermissions.toTypedArray())
        }
    }

    if (!callUiState.loggedIn) {
        Box(modifier = Modifier.fillMaxSize()) {
            CallHomeRoute(callViewModel)
        }
        return
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_DIAL

    Scaffold(
        topBar = {
            Box(modifier = Modifier.background(brandHeroBrush())) {
                TopAppBar(
                    title = {
                        Text(
                            when {
                                currentRoute.startsWith("chat/") -> "Chat"
                                currentRoute == ROUTE_CONVERSATIONS -> "Messages"
                                currentRoute == ROUTE_FRIENDS -> "Friends"
                                currentRoute == ROUTE_MONITOR -> "Monitor"
                                else -> "SIP 0"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        titleContentColor = Color.White
                    )
                )
            }
        },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                listOf(
                    ROUTE_DIAL to "拨号",
                    ROUTE_CONVERSATIONS to "会话",
                    ROUTE_FRIENDS to "好友",
                    ROUTE_MONITOR to "监控"
                ).forEach { (route, label) ->
                    val navIcon = when (route) {
                        ROUTE_DIAL -> Icons.Default.Phone
                        ROUTE_CONVERSATIONS -> Icons.Default.Chat
                        ROUTE_FRIENDS -> Icons.Default.People
                        else -> Icons.Default.MonitorHeart
                    }
                    NavigationBarItem(
                        selected = currentRoute == route,
                        enabled = true,
                        onClick = {
                            navController.navigate(route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(imageVector = navIcon, contentDescription = label) },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            NavHost(
                navController = navController,
                startDestination = ROUTE_DIAL
            ) {
                composable(ROUTE_DIAL) {
                    CallHomeRoute(callViewModel)
                }
                composable(ROUTE_CONVERSATIONS) {
                    if (!messagingEnabled) {
                        MessagingUnavailableScreen(
                            status = callUiState.status,
                            onRetry = callViewModel::retryMessagingSession
                        )
                    } else {
                        val vm: ConversationListViewModel = viewModel(
                            factory = AppViewModelFactory {
                                ConversationListViewModel(container.messageService)
                            }
                        )
                        ConversationsRoute(
                            viewModel = vm,
                            onOpenChat = { conversationId, conversationType, targetId, title ->
                                navController.navigate(
                                    "chat/$conversationId/$conversationType/$targetId/${Uri.encode(title)}"
                                )
                            }
                        )
                    }
                }
                composable(ROUTE_FRIENDS) {
                    if (!messagingEnabled) {
                        MessagingUnavailableScreen(
                            status = callUiState.status,
                            onRetry = callViewModel::retryMessagingSession
                        )
                    } else {
                        val vm: FriendListViewModel = viewModel(
                            factory = AppViewModelFactory {
                                FriendListViewModel(container.friendManager, container.messageService)
                            }
                        )
                        FriendsRoute(
                            viewModel = vm,
                            onOpenChat = { peerUserId, title ->
                                val conversationId = com.example.sip0.domain.service.directConversationId(
                                    sessionUiState.session.sipUserId,
                                    peerUserId
                                )
                                navController.navigate("chat/$conversationId/DIRECT/$peerUserId/${Uri.encode(title)}")
                            },
                            onAddFriend = { navController.navigate(ROUTE_ADD_FRIEND) },
                            onOpenRequests = { navController.navigate(ROUTE_FRIEND_REQUESTS) },
                            onStartGroupCall = { groupName, memberIds ->
                                if (memberIds.isNotEmpty()) {
                                    withGroupVideoCallPermissions {
                                        scope.launch {
                                            val groupId = runCatching {
                                                withContext(Dispatchers.IO) {
                                                    container.messageService.createGroup(groupName, memberIds)
                                                }
                                            }.getOrNull()
                                            if (!groupId.isNullOrBlank()) {
                                                container.applicationScope.launch {
                                                    container.groupCallCoordinator.startCall(groupId, memberIds)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
                composable(ROUTE_MONITOR) {
                    MonitorRoute(
                        snapshot = container.messageMonitor.snapshot.collectAsState().value,
                        onReset = container.messageMonitor::reset
                    )
                }
                composable(ROUTE_ADD_FRIEND) {
                    if (!messagingEnabled) {
                        MessagingUnavailableScreen(
                            status = callUiState.status,
                            onRetry = callViewModel::retryMessagingSession
                        )
                    } else {
                        val vm: AddFriendViewModel = viewModel(
                            factory = AppViewModelFactory { AddFriendViewModel(container.friendManager) }
                        )
                        AddFriendScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
                composable(ROUTE_FRIEND_REQUESTS) {
                    if (!messagingEnabled) {
                        MessagingUnavailableScreen(
                            status = callUiState.status,
                            onRetry = callViewModel::retryMessagingSession
                        )
                    } else {
                        val vm: FriendListViewModel = viewModel(
                            factory = AppViewModelFactory {
                                FriendListViewModel(container.friendManager, container.messageService)
                            }
                        )
                        FriendRequestsScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
                composable(
                    route = ROUTE_CHAT,
                    arguments = listOf(
                        navArgument("conversationId") { type = NavType.StringType },
                        navArgument("conversationType") { type = NavType.StringType },
                        navArgument("targetId") { type = NavType.StringType },
                        navArgument("title") { type = NavType.StringType }
                    )
                ) { entry ->
                    if (!messagingEnabled) {
                        MessagingUnavailableScreen(
                            status = callUiState.status,
                            onRetry = callViewModel::retryMessagingSession
                        )
                    } else {
                        val conversationId = entry.arguments?.getString("conversationId").orEmpty()
                        val conversationType = entry.arguments?.getString("conversationType").orEmpty()
                        val targetId = entry.arguments?.getString("targetId").orEmpty()
                        val title = entry.arguments?.getString("title").orEmpty()
                        val vm: ChatViewModel = viewModel(
                            factory = AppViewModelFactory {
                                ChatViewModel(
                                    conversationId = conversationId,
                                    conversationType = conversationType,
                                    targetId = targetId,
                                    title = title,
                                    messageService = container.messageService,
                                    fileTransferManager = container.fileTransferManager
                                )
                            }
                        )
                        ChatScreenRoute(
                            viewModel = vm,
                            ownerUserId = sessionUiState.session.sipUserId,
                            isCallBusy = callUiState.callState != com.example.sip0.call.CallState.IDLE,
                            groupCallState = groupCallState,
                            onRefreshActiveGroupCall = {
                                container.applicationScope.launch {
                                    container.groupCallCoordinator.refreshActiveCall(targetId)
                                }
                            },
                            onStartGroupCall = {
                                withGroupVideoCallPermissions {
                                    scope.launch {
                                        val candidates = runCatching {
                                            withContext(Dispatchers.IO) {
                                                groupCallInviteCandidates(
                                                    members = container.groupApi.getGroup(targetId).members,
                                                    selfUserId = sessionUiState.session.sipUserId
                                                )
                                            }
                                        }.getOrNull()
                                        if (candidates == null) {
                                            container.applicationScope.launch {
                                                container.groupCallCoordinator.startCall(targetId)
                                            }
                                        } else {
                                            pendingGroupCallInviteSelection = PendingGroupCallInviteSelection(
                                                groupId = targetId,
                                                candidates = candidates,
                                                action = PendingGroupCallInviteAction.START_CALL
                                            )
                                        }
                                    }
                                }
                            },
                            onJoinGroupCall = {
                                withGroupVideoCallPermissions {
                                    container.applicationScope.launch {
                                        container.groupCallCoordinator.refreshActiveCall(targetId)
                                        container.groupCallCoordinator.joinCall()
                                    }
                                }
                            },
                            onRestoreGroupCall = container.groupCallCoordinator::restoreCall,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }

            CallOverlay(callViewModel)
            GroupCallOverlay(
                state = groupCallState,
                onJoin = {
                    withGroupVideoCallPermissions {
                        container.applicationScope.launch { container.groupCallCoordinator.joinCall() }
                    }
                },
                onReject = {
                    container.applicationScope.launch { container.groupCallCoordinator.rejectCall() }
                },
                onIgnore = container.groupCallCoordinator::ignoreInvite,
                onLeave = {
                    container.applicationScope.launch { container.groupCallCoordinator.leaveCall() }
                },
                onToggleMic = container.groupCallCoordinator::toggleMic,
                onToggleCamera = container.groupCallCoordinator::toggleCamera,
                onSwitchCamera = container.groupCallCoordinator::switchCamera,
                onInviteMissing = {
                    val session = groupCallState.session
                    if (session == null) {
                        container.applicationScope.launch {
                            container.groupCallCoordinator.inviteMissingParticipants()
                        }
                    } else {
                        scope.launch {
                            val candidates = runCatching {
                                withContext(Dispatchers.IO) {
                                    groupCallAdditionalInviteCandidates(
                                        members = container.groupApi.getGroup(session.groupId).members,
                                        session = session,
                                        selfUserId = sessionUiState.session.sipUserId
                                    )
                                }
                            }.getOrNull()
                            if (candidates == null) {
                                container.applicationScope.launch {
                                    container.groupCallCoordinator.inviteMissingParticipants()
                                }
                            } else {
                                pendingGroupCallInviteSelection = PendingGroupCallInviteSelection(
                                    groupId = session.groupId,
                                    candidates = candidates,
                                    action = PendingGroupCallInviteAction.INVITE_MORE
                                )
                            }
                        }
                    }
                },
                onMinimize = container.groupCallCoordinator::minimizeCall,
                onRestore = container.groupCallCoordinator::restoreCall,
                onRemoteSurfaceAvailable = { userId, surface ->
                    container.groupCallCoordinator.onRemoteSurfaceAvailable(userId, surface)
                },
                onRemoteSurfaceDestroyed = { userId ->
                    container.groupCallCoordinator.onRemoteSurfaceDestroyed(userId)
                },
                onLocalPreviewSurfaceAvailable = container.groupCallCoordinator::onLocalPreviewSurfaceAvailable,
                onLocalPreviewSurfaceDestroyed = container.groupCallCoordinator::onLocalPreviewSurfaceDestroyed
            )
            pendingGroupCallInviteSelection?.let { selection ->
                GroupCallInviteSelectorDialog(
                    candidates = selection.candidates,
                    title = selection.action.title,
                    confirmLabel = selection.action.confirmLabel,
                    onCandidatesChange = { candidates ->
                        pendingGroupCallInviteSelection = selection.copy(candidates = candidates)
                    },
                    onConfirm = {
                        val invitedUserIds = selectedGroupCallInviteUserIds(selection.candidates)
                        pendingGroupCallInviteSelection = null
                        container.applicationScope.launch {
                            when (selection.action) {
                                PendingGroupCallInviteAction.START_CALL ->
                                    container.groupCallCoordinator.startCall(selection.groupId, invitedUserIds)
                                PendingGroupCallInviteAction.INVITE_MORE ->
                                    container.groupCallCoordinator.inviteParticipants(invitedUserIds)
                            }
                        }
                    },
                    onDismiss = {
                        pendingGroupCallInviteSelection = null
                    }
                )
            }
        }
    }
}

private data class PendingGroupCallInviteSelection(
    val groupId: String,
    val candidates: List<GroupCallInviteCandidate>,
    val action: PendingGroupCallInviteAction
)

private enum class PendingGroupCallInviteAction(
    val title: String,
    val confirmLabel: String
) {
    START_CALL(title = "选择邀请成员", confirmLabel = "发起"),
    INVITE_MORE(title = "邀请更多成员", confirmLabel = "邀请")
}

@Composable
private fun GroupCallInviteSelectorDialog(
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
                    .heightIn(max = 420.dp)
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
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    ) {
                        candidates.forEach { candidate ->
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
private fun GroupCallOverlay(
    state: GroupCallUiState,
    onJoin: () -> Unit,
    onReject: () -> Unit,
    onIgnore: () -> Unit,
    onLeave: () -> Unit,
    onToggleMic: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    onInviteMissing: () -> Unit,
    onMinimize: () -> Unit,
    onRestore: () -> Unit,
    onRemoteSurfaceAvailable: (String, Surface) -> Unit,
    onRemoteSurfaceDestroyed: (String) -> Unit,
    onLocalPreviewSurfaceAvailable: (Surface) -> Unit,
    onLocalPreviewSurfaceDestroyed: () -> Unit
) {
    val overlayMode = groupCallOverlayMode(
        roomUiState = state.roomUiState,
        hasSession = state.session != null
    )
    val canMinimize = groupCallMinimizeControlEnabled(state.inCall)
    val backAction = groupCallOverlayBackAction(overlayMode, canMinimize = canMinimize)
    BackHandler(enabled = backAction != GroupCallOverlayBackAction.NONE) {
        when (backAction) {
            GroupCallOverlayBackAction.DISMISS_INVITE -> onIgnore()
            GroupCallOverlayBackAction.MINIMIZE_CALL -> onMinimize()
            GroupCallOverlayBackAction.NONE -> Unit
        }
    }

    when (overlayMode) {
        GroupCallOverlayMode.HIDDEN -> return
        GroupCallOverlayMode.INVITE -> {
            val session = state.session ?: return
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(28.dp),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .background(Color(0xFF0F1E1B))
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        AvatarCircle(
                            name = session.groupTitle,
                            modifier = Modifier.size(72.dp)
                        )
                        
                        Text(
                            text = "${session.groupTitle} 群视频通话",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                        
                        Text(
                            text = "来自成员: ${session.initiatorUserId}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.7f)
                        )
                        
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Button(
                                onClick = onReject,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("拒绝")
                            }
                            
                            Button(
                                onClick = onIgnore,
                                colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.2f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("稍后", color = Color.White)
                            }
                            
                            Button(
                                onClick = onJoin,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1.5f)
                            ) {
                                Text("接听")
                            }
                        }
                    }
                }
            }
        }
        GroupCallOverlayMode.MINIMIZED -> {
            val session = state.session ?: return
            val memberStates = session.participants.map { it.state }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                contentAlignment = Alignment.BottomEnd
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF10231F))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AvatarCircle(name = session.groupTitle, modifier = Modifier.size(42.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "群视频通话中",
                                color = Color.White,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = groupCallEntrySubtitle(memberStates),
                                color = Color.White.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Button(
                            onClick = onRestore,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                        ) {
                            Text("恢复")
                        }
                        if (groupCallLeaveControlVisible(overlayMode, state.inCall)) {
                            IconButton(
                                onClick = onLeave,
                                colors = IconButtonDefaults.iconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.error
                                ),
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CallEnd,
                                    contentDescription = "退出通话",
                                    tint = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
        GroupCallOverlayMode.FULLSCREEN -> Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            val session = state.session
            if (session == null) {
                GroupCallSessionlessFullscreen(status = state.status)
                return@Box
            }
            GroupCallFullscreenVideoRoom(
                state = state,
                canMinimize = canMinimize,
                showLeave = groupCallLeaveControlVisible(overlayMode, state.inCall),
                onToggleMic = onToggleMic,
                onToggleCamera = onToggleCamera,
                onSwitchCamera = onSwitchCamera,
                onInviteMissing = onInviteMissing,
                onMinimize = onMinimize,
                onLeave = onLeave,
                onRemoteSurfaceAvailable = onRemoteSurfaceAvailable,
                onRemoteSurfaceDestroyed = onRemoteSurfaceDestroyed,
                onLocalPreviewSurfaceAvailable = onLocalPreviewSurfaceAvailable,
                onLocalPreviewSurfaceDestroyed = onLocalPreviewSurfaceDestroyed
            )
            return@Box
            val remoteParticipants = session.participants.filter { participant ->
                participant.userId != state.selfUserId
            }
            if (remoteParticipants.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("等待其他成员加入...", color = Color.White)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(groupCallRemoteGridColumns(remoteParticipants.size)),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = if (groupCallRemoteGridShouldScroll(remoteParticipants.size)) 280.dp else 220.dp)
                ) {
                    items(remoteParticipants, key = { participant -> participant.userId }) { participant ->
                        val hasMediaPeer = participant.userId in state.mediaPeerUserIds
                        val isRemoteReady = participant.userId in state.remoteVideoReadyUserIds
                        val shouldShowVideoSurface = participant.state.equals("JOINED", ignoreCase = true) &&
                            participant.cameraEnabled &&
                            hasMediaPeer
                        val tileLabel = groupCallParticipantTileLabel(
                            displayName = participant.displayName,
                            state = participant.state,
                            cameraEnabled = participant.cameraEnabled,
                            hasMediaPeer = hasMediaPeer,
                            isRemoteVideoReady = isRemoteReady
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .background(Color.Black)
                        ) {
                            if (shouldShowVideoSurface) {
                                VideoSurface(
                                    modifier = Modifier.fillMaxSize(),
                                    onSurfaceAvailable = { surface ->
                                        onRemoteSurfaceAvailable(participant.userId, surface)
                                    },
                                    onSurfaceDestroyed = { onRemoteSurfaceDestroyed(participant.userId) }
                                )
                            }
                            if (!shouldShowVideoSurface || !isRemoteReady) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        AvatarCircle(
                                            name = participant.displayName,
                                            modifier = Modifier.size(58.dp)
                                        )
                                        Text(tileLabel, color = Color.White, textAlign = TextAlign.Center)
                                    }
                                }
                            }
                            if (shouldShowVideoSurface && isRemoteReady) {
                                Text(
                                    text = tileLabel,
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(10.dp)
                                        .background(
                                            Color.Black.copy(alpha = 0.5f),
                                            RoundedCornerShape(12.dp)
                                        )
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (!state.videoReady || !state.isRemoteVideoReady || state.videoStarting) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = when {
                            state.videoStarting -> "视频启动中"
                            state.mediaPeerUserId == null -> "等待其他成员"
                            !state.isRemoteVideoReady -> "正在获取对方视频"
                            else -> "群视频通话"
                        },
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (state.status.isNotBlank()) {
                        Text(
                            text = state.status,
                            color = Color.White.copy(alpha = 0.86f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            if (canMinimize) {
                Button(
                    onClick = onMinimize,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(top = 44.dp, start = 16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.18f)),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("最小化", color = Color.White)
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 226.dp)
                    .width(100.dp)
                    .height(140.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black)
                    .border(1.5.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            ) {
                VideoSurface(
                    modifier = Modifier.fillMaxSize(),
                    onSurfaceAvailable = onLocalPreviewSurfaceAvailable,
                    onSurfaceDestroyed = onLocalPreviewSurfaceDestroyed
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, bottom = 48.dp)
                    .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(24.dp))
                    .padding(vertical = 16.dp, horizontal = 24.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "${session.groupTitle} 群视频通话",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = state.status,
                        color = Color.White.copy(alpha = 0.86f),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = groupCallMemberSummary(session.participants.map { it.state }),
                        color = Color.White.copy(alpha = 0.65f),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center
                    )
                    GroupCallMemberStatusList(session.participants)
                    
                    Spacer(Modifier.height(4.dp))
                    
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onToggleMic,
                            modifier = Modifier.size(48.dp),
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = if (!state.micEnabled) Color.White else Color.White.copy(alpha = 0.18f)
                            )
                        ) {
                            Icon(
                                imageVector = if (!state.micEnabled) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = "静音",
                                tint = if (!state.micEnabled) Color.Black else Color.White
                            )
                        }

                        IconButton(
                            onClick = onToggleCamera,
                            modifier = Modifier.size(48.dp),
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = if (!state.cameraEnabled) Color.White else Color.White.copy(alpha = 0.18f)
                            )
                        ) {
                            Icon(
                                imageVector = if (!state.cameraEnabled) Icons.Default.VideocamOff else Icons.Default.Videocam,
                                contentDescription = "摄像头",
                                tint = if (!state.cameraEnabled) Color.Black else Color.White
                            )
                        }

                        if (groupCallSwitchCameraEnabled(state.inCall, state.cameraEnabled)) {
                            IconButton(
                                onClick = onSwitchCamera,
                                modifier = Modifier.size(48.dp),
                                colors = IconButtonDefaults.iconButtonColors(
                                    containerColor = Color.White.copy(alpha = 0.18f)
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Cameraswitch,
                                    contentDescription = "切换摄像头",
                                    tint = Color.White
                                )
                            }
                        }

                        if (state.inCall) {
                            IconButton(
                                onClick = onInviteMissing,
                                modifier = Modifier.size(48.dp),
                                colors = IconButtonDefaults.iconButtonColors(
                                    containerColor = Color.White.copy(alpha = 0.18f)
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.People,
                                    contentDescription = "邀请更多成员",
                                    tint = Color.White
                                )
                            }
                        }
                    }
                    if (groupCallLeaveControlVisible(overlayMode, state.inCall)) {
                        GroupCallLeaveButton(
                            onClick = onLeave,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupCallFullscreenVideoRoom(
    state: GroupCallUiState,
    canMinimize: Boolean,
    showLeave: Boolean,
    onToggleMic: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    onInviteMissing: () -> Unit,
    onMinimize: () -> Unit,
    onLeave: () -> Unit,
    onRemoteSurfaceAvailable: (String, Surface) -> Unit,
    onRemoteSurfaceDestroyed: (String) -> Unit,
    onLocalPreviewSurfaceAvailable: (Surface) -> Unit,
    onLocalPreviewSurfaceDestroyed: () -> Unit
) {
    val session = state.session ?: return
    val remoteParticipants = session.participants.filter { participant ->
        participant.userId != state.selfUserId
    }
    val waitingForRemote = remoteParticipants.isEmpty() || state.mediaPeerUserIds.isEmpty()

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (remoteParticipants.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "等待其他成员加入",
                    color = Color.White.copy(alpha = 0.86f),
                    style = MaterialTheme.typography.titleMedium
                )
            }
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 72.dp, bottom = 104.dp, start = 8.dp, end = 8.dp)
            ) {
                val tileGap = 6.dp
                val (columns, rows) = groupCallVideoGridDimensions(
                    count = remoteParticipants.size,
                    areaAspect = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 1f
                )
                val tileWidth = (maxWidth - tileGap * (columns - 1)) / columns
                val tileHeight = (maxHeight - tileGap * (rows - 1)) / rows
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(tileGap, Alignment.CenterVertically)
                ) {
                    remoteParticipants.chunked(columns).forEach { rowParticipants ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(tileGap, Alignment.CenterHorizontally)
                        ) {
                            rowParticipants.forEach { participant ->
                                // Stable identity per participant so a camera toggle on one
                                // tile never disposes/recreates another tile's video Surface
                                // (which would tear down that peer's decoder). This mirrors the
                                // keyed LazyVerticalGrid the working build used.
                                key(participant.userId) {
                                    GroupCallRemoteTile(
                                        participant = participant,
                                        state = state,
                                        modifier = Modifier.size(width = tileWidth, height = tileHeight),
                                        onRemoteSurfaceAvailable = onRemoteSurfaceAvailable,
                                        onRemoteSurfaceDestroyed = onRemoteSurfaceDestroyed
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 42.dp, start = 12.dp, end = 12.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black.copy(alpha = 0.42f))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = session.groupTitle,
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = groupCallMemberSummary(session.participants.map { it.state }),
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (canMinimize) {
                TextButton(onClick = onMinimize, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                    Text("最小化", color = Color.White)
                }
            }
        }

        if (waitingForRemote || state.videoStarting) {
            Text(
                text = when {
                    state.videoStarting -> "视频启动中"
                    waitingForRemote -> "等待成员视频"
                    else -> state.status.ifBlank { "群视频通话" }
                },
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.46f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }

        GroupCallLocalPreviewPip(
            onLocalPreviewSurfaceAvailable = onLocalPreviewSurfaceAvailable,
            onLocalPreviewSurfaceDestroyed = onLocalPreviewSurfaceDestroyed
        )

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 30.dp)
                .clip(RoundedCornerShape(32.dp))
                .background(Color.Black.copy(alpha = 0.58f))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GroupCallRoundControlButton(
                icon = if (state.micEnabled) Icons.Default.Mic else Icons.Default.MicOff,
                contentDescription = if (state.micEnabled) "静音" else "取消静音",
                active = !state.micEnabled,
                onClick = onToggleMic
            )
            GroupCallRoundControlButton(
                icon = if (state.cameraEnabled) Icons.Default.Videocam else Icons.Default.VideocamOff,
                contentDescription = if (state.cameraEnabled) "关闭摄像头" else "开启摄像头",
                active = !state.cameraEnabled,
                onClick = onToggleCamera
            )
            if (groupCallSwitchCameraEnabled(state.inCall, state.cameraEnabled)) {
                GroupCallRoundControlButton(
                    icon = Icons.Default.Cameraswitch,
                    contentDescription = "切换摄像头",
                    onClick = onSwitchCamera
                )
            }
            if (state.inCall) {
                GroupCallRoundControlButton(
                    icon = Icons.Default.People,
                    contentDescription = "邀请成员",
                    onClick = onInviteMissing
                )
            }
            if (showLeave) {
                GroupCallRoundControlButton(
                    icon = Icons.Default.CallEnd,
                    contentDescription = "退出通话",
                    danger = true,
                    onClick = onLeave
                )
            }
        }
    }
}

@Composable
private fun GroupCallRemoteTile(
    participant: GroupCallParticipantDto,
    state: GroupCallUiState,
    modifier: Modifier,
    onRemoteSurfaceAvailable: (String, Surface) -> Unit,
    onRemoteSurfaceDestroyed: (String) -> Unit
) {
    val hasMediaPeer = participant.userId in state.mediaPeerUserIds
    val isRemoteReady = participant.userId in state.remoteVideoReadyUserIds
    val shouldShowVideoSurface = participant.state.equals("JOINED", ignoreCase = true) &&
        participant.cameraEnabled &&
        hasMediaPeer
    val tileLabel = groupCallParticipantTileLabel(
        displayName = participant.displayName,
        state = participant.state,
        cameraEnabled = participant.cameraEnabled,
        hasMediaPeer = hasMediaPeer,
        isRemoteVideoReady = isRemoteReady
    )
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF111716))
    ) {
        if (shouldShowVideoSurface) {
            VideoSurface(
                modifier = Modifier.fillMaxSize(),
                scaleMode = VideoScaleMode.FILL,
                onSurfaceAvailable = { surface ->
                    onRemoteSurfaceAvailable(participant.userId, surface)
                },
                onSurfaceDestroyed = { onRemoteSurfaceDestroyed(participant.userId) }
            )
        }
        if (!shouldShowVideoSurface || !isRemoteReady) {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AvatarCircle(
                    name = participant.displayName,
                    modifier = Modifier.size(50.dp)
                )
                Text(
                    text = tileLabel,
                    color = Color.White.copy(alpha = 0.88f),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            Text(
                text = tileLabel,
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.42f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 9.dp, vertical = 5.dp)
            )
        }
    }
}

@Composable
private fun GroupCallRoundControlButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val backgroundColor = when {
        danger -> MaterialTheme.colorScheme.error
        active -> Color.White
        else -> Color.White.copy(alpha = 0.18f)
    }
    val iconColor = if (active && !danger) Color.Black else Color.White
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(48.dp).clip(CircleShape),
        colors = IconButtonDefaults.iconButtonColors(containerColor = backgroundColor)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconColor
        )
    }
}

@Composable
private fun GroupCallLocalPreviewPip(
    onLocalPreviewSurfaceAvailable: (Surface) -> Unit,
    onLocalPreviewSurfaceDestroyed: () -> Unit
) {
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var pipSize by remember { mutableStateOf(IntSize.Zero) }
    var pipPoint by remember { mutableStateOf<PipPoint?>(null) }
    var isDragging by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val safeArea = with(density) {
        PipSafeArea(
            start = 12.dp.roundToPx(),
            top = 92.dp.roundToPx(),
            end = 12.dp.roundToPx(),
            bottom = 104.dp.roundToPx()
        )
    }
    val defaultPip = if (containerSize != IntSize.Zero && pipSize != IntSize.Zero) {
        pipOffsetForCorner(
            corner = PipCorner.TopEnd,
            containerWidth = containerSize.width,
            containerHeight = containerSize.height,
            pipWidth = pipSize.width,
            pipHeight = pipSize.height,
            safeArea = safeArea
        )
    } else {
        PipPoint(safeArea.end, safeArea.top)
    }
    val visiblePip = coerceGroupPipPoint(
        point = pipPoint ?: defaultPip,
        containerSize = containerSize,
        pipSize = pipSize,
        safeArea = safeArea
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .zIndex(2f)
    ) {
        Box(
            modifier = Modifier
                .offset { IntOffset(visiblePip.x, visiblePip.y) }
                .width(82.dp)
                .height(112.dp)
                .onSizeChanged { pipSize = it }
                .shadow(if (isDragging) 12.dp else 4.dp, RoundedCornerShape(10.dp))
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Black)
                .border(1.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                .pointerInput(containerSize, pipSize) {
                    detectDragGestures(
                        onDragStart = {
                            isDragging = true
                            pipPoint = visiblePip
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val current = pipPoint ?: visiblePip
                            pipPoint = coerceGroupPipPoint(
                                point = PipPoint(
                                    x = current.x + dragAmount.x.roundToInt(),
                                    y = current.y + dragAmount.y.roundToInt()
                                ),
                                containerSize = containerSize,
                                pipSize = pipSize,
                                safeArea = safeArea
                            )
                        },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false }
                    )
                }
        ) {
            VideoSurface(
                modifier = Modifier.fillMaxSize(),
                scaleMode = VideoScaleMode.FILL,
                onSurfaceAvailable = onLocalPreviewSurfaceAvailable,
                onSurfaceDestroyed = onLocalPreviewSurfaceDestroyed
            )
        }
    }
}

private fun coerceGroupPipPoint(
    point: PipPoint,
    containerSize: IntSize,
    pipSize: IntSize,
    safeArea: PipSafeArea
): PipPoint {
    if (containerSize == IntSize.Zero || pipSize == IntSize.Zero) return point
    val minX = safeArea.start.coerceAtLeast(0)
    val minY = safeArea.top.coerceAtLeast(0)
    val maxX = (containerSize.width - pipSize.width - safeArea.end).coerceAtLeast(minX)
    val maxY = (containerSize.height - pipSize.height - safeArea.bottom).coerceAtLeast(minY)
    return PipPoint(
        x = point.x.coerceIn(minX, maxX),
        y = point.y.coerceIn(minY, maxY)
    )
}

@Composable
private fun GroupCallLeaveButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
    ) {
        Icon(
            imageVector = Icons.Default.CallEnd,
            contentDescription = null,
            tint = Color.White
        )
        Spacer(Modifier.width(8.dp))
        Text("退出通话", color = Color.White)
    }
}

@Composable
private fun GroupCallSessionlessFullscreen(status: String) {
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Column(
            modifier = Modifier.align(Alignment.Center).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "群视频通话准备中",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = status.ifBlank { "正在连接通话房间" },
                color = Color.White.copy(alpha = 0.76f),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun GroupCallMemberStatusList(participants: List<GroupCallParticipantDto>) {
    val scrollable = groupCallMemberStatusListShouldScroll(participants.size)
    val listModifier = if (scrollable) {
        Modifier
            .fillMaxWidth()
            .heightIn(max = 148.dp)
            .verticalScroll(rememberScrollState())
    } else {
        Modifier.fillMaxWidth()
    }
    Column(
        modifier = listModifier,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        participants.forEach { participant ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = groupCallMemberRowLabel(
                        displayName = participant.displayName,
                        state = participant.state,
                        micEnabled = participant.micEnabled,
                        cameraEnabled = participant.cameraEnabled
                    ),
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun MonitorRoute(
    snapshot: MessageMonitorSnapshot,
    onReset: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("\u6d88\u606f\u76d1\u63a7", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Button(onClick = onReset) {
                Text("\u6e05\u7a7a")
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MonitorTotalCard(label = "\u53d1\u9001", value = snapshot.totalSent, modifier = Modifier.weight(1f))
            MonitorTotalCard(label = "\u63a5\u6536", value = snapshot.totalReceived, modifier = Modifier.weight(1f))
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("\u6d88\u606f\u7c7b\u578b", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (snapshot.totalSent == 0 && snapshot.totalReceived == 0) {
                    Text("\u6682\u65e0\u6d88\u606f\u7edf\u8ba1", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "\u53d1\u9001\u548c\u63a5\u6536\u6d88\u606f\u540e\uff0c\u8fd9\u91cc\u4f1a\u663e\u793a\u7c7b\u578b\u5206\u5e03\u3002",
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    TypeCountHeader()
                    MessageType.entries.forEach { type ->
                        TypeCountRow(
                            type = type,
                            sent = snapshot.sentByType.getValue(type),
                            received = snapshot.receivedByType.getValue(type)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MonitorTotalCard(label: String, value: Int, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(value.toString(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun TypeCountHeader() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text("\u7c7b\u578b", fontWeight = FontWeight.SemiBold)
        Text("\u53d1\u9001 / \u63a5\u6536", fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun TypeCountRow(
    type: MessageType,
    sent: Int,
    received: Int
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(type.displayLabel())
        Text("$sent / $received")
    }
}

@Composable
private fun MessagingUnavailableScreen(
    status: String,
    onRetry: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Messaging backend is unavailable. SIP calling is still available on the Dial page.")
            Text("Status: $status")
            Button(onClick = onRetry) {
                Text("Retry Messaging")
            }
        }
    }
}
