package com.example.sip0.data.remote.api

import com.example.sip0.data.remote.dto.CreateGroupCallRequest
import com.example.sip0.data.remote.dto.CreateGroupRequest
import com.example.sip0.data.remote.dto.GroupCallSessionDto
import com.example.sip0.data.remote.dto.GroupDto
import com.example.sip0.data.remote.dto.InviteGroupCallParticipantsRequest
import com.example.sip0.data.remote.dto.JoinGroupCallRequest
import com.example.sip0.data.remote.dto.MessageDto
import com.example.sip0.data.remote.dto.SendGroupFileMessageRequest
import com.example.sip0.data.remote.dto.SendGroupTextMessageRequest
import com.example.sip0.data.remote.dto.UpdateGroupCallMediaStateRequest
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
