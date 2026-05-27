package com.example.sip0.ui

import android.view.Surface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.VolumeMute
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.sip0.R
import com.example.sip0.call.CallState
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun AvatarCircle(
    name: String,
    modifier: Modifier = Modifier,
    backgroundColor: Color? = null,
    textColor: Color = Color.White
) {
    val initial = name.trim().take(1).uppercase()
    val bgColor = backgroundColor ?: remember(name) {
        val colors = listOf(
            Color(0xFF2E6B5E),
            Color(0xFF9E6B2E),
            Color(0xFF2E5B9E),
            Color(0xFF7E2E9E),
            Color(0xFF9E2E5B),
            Color(0xFF5B9E2E),
            Color(0xFF9E8B2E)
        )
        val index = (name.hashCode() and 0x7FFFFFFF) % colors.size
        colors[index]
    }
    Box(
        modifier = modifier
            .background(bgColor, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = textColor
        )
    }
}

@Composable
fun PulsingAvatar(
    name: String,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scale"
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 0.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "alpha"
    )

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(120.dp * pulseScale)
                .background(Color.White.copy(alpha = pulseAlpha), CircleShape)
        )
        AvatarCircle(
            name = name,
            modifier = Modifier.size(120.dp)
        )
    }
}

@Composable
fun DialScreen(
    username: String,
    serverIp: String,
    targetNumber: String,
    onTargetChange: (String) -> Unit,
    onCall: () -> Unit,
    onVideoCall: () -> Unit,
    onLogout: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = stringResource(R.string.call_logged_in_as, username),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = stringResource(R.string.call_server_ip, serverIp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(20.dp))

            OutlinedTextField(
                value = targetNumber,
                onValueChange = onTargetChange,
                label = { Text(stringResource(R.string.call_target_number)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(16.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onCall,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.call_audio))
                }
                Button(
                    onClick = onVideoCall,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.tertiary
                    )
                ) {
                    Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.call_video))
                }
            }
            Spacer(Modifier.height(12.dp))

            OutlinedButton(
                onClick = onLogout,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.call_logout))
            }
        }
    }
}

@Composable
fun OutgoingCallScreen(
    remoteUser: String,
    callState: CallState,
    isVideoCall: Boolean,
    onCancel: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F1E1B))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(Modifier.height(48.dp))
            
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (isVideoCall) "正在发起视频通话..." else "正在呼叫...",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.6f)
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = remoteUser,
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = when (callState) {
                        CallState.TRYING -> "正在呼叫对方..."
                        CallState.RINGING -> "对方已振铃..."
                        else -> "正在连接呼叫..."
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.8f)
                )
            }

            PulsingAvatar(name = remoteUser)

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = onCancel,
                    colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.size(76.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CallEnd,
                        contentDescription = "取消",
                        tint = Color.White,
                        modifier = Modifier.size(36.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text("取消", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(48.dp))
            }
        }
    }
}

@Composable
fun IncomingCallScreen(
    callerUser: String,
    isVideoCall: Boolean,
    onAnswer: () -> Unit,
    onReject: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F1E1B))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(Modifier.height(48.dp))

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (isVideoCall) "来电视频邀请" else "来电语音通话",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.6f)
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = callerUser,
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    textAlign = TextAlign.Center
                )
            }

            PulsingAvatar(name = callerUser)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 48.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = onReject,
                        colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.size(72.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CallEnd,
                            contentDescription = "拒绝",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("拒绝", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = onAnswer,
                        colors = IconButtonDefaults.iconButtonColors(containerColor = Color(0xFF4CAF50)),
                        modifier = Modifier.size(72.dp)
                    ) {
                        Icon(
                            imageVector = if (isVideoCall) Icons.Default.Videocam else Icons.Default.Call,
                            contentDescription = "接听",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("接听", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
fun InCallScreen(
    remoteUser: String,
    duration: String,
    isMuted: Boolean,
    isSpeaker: Boolean,
    onHangup: () -> Unit,
    onMute: () -> Unit,
    onSpeaker: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F1E1B))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(Modifier.height(48.dp))

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = remoteUser,
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "通话中",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.68f)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = duration,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            AvatarCircle(
                name = remoteUser,
                modifier = Modifier.size(140.dp)
            )

            CallControlPill(
                isMuted = isMuted,
                isSpeaker = isSpeaker,
                onMute = onMute,
                onSpeaker = onSpeaker,
                onHangup = onHangup,
                modifier = Modifier.padding(bottom = 48.dp)
            )
        }
    }
}

