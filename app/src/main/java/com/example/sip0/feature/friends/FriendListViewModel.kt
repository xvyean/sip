package com.example.sip0.feature.friends

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sip0.data.local.entity.FriendEntity
import com.example.sip0.data.local.entity.FriendRequestEntity
import com.example.sip0.domain.service.FriendManager
import com.example.sip0.domain.service.MessageService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class FriendListUiState(
    val friends: List<FriendEntity> = emptyList(),
    val requests: List<FriendRequestEntity> = emptyList(),
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null
)

class FriendListViewModel(
    private val friendManager: FriendManager,
    private val messageService: MessageService? = null
) : ViewModel() {
    private val _uiState = MutableStateFlow(FriendListUiState())
    val uiState: StateFlow<FriendListUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                friendManager.observeFriends(),
                friendManager.observeRequests()
            ) { friends, requests ->
                _uiState.value.copy(
                    friends = friends,
                    requests = requests,
                    isRefreshing = false
                )
            }.collect { _uiState.value = it }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isRefreshing = true, errorMessage = null)
            runCatching { friendManager.refreshAll() }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        isRefreshing = false,
                        errorMessage = it.message
                    )
                }
        }
    }

    fun accept(requestId: String) {
        viewModelScope.launch {
            runCatching { friendManager.acceptRequest(requestId) }
                .onFailure { _uiState.value = _uiState.value.copy(errorMessage = it.message) }
        }
    }

    fun reject(requestId: String) {
        viewModelScope.launch {
            runCatching { friendManager.rejectRequest(requestId) }
                .onFailure { _uiState.value = _uiState.value.copy(errorMessage = it.message) }
        }
    }

    fun createGroupWithAllFriends() {
        val friends = _uiState.value.friends
        if (friends.isEmpty()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isRefreshing = true, errorMessage = null)
            val groupName = friends.joinToString(prefix = "Group: ", limit = 3) { it.alias ?: it.displayName }
            runCatching {
                messageService?.createGroup(
                    name = groupName,
                    memberUserIds = friends.map { it.friendUserId }
                )
                friendManager.refreshAll()
            }.onSuccess {
                _uiState.value = _uiState.value.copy(isRefreshing = false)
            }.onFailure {
                _uiState.value = _uiState.value.copy(isRefreshing = false, errorMessage = it.message)
            }
        }
    }
}
