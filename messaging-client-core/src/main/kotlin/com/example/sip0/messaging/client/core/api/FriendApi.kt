package com.example.sip0.messaging.client.core.api

import com.example.sip0.messaging.contract.ApiAckDto
import com.example.sip0.messaging.contract.FriendDto
import com.example.sip0.messaging.contract.FriendRequestDto
import com.example.sip0.messaging.contract.SendFriendRequestRequest
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

interface FriendApi {
    @GET("v1/friends")
    suspend fun getFriends(): List<FriendDto>

    @GET("v1/friends/requests")
    suspend fun getFriendRequests(): List<FriendRequestDto>

    @POST("v1/friends/requests")
    suspend fun sendFriendRequest(@Body request: SendFriendRequestRequest): ApiAckDto

    @POST("v1/friends/requests/{requestId}/accept")
    suspend fun acceptRequest(@Path("requestId") requestId: String): ApiAckDto

    @POST("v1/friends/requests/{requestId}/reject")
    suspend fun rejectRequest(@Path("requestId") requestId: String): ApiAckDto
}