@Composable
private fun CallControlPill(
    isMuted: Boolean,
    isSpeaker: Boolean,
    onMute: () -> Unit,
    onSpeaker: () -> Unit,
    onHangup: () -> Unit,
    modifier: Modifier = Modifier,
    canSwitchCamera: Boolean = false,
    onSwitchCamera: (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(32.dp))
            .background(Color.Black.copy(alpha = 0.62f))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CallControlIcon(
            icon = if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
            contentDescription = if (isMuted) "麦克风已关闭" else "麦克风已开启",
            active = isMuted,
            onClick = onMute
        )
        CallControlIcon(
            icon = if (isSpeaker) Icons.Default.VolumeUp else Icons.Default.VolumeMute,
            contentDescription = if (isSpeaker) "扬声器已开启" else "听筒模式",
            active = isSpeaker,
            onClick = onSpeaker
        )
        if (onSwitchCamera != null) {
            CallControlIcon(
                icon = Icons.Default.Cameraswitch,
                contentDescription = "切换摄像头",
                enabled = canSwitchCamera,
                onClick = onSwitchCamera
            )
        }
        IconButton(
            onClick = onHangup,
            colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.size(58.dp)
        ) {
            Icon(
                imageVector = Icons.Default.CallEnd,
                contentDescription = "挂断",
                tint = Color.White,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
private fun CallControlIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    active: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = if (active) Color.White else Color.White.copy(alpha = 0.16f),
            contentColor = if (active) Color.Black else Color.White,
            disabledContainerColor = Color.White.copy(alpha = 0.08f),
            disabledContentColor = Color.White.copy(alpha = 0.36f)
        ),
        modifier = Modifier.size(52.dp)
    ) {
        Icon(icon, contentDescription = contentDescription)
    }
}

