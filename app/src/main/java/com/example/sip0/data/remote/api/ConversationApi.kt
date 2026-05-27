package com.example.sip0.data.remote.api

import com.example.sip0.data.remote.dto.ConversationDto
import com.example.sip0.data.remote.dto.MessageDto
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface ConversationApi {
    @GET("v1/conversations")
    suspend fun getConversations(): List<ConversationDto>

    @GET("v1/conversations/{conversationId}/messages")
    suspend fun getMessages(
        @Path("conversationId") conversationId: String,
        @Query("cursor") cursor: String? = null
    ): List<MessageDto>
}
