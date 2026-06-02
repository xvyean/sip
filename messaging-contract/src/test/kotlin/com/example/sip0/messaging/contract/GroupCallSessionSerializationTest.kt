package com.example.sip0.messaging.contract

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Test

class GroupCallSessionSerializationTest {
    @Test
    fun groupCallSessionDoesNotSerializeExternalMediaJoinInfo() {
        val json = Json.encodeToString(
            GroupCallSessionDto(
                callId = "call-1",
                groupId = "group-1",
                conversationId = "group:group-1",
                groupTitle = "Group",
                initiatorUserId = "100",
                status = "ACTIVE",
                participants = emptyList(),
                createdAt = 1L,
                expiresAt = 2L
            )
        )

        assertFalse(json.contains("externalMedia"))
        assertFalse(json.contains("joinToken"))
    }
}