@Composable
fun VideoCallScreen(
    remoteUser: String,
    duration: String,
    isMuted: Boolean,
    isSpeaker: Boolean,
    videoStarting: Boolean,
    videoReady: Boolean,
    videoErrorMessage: String?,
    canSwitchCamera: Boolean,
    isLocalPreviewReady: Boolean,
    isRemoteVideoReady: Boolean,
    onHangup: () -> Unit,
    onMute: () -> Unit,
    onSpeaker: () -> Unit,
    onSwitchCamera: () -> Unit,
    onRemoteSurfaceAvailable: (Surface) -> Unit,
    onRemoteSurfaceDestroyed: () -> Unit,
    onLocalSurfaceAvailable: (Surface) -> Unit,
    onLocalSurfaceDestroyed: () -> Unit
) {
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var controlsVisible by remember { mutableStateOf(true) }
    var isDraggingPip by remember { mutableStateOf(false) }
    val controlsCanAutoHide = videoReady && isRemoteVideoReady && videoErrorMessage.isNullOrBlank()

    LaunchedEffect(controlsCanAutoHide, controlsVisible, isDraggingPip) {
        if (controlsCanAutoHide && controlsVisible && !isDraggingPip) {
            delay(4_000)
            if (!isDraggingPip) {
                controlsVisible = false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { containerSize = it }
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) {
                if (!isDraggingPip) {
                    controlsVisible = !controlsVisible
                }
            }
    ) {
        VideoSurface(
            modifier = Modifier.fillMaxSize(),
            onSurfaceAvailable = onRemoteSurfaceAvailable,
            onSurfaceDestroyed = onRemoteSurfaceDestroyed
        )

        if (!videoReady || !isRemoteVideoReady || videoStarting || !videoErrorMessage.isNullOrBlank()) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = when {
                        !videoErrorMessage.isNullOrBlank() -> stringResource(R.string.call_video_failed)
                        videoStarting -> stringResource(R.string.call_video_starting)
                        !isRemoteVideoReady -> stringResource(R.string.call_remote_video_pending)
                        else -> stringResource(R.string.call_video_status)
                    },
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium
                )
                if (!videoErrorMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = videoErrorMessage,
                        color = Color.White.copy(alpha = 0.9f),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        LocalPreviewPip(
            containerSize = containerSize,
            controlsVisible = controlsVisible,
            isLocalPreviewReady = isLocalPreviewReady,
            onLocalSurfaceAvailable = onLocalSurfaceAvailable,
            onLocalSurfaceDestroyed = onLocalSurfaceDestroyed,
            onDragStateChanged = { dragging -> isDraggingPip = dragging },
            onRevealControls = { controlsVisible = true }
        )

        AnimatedVisibility(
            visible = controlsVisible || !controlsCanAutoHide,
            enter = fadeIn(tween(160)) + slideInVertically { it / 3 },
            exit = fadeOut(tween(160)) + slideOutVertically { it / 3 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .zIndex(3f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, bottom = 42.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color.Black.copy(alpha = 0.48f))
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = remoteUser,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                    Text(
                        text = duration,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }
                CallControlPill(
                    isMuted = isMuted,
                    isSpeaker = isSpeaker,
                    onMute = onMute,
                    onSpeaker = onSpeaker,
                    onHangup = onHangup,
                    canSwitchCamera = canSwitchCamera,
                    onSwitchCamera = onSwitchCamera
                )
            }
        }
    }
}

@Composable
private fun LocalPreviewPip(
    containerSize: IntSize,
    controlsVisible: Boolean,
    isLocalPreviewReady: Boolean,
    onLocalSurfaceAvailable: (Surface) -> Unit,
    onLocalSurfaceDestroyed: () -> Unit,
    onDragStateChanged: (Boolean) -> Unit,
    onRevealControls: () -> Unit
) {
    var pipSize by remember { mutableStateOf(IntSize.Zero) }
    var pipCorner by remember { mutableStateOf(PipCorner.TopEnd) }
    var pipDragOffset by remember { mutableStateOf<PipPoint?>(null) }
    var isDragging by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val safeArea = with(density) {
        PipSafeArea(
            start = 16.dp.roundToPx(),
            top = 72.dp.roundToPx(),
            end = 16.dp.roundToPx(),
            bottom = if (controlsVisible) 180.dp.roundToPx() else 40.dp.roundToPx()
        )
    }
    val snappedPip = if (containerSize != IntSize.Zero && pipSize != IntSize.Zero) {
        pipOffsetForCorner(
            corner = pipCorner,
            containerWidth = containerSize.width,
            containerHeight = containerSize.height,
            pipWidth = pipSize.width,
            pipHeight = pipSize.height,
            safeArea = safeArea
        )
    } else {
        PipPoint(safeArea.end, safeArea.top)
    }
    val pipPoint = pipDragOffset ?: snappedPip
    val pipElevation by animateDpAsState(
        targetValue = if (isDragging) 12.dp else 4.dp,
        label = "pipElevation"
    )

    Box(
        modifier = Modifier
            .offset { IntOffset(pipPoint.x, pipPoint.y) }
            .width(108.dp)
            .height(148.dp)
            .onSizeChanged { pipSize = it }
            .zIndex(2f)
            .shadow(pipElevation, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black)
            .border(1.5.dp, Color.White.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
            .pointerInput(containerSize, pipSize, controlsVisible, pipCorner) {
                detectDragGestures(
                    onDragStart = {
                        isDragging = true
                        onDragStateChanged(true)
                        onRevealControls()
                        pipDragOffset = pipOffsetForCorner(
                            corner = pipCorner,
                            containerWidth = containerSize.width,
                            containerHeight = containerSize.height,
                            pipWidth = pipSize.width,
                            pipHeight = pipSize.height,
                            safeArea = safeArea
                        )
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val current = pipDragOffset ?: snappedPip
                        val maxX = (containerSize.width - pipSize.width - safeArea.end)
                            .coerceAtLeast(safeArea.start)
                        val maxY = (containerSize.height - safeArea.bottom - pipSize.height)
                            .coerceAtLeast(safeArea.top)
                        pipDragOffset = PipPoint(
                            x = (current.x + dragAmount.x.roundToInt()).coerceIn(safeArea.start, maxX),
                            y = (current.y + dragAmount.y.roundToInt()).coerceIn(safeArea.top, maxY)
                        )
                    },
                    onDragEnd = {
                        val current = pipDragOffset ?: snappedPip
                        pipCorner = nearestPipCorner(
                            draggedX = current.x,
                            draggedY = current.y,
                            containerWidth = containerSize.width,
                            containerHeight = containerSize.height,
                            pipWidth = pipSize.width,
                            pipHeight = pipSize.height,
                            safeArea = safeArea
                        )
                        pipDragOffset = null
                        isDragging = false
                        onDragStateChanged(false)
                    },
                    onDragCancel = {
                        pipDragOffset = null
                        isDragging = false
                        onDragStateChanged(false)
                    }
                )
            }
    ) {
        VideoSurface(
            modifier = Modifier.fillMaxSize(),
            onSurfaceAvailable = onLocalSurfaceAvailable,
            onSurfaceDestroyed = onLocalSurfaceDestroyed
        )
        if (!isLocalPreviewReady) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.call_local_preview_pending),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
