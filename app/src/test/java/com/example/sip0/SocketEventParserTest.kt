package com.example.sip0

import com.example.sip0.data.realtime.SocketDomainEvent
import com.example.sip0.data.realtime.SocketEventParser
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SocketEventParserTest {
    private val parser = SocketEventParser(
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    )

    @Test
    fun parsesIncomingMessageEvent() {
        val raw = """
            {
              "type": "message.created",
              "seq": 12,
              "payload": {
                "messageId": "srv-1",
                "clientMessageId": "cli-1",
                "conversationId": "dm:100:101",
                "senderUserId": "101",
                "receiverUserId": "100",
                "type": "TEXT",
                "textBody": "hello",
                "createdAt": 123456,
                "deliveredAt": null,
                "readAt": null,
                "seq": 12
              }
            }
        """.trimIndent()

        val event = parser.parse(raw)
        assertTrue(event is SocketDomainEvent.MessageCreated)
        val message = (event as SocketDomainEvent.MessageCreated).payload
        assertEquals("srv-1", message.messageId)
        assertEquals("hello", message.textBody)
    }

    @Test
    fun parsesGroupCallInviteEvent() {
        val raw = """
            {
              "type": "group_call_invite",
              "seq": 30,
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
                    "userId": "100",
                    "displayName": "100",
                    "state": "JOINED",
                    "endpoint": {
                      "userId": "100",
                      "ip": "10.0.0.100",
                      "audioPort": 41000,
                      "videoPort": 41002
                    },
                    "updatedAt": 123456
                  },
                  {
                    "callId": "call-1",
                    "userId": "101",
                    "displayName": "101",
                    "state": "INVITED",
                    "updatedAt": 123457
                  }
                ],
                "createdAt": 123456,
                "startedAt": 123456,
                "expiresAt": 223456
              }
            }
        """.trimIndent()

        val event = parser.parse(raw)
        assertTrue(event is SocketDomainEvent.GroupCallInvite)
        val call = (event as SocketDomainEvent.GroupCallInvite).payload
        assertEquals("call-1", call.callId)
        assertEquals("group-1", call.groupId)
        assertEquals("INVITED", call.participants.first { it.userId == "101" }.state)
    }
}
