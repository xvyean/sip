package com.example.sip0.app.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sip0.data.realtime.SocketConnectionState
import com.example.sip0.domain.service.MessageService
import com.example.sip0.domain.service.MessagingSessionManager
import com.example.sip0.data.realtime.MessagingSocketManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class SessionUiState(
    val session: SessionSnapshot = SessionSnapshot(),
    val connectionState: SocketConnectionState = SocketConnectionState.DISCONNECTED,
    val unreadCount: Int = 0
)

class SessionViewModel(
    private val sessionStore: SessionStore,
    private val socketManager: MessagingSocketManager,
    private val messageService: MessageService,
    private val messagingSessionManager: MessagingSessionManager
) : ViewModel() {
    private val _uiState = MutableStateFlow(SessionUiState())
    val uiState: StateFlow<SessionUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                sessionStore.session,
                socketManager.connectionState,
                messageService.observeUnreadCount()
            ) { session, connection, unread ->
                SessionUiState(session = session, connectionState = connection, unreadCount = unread)
            }.collect { _uiState.value = it }
        }
    }

    fun logoutAsync() {
        viewModelScope.launch {
            messagingSessionManager.logout()
        }
    }
}
