package com.example.sip0

import com.example.sip0.domain.service.directConversationId
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatIdsTest {
    @Test
    fun directConversationIdIsStableRegardlessOfOrder() {
        assertEquals(
            directConversationId("100", "101"),
            directConversationId("101", "100")
        )
    }
}
