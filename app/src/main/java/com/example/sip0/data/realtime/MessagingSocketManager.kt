package com.example.sip0.data.realtime

import com.example.sip0.app.ServerEndpointResolver
import com.example.sip0.app.session.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

enum class SocketConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED
}

class MessagingSocketManager(
    private val okHttpClient: OkHttpClient,
    private val sessionStore: SessionStore,
    private val parser: SocketEventParser,
    private val externalScope: CoroutineScope
) {
    companion object {
        private const val NORMAL_CLOSE_CODE = 1000
        private const val NORMAL_CLOSE_REASON = "Client disconnect"
    }

    private val _events = MutableSharedFlow<SocketDomainEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<SocketDomainEvent> = _events

    private val _connectionState = MutableStateFlow(SocketConnectionState.DISCONNECTED)
    val connectionState: StateFlow<SocketConnectionState> = _connectionState

    private var socket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null
    private var manualDisconnect = false

    fun connect() {
        if (_connectionState.value != SocketConnectionState.DISCONNECTED) return
        val snapshot = sessionStore.cached
        if (!snapshot.isLoggedIn) return

        manualDisconnect = false
        _connectionState.value = SocketConnectionState.CONNECTING
        val wsUrl = snapshot.wsUrl.ifBlank {
            ServerEndpointResolver.defaultWebSocketUrl(snapshot.serverHost)
        }
        val request = Request.Builder()
            .url(wsUrl)
            .apply {
                if (snapshot.accessToken.isNotBlank()) {
                    header("Authorization", "Bearer ${snapshot.accessToken}")
                }
            }
            .build()

        socket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _connectionState.value = SocketConnectionState.CONNECTED
                startHeartbeat(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val event = runCatching { parser.parse(text) }.getOrNull() ?: return
                externalScope.launch {
                    _events.emit(event)
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                cleanupSocket()
                if (!manualDisconnect) scheduleReconnect()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                cleanupSocket()
                if (!manualDisconnect) scheduleReconnect()
            }
        })
    }

    fun disconnect() {
        manualDisconnect = true
        reconnectJob?.cancel()
        closeSocketGracefully()
    }

    private fun startHeartbeat(webSocket: WebSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = externalScope.launch(Dispatchers.IO) {
            while (_connectionState.value == SocketConnectionState.CONNECTED) {
                delay(20_000)
                webSocket.send("""{"type":"ping"}""")
            }
        }
    }

    private fun closeSocketGracefully() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        val currentSocket = socket
        socket = null
        _connectionState.value = SocketConnectionState.DISCONNECTED
        currentSocket?.close(NORMAL_CLOSE_CODE, NORMAL_CLOSE_REASON)
    }

    private fun cleanupSocket() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        socket = null
        _connectionState.value = SocketConnectionState.DISCONNECTED
    }

    private fun scheduleReconnect() {
        if (reconnectJob?.isActive == true) return
        reconnectJob = externalScope.launch(Dispatchers.IO) {
            delay(5_000)
            if (!manualDisconnect && sessionStore.cached.isLoggedIn) {
                connect()
            }
        }
    }
}
