package com.example.sip0.messaging.client.core.api

import com.example.sip0.messaging.contract.CreateGroupCallRequest
import com.example.sip0.messaging.contract.CreateGroupRequest
import com.example.sip0.messaging.contract.GroupCallSessionDto
import com.example.sip0.messaging.contract.GroupDto
import com.example.sip0.messaging.contract.InviteGroupCallParticipantsRequest
import com.example.sip0.messaging.contract.JoinGroupCallRequest
import com.example.sip0.messaging.contract.MessageDto
import com.example.sip0.messaging.contract.SendGroupFileMessageRequest
import com.example.sip0.messaging.contract.SendGroupTextMessageRequest
import com.example.sip0.messaging.contract.UpdateGroupCallMediaStateRequest
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

interface GroupApi {
    @POST("v1/groups")
    suspend fun createGroup(@Body request: CreateGroupRequest): GroupDto

    @GET("v1/groups")
    suspend fun getGroups(): List<GroupDto>

    @GET("v1/groups/{groupId}")
    suspend fun getGroup(@Path("groupId") groupId: String): GroupDto

    @POST("v1/groups/{groupId}/messages/text")
    suspend fun sendText(
        @Path("groupId") groupId: String,
        @Body request: SendGroupTextMessageRequest
    ): MessageDto

    @POST("v1/groups/{groupId}/messages/file")
    suspend fun sendFile(
        @Path("groupId") groupId: String,
        @Body request: SendGroupFileMessageRequest
    ): MessageDto

    @POST("v1/groups/{groupId}/calls")
    suspend fun createCall(
        @Path("groupId") groupId: String,
        @Body request: CreateGroupCallRequest
    ): GroupCallSessionDto

    @GET("v1/groups/{groupId}/calls/active")
    suspend fun activeCall(@Path("groupId") groupId: String): GroupCallSessionDto

    @POST("v1/group-calls/{callId}/join")
    suspend fun joinCall(
        @Path("callId") callId: String,
        @Body request: JoinGroupCallRequest
    ): GroupCallSessionDto

    @POST("v1/group-calls/{callId}/reject")
    suspend fun rejectCall(@Path("callId") callId: String): GroupCallSessionDto

    @POST("v1/group-calls/{callId}/ringing")
    suspend fun ringingCall(@Path("callId") callId: String): GroupCallSessionDto

    @POST("v1/group-calls/{callId}/participants/invite")
    suspend fun inviteParticipants(
        @Path("callId") callId: String,
        @Body request: InviteGroupCallParticipantsRequest
    ): GroupCallSessionDto

    @POST("v1/group-calls/{callId}/ignore")
    suspend fun ignoreCall(@Path("callId") callId: String): GroupCallSessionDto

    @POST("v1/group-calls/{callId}/leave")
    suspend fun leaveCall(@Path("callId") callId: String): GroupCallSessionDto

    @POST("v1/group-calls/{callId}/end")
    suspend fun endCall(@Path("callId") callId: String): GroupCallSessionDto

    @POST("v1/group-calls/{callId}/media-state")
    suspend fun updateMediaState(
        @Path("callId") callId: String,
        @Body request: UpdateGroupCallMediaStateRequest
    ): GroupCallSessionDto
}
