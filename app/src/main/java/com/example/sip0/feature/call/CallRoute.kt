package com.example.sip0.feature.call

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.sip0.R
import com.example.sip0.call.CallState
import com.example.sip0.call.CallType
import com.example.sip0.ui.DialScreen
import com.example.sip0.ui.GradientButton
import com.example.sip0.ui.brandHeroBrush
import com.example.sip0.ui.screenBackgroundBrush
import com.example.sip0.ui.InCallScreen
import com.example.sip0.ui.IncomingCallScreen
import com.example.sip0.ui.OutgoingCallScreen
import com.example.sip0.ui.VideoCallScreen
import com.example.sip0.ui.callStatusLabel

@Composable
fun CallHomeRoute(viewModel: CallViewModel) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val audioGranted = result[Manifest.permission.RECORD_AUDIO] == true
        val cameraGranted = result[Manifest.permission.CAMERA] ?: true
        if (audioGranted && cameraGranted) {
            pendingAction?.invoke()
        } else {
            Toast.makeText(context, context.getString(R.string.call_permission_denied), Toast.LENGTH_SHORT).show()
        }
        pendingAction = null
    }

    fun withCallPermissions(needCamera: Boolean, action: () -> Unit) {
        val permissions = mutableListOf<String>()
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissions += Manifest.permission.RECORD_AUDIO
        }
        if (needCamera && context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            permissions += Manifest.permission.CAMERA
        }
        if (permissions.isEmpty()) action()
        else {
            pendingAction = action
            launcher.launch(permissions.toTypedArray())
        }
    }

    if (!uiState.loggedIn) {
        LoginCard(
            username = uiState.username,
            password = uiState.password,
            serverIp = uiState.serverIp,
            status = uiState.status,
            onUsername = viewModel::onUsernameChanged,
            onPassword = viewModel::onPasswordChanged,
            onServerIp = viewModel::onServerIpChanged,
            onLogin = viewModel::login
        )
    } else {
        DialScreen(
            username = uiState.username,
            serverIp = uiState.serverIp,
            targetNumber = uiState.targetNumber,
            onTargetChange = viewModel::onTargetChanged,
            onCall = { withCallPermissions(false) { viewModel.makeCall(CallType.AUDIO_ONLY) } },
            onVideoCall = { withCallPermissions(true) { viewModel.makeCall(CallType.VIDEO) } },
            onLogout = viewModel::logout
        )
    }
}

@Composable
fun CallOverlay(viewModel: CallViewModel) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var pendingAnswer by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val audioGranted = result[Manifest.permission.RECORD_AUDIO] == true
        val cameraGranted = result[Manifest.permission.CAMERA] ?: true
        if (audioGranted && cameraGranted && pendingAnswer) {
            viewModel.answerIncomingCall()
        } else if (pendingAnswer) {
            Toast.makeText(context, context.getString(R.string.call_permission_denied), Toast.LENGTH_SHORT).show()
        }
        pendingAnswer = false
    }

    if (uiState.incomingCallId != null && uiState.callState == CallState.IDLE) {
        IncomingCallScreen(
            callerUser = uiState.incomingCaller,
            isVideoCall = uiState.callType == CallType.VIDEO,
            onAnswer = {
                pendingAnswer = true
                launcher.launch(
                    arrayOf(
                        Manifest.permission.RECORD_AUDIO,
                        Manifest.permission.CAMERA
                    )
                )
            },
            onReject = viewModel::rejectIncomingCall
        )
    } else if (uiState.callState == CallState.TRYING || uiState.callState == CallState.RINGING) {
        OutgoingCallScreen(
            remoteUser = uiState.remoteUser,
            callState = uiState.callState,
            isVideoCall = uiState.callType == CallType.VIDEO,
            onCancel = viewModel::hangup
        )
    } else if (uiState.callState == CallState.ESTABLISHED) {
        if (uiState.callType == CallType.VIDEO) {
            VideoCallScreen(
                remoteUser = uiState.remoteUser,
                duration = formatDuration(uiState.callDuration),
                isMuted = uiState.isMuted,
                isSpeaker = uiState.isSpeaker,
                videoStarting = uiState.videoStarting,
                videoReady = uiState.videoReady,
                videoErrorMessage = uiState.videoErrorMessage,
                canSwitchCamera = uiState.canSwitchCamera,
                isLocalPreviewReady = uiState.isLocalPreviewReady,
                isRemoteVideoReady = uiState.isRemoteVideoReady,
                onHangup = viewModel::hangup,
                onMute = viewModel::toggleMute,
                onSpeaker = viewModel::toggleSpeaker,
                onSwitchCamera = viewModel::switchCamera,
                onRemoteSurfaceAvailable = viewModel::onRemoteSurfaceAvailable,
                onRemoteSurfaceDestroyed = viewModel::onRemoteSurfaceDestroyed,
                onLocalSurfaceAvailable = viewModel::onLocalPreviewSurfaceAvailable,
                onLocalSurfaceDestroyed = viewModel::onLocalPreviewSurfaceDestroyed
            )
        } else {
            InCallScreen(
                remoteUser = uiState.remoteUser,
                duration = formatDuration(uiState.callDuration),
                isMuted = uiState.isMuted,
                isSpeaker = uiState.isSpeaker,
                onHangup = viewModel::hangup,
                onMute = viewModel::toggleMute,
                onSpeaker = viewModel::toggleSpeaker
            )
        }
    }
}

@Composable
private fun LoginCard(
    username: String,
    password: String,
    serverIp: String,
    status: String,
    onUsername: (String) -> Unit,
    onPassword: (String) -> Unit,
    onServerIp: (String) -> Unit,
    onLogin: () -> Unit
) {
    val canLogin = username.isNotBlank() && password.isNotBlank() && serverIp.isNotBlank()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(screenBackgroundBrush())
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .clip(RoundedCornerShape(28.dp)),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 10.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(brandHeroBrush())
                        .padding(horizontal = 26.dp, vertical = 30.dp),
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
                            imageVector = Icons.Default.Videocam,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(R.string.call_login_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            "\u8fde\u63a5\u5230 SIP \u4e0e\u6d88\u606f\u670d\u52a1",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = onUsername,
                        label = { Text(stringResource(R.string.call_username)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = onPassword,
                        label = { Text(stringResource(R.string.call_password)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = serverIp,
                        onValueChange = onServerIp,
                        label = { Text(stringResource(R.string.call_server)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "\u670d\u52a1\u5668\u7528\u4e8e SIP \u6ce8\u518c\uff0c\u6d88\u606f\u670d\u52a1\u4f1a\u81ea\u52a8\u4f7f\u7528\u540c\u4e00\u5730\u5740\u3002",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    GradientButton(
                        text = stringResource(R.string.call_login_action),
                        onClick = onLogin,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = canLogin
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            "\u5f53\u524d\u72b6\u6001",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(callStatusLabel(status), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

private fun formatDuration(seconds: Int): String {
    val minutes = seconds / 60
    val remainSeconds = seconds % 60
    return "%02d:%02d".format(minutes, remainSeconds)
}
