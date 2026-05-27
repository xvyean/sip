package com.example.sip0.messaging.client.core.api

import com.example.sip0.messaging.contract.AuthSessionRequest
import com.example.sip0.messaging.contract.AuthSessionResponse
import retrofit2.http.Body
import retrofit2.http.POST

interface AuthApi {
    @POST("v1/auth/session")
    suspend fun createSession(@Body request: AuthSessionRequest): AuthSessionResponse
}
