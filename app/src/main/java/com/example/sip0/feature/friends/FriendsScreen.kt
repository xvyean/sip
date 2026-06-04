package com.example.sip0.feature.friends

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.sip0.data.local.entity.FriendEntity
import com.example.sip0.ui.BrandGreenGradient
import com.example.sip0.ui.BrandOrangeGradient
import com.example.sip0.ui.GradientButton

@Composable
fun FriendsRoute(
    viewModel: FriendListViewModel,
    onOpenChat: (peerUserId: String, title: String) -> Unit,
    onAddFriend: () -> Unit,
    onOpenRequests: () -> Unit,
    onStartGroupCall: (groupName: String, memberIds: List<String>) -> Unit = { _, _ -> }
) {
    val uiState by viewModel.uiState.collectAsState()
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("\u597d\u53cb", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onAddFriend, modifier = Modifier.weight(1f), enabled = !uiState.isRefreshing) {
                Text("\u6dfb\u52a0\u597d\u53cb")
            }
            Button(onClick = onOpenRequests, modifier = Modifier.weight(1f), enabled = !uiState.isRefreshing) {
                Text("\u597d\u53cb\u8bf7\u6c42 ${uiState.requests.size}")
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GradientButton(
                text = "\u521b\u5efa\u7fa4\u804a",
                onClick = { viewModel.openCreateGroup(CreateGroupMode.CHAT) },
                modifier = Modifier.weight(1f),
                enabled = uiState.friends.isNotEmpty() && !uiState.isRefreshing,
                gradient = BrandGreenGradient
            )
            GradientButton(
                text = "\u53d1\u8d77\u7fa4\u804a\u901a\u8bdd",
                onClick = { viewModel.openCreateGroup(CreateGroupMode.CALL) },
                modifier = Modifier.weight(1f),
                enabled = uiState.friends.isNotEmpty() && !uiState.isRefreshing,
                gradient = BrandOrangeGradient
            )
        }
        uiState.errorMessage?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error)
        }
        if (uiState.friends.isEmpty()) {
            EmptyState(
                title = "\u8fd8\u6ca1\u6709\u597d\u53cb",
                subtitle = "\u6dfb\u52a0\u597d\u53cb\u540e\uff0c\u53ef\u4ee5\u4ece\u8fd9\u91cc\u5feb\u901f\u53d1\u8d77\u804a\u5929\u6216\u521b\u5efa\u7fa4\u804a\u3002"
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(uiState.friends) { friend ->
                    val title = friend.alias ?: friend.displayName
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenChat(friend.friendUserId, title) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            InitialAvatar(title)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(title, style = MaterialTheme.typography.titleMedium)
                                Text(friend.friendUserId, style = MaterialTheme.typography.bodyMedium)
                            }
                            Text(
                                "\u804a\u5929",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }

    uiState.createGroup?.let { dialog ->
        CreateGroupDialog(
            friends = uiState.friends,
            state = dialog,
            onToggleMember = viewModel::toggleGroupMember,
            onNameChange = viewModel::onGroupNameChanged,
            onConfirm = {
                when (dialog.mode) {
                    CreateGroupMode.CHAT -> viewModel.confirmCreateGroup()
                    CreateGroupMode.CALL -> {
                        val name = viewModel.resolveGroupName(dialog)
                        val memberIds = dialog.selectedMemberIds.toList()
                        viewModel.dismissCreateGroup()
                        onStartGroupCall(name, memberIds)
                    }
                }
            },
            onDismiss = viewModel::dismissCreateGroup
        )
    }
}

@Composable
private fun CreateGroupDialog(
    friends: List<FriendEntity>,
    state: CreateGroupUiState,
    onToggleMember: (String) -> Unit,
    onNameChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val isCall = state.mode == CreateGroupMode.CALL
    AlertDialog(
        onDismissRequest = { if (!state.isSubmitting) onDismiss() },
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                if (isCall) "发起群聊通话" else "创建群聊",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = state.groupName,
                    onValueChange = onNameChange,
                    label = { Text("群名称（可选）") },
                    singleLine = true,
                    enabled = !state.isSubmitting,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "选择成员 · 已选 ${state.selectedMemberIds.size} 人",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(friends) { friend ->
                        val name = friend.alias ?: friend.displayName
                        val checked = friend.friendUserId in state.selectedMemberIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !state.isSubmitting) {
                                    onToggleMember(friend.friendUserId)
                                }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { onToggleMember(friend.friendUserId) },
                                enabled = !state.isSubmitting
                            )
                            InitialAvatar(name)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    friend.friendUserId,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = state.canConfirm) {
                Text(
                    when {
                        state.isSubmitting -> "创建中..."
                        isCall -> "发起通话"
                        else -> "创建"
                    }
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.isSubmitting) {
                Text("取消")
            }
        }
    )
}

@Composable
fun FriendRequestsScreen(
    viewModel: FriendListViewModel,
    onBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(onClick = onBack) {
            Text("\u8fd4\u56de")
        }
        Text("\u597d\u53cb\u8bf7\u6c42", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        uiState.errorMessage?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error)
        }
        if (uiState.requests.isEmpty()) {
            EmptyState(
                title = "\u6682\u65e0\u597d\u53cb\u8bf7\u6c42",
                subtitle = "\u65b0\u7684\u597d\u53cb\u7533\u8bf7\u4f1a\u663e\u793a\u5728\u8fd9\u91cc\u3002"
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(uiState.requests) { request ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                InitialAvatar(request.peerDisplayName)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(request.peerDisplayName, style = MaterialTheme.typography.titleMedium)
                                    Text(request.peerUserId, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            if (!request.message.isNullOrBlank()) {
                                Text("\u7559\u8a00\uff1a${request.message}", style = MaterialTheme.typography.bodySmall)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { viewModel.accept(request.requestId) },
                                    modifier = Modifier.weight(1f),
                                    enabled = !uiState.isRefreshing
                                ) {
                                    Text("\u63a5\u53d7")
                                }
                                Button(
                                    onClick = { viewModel.reject(request.requestId) },
                                    modifier = Modifier.weight(1f),
                                    enabled = !uiState.isRefreshing
                                ) {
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

@Composable
fun AddFriendScreen(
    viewModel: AddFriendViewModel,
    onBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val canSubmit = uiState.targetUserId.isNotBlank() && !uiState.isSubmitting
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(onClick = onBack) {
            Text("\u8fd4\u56de")
        }
        Text("\u6dfb\u52a0\u597d\u53cb", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = uiState.targetUserId,
            onValueChange = viewModel::onTargetUserChanged,
            label = { Text("\u597d\u53cb SIP \u7528\u6237 ID") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        OutlinedTextField(
            value = uiState.greeting,
            onValueChange = viewModel::onGreetingChanged,
            label = { Text("\u7533\u8bf7\u7559\u8a00") },
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = { viewModel.sendRequest(onSuccess = onBack) },
            modifier = Modifier.fillMaxWidth(),
            enabled = canSubmit
        ) {
            Text(if (uiState.isSubmitting) "\u53d1\u9001\u4e2d..." else "\u53d1\u9001\u597d\u53cb\u7533\u8bf7")
        }
        if (uiState.targetUserId.isBlank()) {
            Text("\u8bf7\u8f93\u5165\u5bf9\u65b9\u7684 SIP \u7528\u6237 ID\u3002", style = MaterialTheme.typography.bodySmall)
        }
        uiState.resultMessage?.let {
            Text(it)
        }
    }
}

@Composable
private fun InitialAvatar(label: String) {
    val initial = label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Text(initial, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun EmptyState(title: String, subtitle: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(6.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
