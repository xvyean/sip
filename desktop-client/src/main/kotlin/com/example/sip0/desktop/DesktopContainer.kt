package com.example.sip0.desktop

import com.example.sip0.messaging.client.core.AuthHeaderInterceptor
import com.example.sip0.messaging.client.core.DynamicBaseUrlInterceptor
import com.example.sip0.messaging.client.core.MessagingSocketManager
import com.example.sip0.messaging.client.core.SocketEventParser
import com.example.sip0.messaging.client.core.api.AuthApi
import com.example.sip0.messaging.client.core.api.ConversationApi
import com.example.sip0.messaging.client.core.api.FileApi
import com.example.sip0.messaging.client.core.api.FriendApi
import com.example.sip0.messaging.client.core.api.GroupApi
import com.example.sip0.messaging.client.core.api.MessageApi
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import java.nio.file.Path
import java.util.concurrent.TimeUnit

class DesktopContainer(
    appDir: Path
) {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val json: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    val sessionStore = FileSessionStore(applicationScope, appDir.resolve("session.properties"))
    val database = DesktopDatabase(appDir.resolve("desktop-chat.db").toFile())
    val messageMonitor = DesktopMessageMonitor(
        store = DesktopMonitorStore(appDir.resolve("monitor-stats.json"))
    )

    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BASIC
    }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(DynamicBaseUrlInterceptor(sessionStore))
        .addInterceptor(AuthHeaderInterceptor(sessionStore))
        .addInterceptor(loggingInterceptor)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val retrofit: Retrofit = Retrofit.Builder()
        .baseUrl("http://127.0.0.1/")
        .client(okHttpClient)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    val authApi: AuthApi = retrofit.create(AuthApi::class.java)
    val friendApi: FriendApi = retrofit.create(FriendApi::class.java)
    val conversationApi: ConversationApi = retrofit.create(ConversationApi::class.java)
    val messageApi: MessageApi = retrofit.create(MessageApi::class.java)
    val groupApi: GroupApi = retrofit.create(GroupApi::class.java)
    val fileApi: FileApi = retrofit.create(FileApi::class.java)

    val socketEventParser = SocketEventParser(json)
    val socketManager = MessagingSocketManager(okHttpClient, sessionStore, socketEventParser, applicationScope)

    val messagingService = DesktopMessagingService(
        scope = applicationScope,
        sessionStore = sessionStore,
        database = database,
        authApi = authApi,
        friendApi = friendApi,
        conversationApi = conversationApi,
        messageApi = messageApi,
        groupApi = groupApi,
        fileApi = fileApi,
        socketManager = socketManager,
        parser = socketEventParser,
        cacheDir = appDir.resolve("cache"),
        messageMonitor = messageMonitor
    )

    val groupCallController = DesktopGroupCallController(
        scope = applicationScope,
        sessionStore = sessionStore,
        groupApi = groupApi,
        groupMediaPort = DesktopLiveKitWebMediaPort(
            fallback = DesktopGroupRealtimeMediaPort(applicationScope)
        )
    )

    val callController = DesktopCallController(
        scope = applicationScope,
        messageMonitor = messageMonitor
    )

    init {
        messagingService.socketEventObserver = groupCallController::onSocketEvent
    }
}
