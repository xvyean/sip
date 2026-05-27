package com.example.sip0.feature.friends

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sip0.domain.service.FriendManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AddFriendUiState(
    val targetUserId: String = "",
    val greeting: String = "",
    val isSubmitting: Boolean = false,
    val resultMessage: String? = null
)

class AddFriendViewModel(
    private val friendManager: FriendManager
) : ViewModel() {
    private val _uiState = MutableStateFlow(AddFriendUiState())
    val uiState: StateFlow<AddFriendUiState> = _uiState.asStateFlow()

    fun onTargetUserChanged(value: String) {
        _uiState.value = _uiState.value.copy(targetUserId = value)
    }

    fun onGreetingChanged(value: String) {
        _uiState.value = _uiState.value.copy(greeting = value)
    }

    fun sendRequest(onSuccess: () -> Unit = {}) {
        val state = _uiState.value
        if (state.targetUserId.isBlank()) return
        viewModelScope.launch {
            _uiState.value = state.copy(isSubmitting = true, resultMessage = null)
            runCatching {
                friendManager.sendFriendRequest(state.targetUserId.trim(), state.greeting.trim().ifBlank { null })
            }.onSuccess {
                _uiState.value = AddFriendUiState(resultMessage = "Friend request sent")
                onSuccess()
            }.onFailure {
                _uiState.value = state.copy(isSubmitting = false, resultMessage = it.message)
            }
        }
    }
}
