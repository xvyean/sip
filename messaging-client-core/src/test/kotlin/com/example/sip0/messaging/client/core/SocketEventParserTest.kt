package com.example.sip0.messaging.client.core

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SocketEventParserTest {
    private val parser = SocketEventParser(
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    )

    @Test
    fun parsesGroupCallJoinEvent() {
        val raw = """
            {
              "type": "group_call_join",
              "seq": 31,
              "payload": {
                "callId": "call-1",
                "groupId": "group-1",
                "conversationId": "group:group-1",
                "groupTitle": "MVP group",
                "initiatorUserId": "100",
                "mediaType": "VIDEO",
                "status": "ACTIVE",
                "participants": [
                  {
                    "callId": "call-1",
                    "userId": "101",
                    "displayName": "101",
                    "state": "JOINED",
                    "endpoint": {
                      "userId": "101",
                      "ip": "10.0.0.101",
                      "audioPort": 42000,
                      "videoPort": 42002
                    },
                    "updatedAt": 123456
                  }
                ],
                "createdAt": 123456,
                "startedAt": 123456,
                "expiresAt": 223456
              }
            }
        """.trimIndent()

        val event = parser.parse(raw)
        assertTrue(event is SocketDomainEvent.GroupCallJoin)
        val call = (event as SocketDomainEvent.GroupCallJoin).payload
        assertEquals("call-1", call.callId)
        assertEquals("JOINED", call.participants.first().state)
        assertEquals(42002, call.participants.first().endpoint?.videoPort)
    }

    @Test
    fun parsesGroupCallIgnoreAndMediaUpdateEvents() {
        val ignored = groupCallEnvelope("group_call_ignore", "IGNORED")
        val mediaUpdate = groupCallEnvelope("group_call_media_update", "JOINED")

        val ignoreEvent = parser.parse(ignored)
        assertTrue(ignoreEvent is SocketDomainEvent.GroupCallIgnore)
        assertEquals("IGNORED", (ignoreEvent as SocketDomainEvent.GroupCallIgnore).payload.participants.first().state)

        val mediaEvent = parser.parse(mediaUpdate)
        assertTrue(mediaEvent is SocketDomainEvent.GroupCallMediaUpdate)
        assertEquals("JOINED", (mediaEvent as SocketDomainEvent.GroupCallMediaUpdate).payload.participants.first().state)
    }

    private fun groupCallEnvelope(type: String, participantState: String): String {
        return """
            {
              "type": "$type",
              "seq": 32,
              "payload": {
                "callId": "call-1",
                "groupId": "group-1",
                "conversationId": "group:group-1",
                "groupTitle": "MVP group",
                "initiatorUserId": "100",
                "mediaType": "VIDEO",
                "status": "ACTIVE",
                "participants": [
                  {
                    "callId": "call-1",
                    "userId": "101",
                    "displayName": "101",
                    "state": "$participantState",
                    "updatedAt": 123456
                  }
                ],
                "createdAt": 123456,
                "startedAt": 123456,
                "expiresAt": 223456
              }
            }
        """.trimIndent()
    }
}
