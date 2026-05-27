package com.example.sip0.feature.friends

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun FriendsRoute(
    viewModel: FriendListViewModel,
    onOpenChat: (peerUserId: String, title: String) -> Unit,
    onAddFriend: () -> Unit,
    onOpenRequests: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(onClick = onAddFriend, modifier = Modifier.weight(1f)) {
                Text("Add Friend")
            }
            Button(onClick = onOpenRequests, modifier = Modifier.weight(1f)) {
                Text("Requests (${uiState.requests.size})")
            }
        }
        Button(
            onClick = viewModel::createGroupWithAllFriends,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            enabled = uiState.friends.isNotEmpty() && !uiState.isRefreshing
        ) {
            Text("Create Group With Friends")
        }
        uiState.errorMessage?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(top = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(uiState.friends) { friend ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenChat(friend.friendUserId, friend.alias ?: friend.displayName) }
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(friend.alias ?: friend.displayName, style = MaterialTheme.typography.titleMedium)
                        Text(friend.friendUserId, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
fun FriendRequestsScreen(
    viewModel: FriendListViewModel,
    onBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Button(onClick = onBack) {
            Text("Back")
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(top = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(uiState.requests) { request ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(request.peerDisplayName, style = MaterialTheme.typography.titleMedium)
                        Text(request.peerUserId, style = MaterialTheme.typography.bodyMedium)
                        Text(request.message.orEmpty(), style = MaterialTheme.typography.bodySmall)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { viewModel.accept(request.requestId) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Accept")
                            }
                            Button(
                                onClick = { viewModel.reject(request.requestId) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Reject")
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
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Button(onClick = onBack) {
            Text("Back")
        }
        OutlinedTextField(
            value = uiState.targetUserId,
            onValueChange = viewModel::onTargetUserChanged,
            label = { Text("Friend user ID") },
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
        )
        OutlinedTextField(
            value = uiState.greeting,
            onValueChange = viewModel::onGreetingChanged,
            label = { Text("Greeting") },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
        )
        Button(
            onClick = { viewModel.sendRequest(onSuccess = onBack) },
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            enabled = !uiState.isSubmitting
        ) {
            Text(if (uiState.isSubmitting) "Sending..." else "Send Request")
        }
        uiState.resultMessage?.let {
            Text(it, modifier = Modifier.padding(top = 12.dp))
        }
    }
}
