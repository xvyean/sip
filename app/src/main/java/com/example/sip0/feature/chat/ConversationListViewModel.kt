package com.example.sip0.feature.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sip0.data.local.entity.ConversationEntity
import com.example.sip0.domain.service.MessageService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ConversationListUiState(
    val conversations: List<ConversationEntity> = emptyList(),
    val unreadCount: Int = 0,
    val errorMessage: String? = null
)

class ConversationListViewModel(
    private val messageService: MessageService
) : ViewModel() {
    private val _uiState = MutableStateFlow(ConversationListUiState())
    val uiState: StateFlow<ConversationListUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            messageService.observeConversationSummaries().collect { conversations ->
                _uiState.value = _uiState.value.copy(
                    conversations = conversations,
                    unreadCount = conversations.sumOf { it.unreadCount }
                )
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            runCatching { messageService.refreshConversations() }
                .onFailure { _uiState.value = _uiState.value.copy(errorMessage = it.message) }
        }
    }
}
