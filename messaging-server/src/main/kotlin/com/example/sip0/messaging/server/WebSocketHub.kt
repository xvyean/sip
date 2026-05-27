package com.example.sip0.messaging.server

import com.example.sip0.messaging.contract.SocketEnvelopeDto
import io.ktor.websocket.Frame
import io.ktor.websocket.send
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

class WebSocketHub(
    private val json: Json
) {
    private val sockets =
        ConcurrentHashMap<String, CopyOnWriteArraySet<io.ktor.server.websocket.DefaultWebSocketServerSession>>()

    fun register(
        userId: String,
        session: io.ktor.server.websocket.DefaultWebSocketServerSession
    ) {
        sockets.computeIfAbsent(userId) { CopyOnWriteArraySet() }.add(session)
    }

    fun unregister(
        userId: String,
        session: io.ktor.server.websocket.DefaultWebSocketServerSession
    ) {
        sockets[userId]?.remove(session)
        if (sockets[userId]?.isEmpty() == true) {
            sockets.remove(userId)
        }
    }

    suspend fun publish(userId: String, envelope: SocketEnvelopeDto) {
        val sessions = sockets[userId]?.toList().orEmpty()
        val encoded = json.encodeToString(SocketEnvelopeDto.serializer(), envelope)
        sessions.forEach { session ->
            runCatching {
                session.send(Frame.Text(encoded))
            }.onFailure {
                unregister(userId, session)
            }
        }
    }

    suspend fun publishAll(events: List<DirectedSocketEvent>) {
        events.forEach { publish(it.ownerUserId, it.envelope) }
    }
}
