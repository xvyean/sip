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
    val errorMessage: String? = null,
    val createGroup: CreateGroupUiState? = null
)

enum class CreateGroupMode { CHAT, CALL }

data class CreateGroupUiState(
    val mode: CreateGroupMode = CreateGroupMode.CHAT,
    val groupName: String = "",
    val selectedMemberIds: Set<String> = emptySet(),
    val isSubmitting: Boolean = false
) {
    val canConfirm: Boolean get() = selectedMemberIds.isNotEmpty() && !isSubmitting
}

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

    fun openCreateGroup(mode: CreateGroupMode = CreateGroupMode.CHAT) {
        if (_uiState.value.friends.isEmpty()) return
        _uiState.value = _uiState.value.copy(
            createGroup = CreateGroupUiState(mode = mode),
            errorMessage = null
        )
    }

    /** Resolves the group name to use, falling back to a name derived from the chosen members. */
    fun resolveGroupName(dialog: CreateGroupUiState): String {
        val selectedFriends = _uiState.value.friends.filter { it.friendUserId in dialog.selectedMemberIds }
        return dialog.groupName.trim().ifBlank {
            selectedFriends.joinToString(limit = 3) { it.alias ?: it.displayName }
        }
    }

    fun dismissCreateGroup() {
        _uiState.value = _uiState.value.copy(createGroup = null)
    }

    fun onGroupNameChanged(name: String) {
        val current = _uiState.value.createGroup ?: return
        _uiState.value = _uiState.value.copy(createGroup = current.copy(groupName = name))
    }

    fun toggleGroupMember(friendUserId: String) {
        val current = _uiState.value.createGroup ?: return
        val updated = current.selectedMemberIds.toMutableSet().apply {
            if (!add(friendUserId)) remove(friendUserId)
        }
        _uiState.value = _uiState.value.copy(createGroup = current.copy(selectedMemberIds = updated))
    }

    fun confirmCreateGroup() {
        val state = _uiState.value
        val dialog = state.createGroup ?: return
        val selectedIds = dialog.selectedMemberIds
        if (selectedIds.isEmpty() || dialog.isSubmitting) return
        val selectedFriends = state.friends.filter { it.friendUserId in selectedIds }
        if (selectedFriends.isEmpty()) return
        val groupName = dialog.groupName.trim().ifBlank {
            selectedFriends.joinToString(limit = 3) { it.alias ?: it.displayName }
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                createGroup = dialog.copy(isSubmitting = true),
                errorMessage = null
            )
            runCatching {
                messageService?.createGroup(
                    name = groupName,
                    memberUserIds = selectedFriends.map { it.friendUserId }
                )
                friendManager.refreshAll()
            }.onSuccess {
                _uiState.value = _uiState.value.copy(createGroup = null)
            }.onFailure {
                _uiState.value = _uiState.value.copy(
                    createGroup = _uiState.value.createGroup?.copy(isSubmitting = false),
                    errorMessage = it.message
                )
            }
        }
    }
}
