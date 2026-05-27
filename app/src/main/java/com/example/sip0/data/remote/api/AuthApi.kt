package com.example.sip0.data.remote.api

import com.example.sip0.data.remote.dto.AuthSessionRequest
import com.example.sip0.data.remote.dto.AuthSessionResponse
import retrofit2.http.Body
import retrofit2.http.POST

interface AuthApi {
    @POST("v1/auth/session")
    suspend fun createSession(@Body request: AuthSessionRequest): AuthSessionResponse
}
