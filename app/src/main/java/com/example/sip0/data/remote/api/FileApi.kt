package com.example.sip0.data.remote.api

import com.example.sip0.data.remote.dto.AttachmentDto
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Streaming
import retrofit2.http.Url

interface FileApi {
    @Multipart
    @POST("v1/files")
    suspend fun uploadFile(
        @Part filePart: okhttp3.MultipartBody.Part,
        @Part("durationMs") durationMs: RequestBody? = null,
        @Part("width") width: RequestBody? = null,
        @Part("height") height: RequestBody? = null
    ): AttachmentDto

    @Streaming
    @GET
    suspend fun downloadByUrl(@Url url: String): ResponseBody

    @GET("v1/files/{fileId}")
    suspend fun getFile(@Path("fileId") fileId: String): AttachmentDto
}
