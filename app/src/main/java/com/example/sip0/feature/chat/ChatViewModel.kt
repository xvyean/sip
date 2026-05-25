package com.example.sip0.feature.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sip0.data.local.relation.MessageWithAttachment
import com.example.sip0.domain.model.AttachmentDraft
import com.example.sip0.domain.model.MessageType
import com.example.sip0.domain.service.FileTransferManager
import com.example.sip0.domain.service.MessageService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ChatUiState(
    val conversationId: String,
    val conversationType: String,
    val targetId: String,
    val title: String,
    val draftText: String = "",
    val messages: List<MessageWithAttachment> = emptyList(),
    val isSending: Boolean = false,
    val errorMessage: String? = null
)

class ChatViewModel(
    private val conversationId: String,
    private val conversationType: String,
    private val targetId: String,
    private val title: String,
    private val messageService: MessageService,
    private val fileTransferManager: FileTransferManager
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        ChatUiState(
            conversationId = conversationId,
            conversationType = conversationType,
            targetId = targetId,
            title = title
        )
    )
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            messageService.observeConversation(conversationId).collect { messages ->
                _uiState.value = _uiState.value.copy(messages = messages)
            }
        }
        viewModelScope.launch {
            runCatching {
                messageService.refreshMessages(conversationId)
                messageService.markConversationRead(conversationId)
            }.onFailure {
                _uiState.value = _uiState.value.copy(errorMessage = it.message)
            }
        }
    }

    fun onDraftChanged(value: String) {
        _uiState.value = _uiState.value.copy(draftText = value)
    }

    fun sendText() {
        val text = _uiState.value.draftText.trim()
        if (text.isBlank()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSending = true, errorMessage = null)
            runCatching {
                if (_uiState.value.conversationType == "GROUP") {
                    messageService.sendGroupText(
                        groupId = targetId,
                        conversationId = conversationId,
                        text = text
                    )
                } else {
                    messageService.sendText(targetId, text)
                }
            }
                .onSuccess {
                    _uiState.value = _uiState.value.copy(draftText = "", isSending = false)
                    messageService.markConversationRead(conversationId)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(isSending = false, errorMessage = it.message)
                }
        }
    }

    fun sendAttachment(type: MessageType, draft: AttachmentDraft) {
        viewModelScope.launch {
            runCatching {
                if (_uiState.value.conversationType == "GROUP") {
                    messageService.sendGroupAttachment(
                        groupId = targetId,
                        conversationId = conversationId,
                        type = type,
                        draft = draft
                    )
                } else {
                    messageService.sendAttachment(targetId, type, draft)
                }
            }
                .onFailure {
                    _uiState.value = _uiState.value.copy(errorMessage = it.message)
                }
        }
    }

    fun markRead() {
        viewModelScope.launch {
            messageService.markConversationRead(conversationId)
        }
    }

    fun downloadAttachment(ownerUserId: String, attachmentId: String) {
        fileTransferManager.enqueueDownload(ownerUserId, attachmentId)
    }
}
