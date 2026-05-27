package com.example.sip0.messaging.client.core.api

import com.example.sip0.messaging.contract.ApiAckDto
import com.example.sip0.messaging.contract.MarkReadRequest
import com.example.sip0.messaging.contract.MessageDto
import com.example.sip0.messaging.contract.SendFileMessageRequest
import com.example.sip0.messaging.contract.SendTextMessageRequest
import com.example.sip0.messaging.contract.SyncResponse
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

interface MessageApi {
    @POST("v1/messages/text")
    suspend fun sendText(@Body request: SendTextMessageRequest): MessageDto

    @POST("v1/messages/file")
    suspend fun sendFile(@Body request: SendFileMessageRequest): MessageDto

    @POST("v1/messages/read")
    suspend fun markRead(@Body request: MarkReadRequest): ApiAckDto

    @GET("v1/sync")
    suspend fun sync(@Query("sinceSeq") sinceSeq: Long): SyncResponse
}
