package com.example.sip0.app

import android.app.Application
import androidx.room.Room
import androidx.work.WorkManager
import com.example.sip0.app.session.SessionStore
import com.example.sip0.data.local.ChatDatabase
import com.example.sip0.data.remote.api.AuthApi
import com.example.sip0.data.remote.api.ConversationApi
import com.example.sip0.data.remote.api.FileApi
import com.example.sip0.data.remote.api.FriendApi
import com.example.sip0.data.remote.api.GroupApi
import com.example.sip0.data.remote.api.MessageApi
import com.example.sip0.data.realtime.MessagingSocketManager
import com.example.sip0.data.realtime.SocketEventParser
import com.example.sip0.domain.service.CallOverlayCoordinator
import com.example.sip0.domain.service.FileTransferManager
import com.example.sip0.domain.service.FriendManager
import com.example.sip0.domain.service.GroupCallCoordinator
import com.example.sip0.domain.service.MessageService
import com.example.sip0.domain.service.MessageSyncOrchestrator
import com.example.sip0.domain.service.MessagingSessionManager
import com.example.sip0.call.AndroidGroupCallMediaAdapter
import com.example.sip0.call.LiveKitGroupCallMediaAdapter
import com.example.sip0.monitor.MessageMonitor
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit

class AppContainer(
    application: Application
) {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val sessionStore = SessionStore(application, applicationScope)

    val json: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    val chatDatabase: ChatDatabase = Room.databaseBuilder(
        application,
        ChatDatabase::class.java,
        "sip0-chat.db"
    ).fallbackToDestructiveMigration().build()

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

    val workManager: WorkManager = WorkManager.getInstance(application)
    val socketEventParser = SocketEventParser(json)
    val socketManager = MessagingSocketManager(okHttpClient, sessionStore, socketEventParser, applicationScope)
    val callOverlayCoordinator = CallOverlayCoordinator()
    val messageMonitor = MessageMonitor()
    private val groupCallMediaPort = LiveKitGroupCallMediaAdapter(
        fallback = AndroidGroupCallMediaAdapter(application)
    )
    val groupCallCoordinator = GroupCallCoordinator(
        sessionStore = sessionStore,
        groupApi = groupApi,
        mediaPort = groupCallMediaPort,
        scope = applicationScope
    )

    val friendManager = FriendManager(
        sessionStore = sessionStore,
        friendApi = friendApi,
        friendDao = chatDatabase.friendDao(),
        requestDao = chatDatabase.friendRequestDao()
    )

    val messageService = MessageService(
        context = application,
        sessionStore = sessionStore,
        conversationApi = conversationApi,
        messageApi = messageApi,
        groupApi = groupApi,
        friendDao = chatDatabase.friendDao(),
        conversationDao = chatDatabase.conversationDao(),
        messageDao = chatDatabase.messageDao(),
        attachmentDao = chatDatabase.attachmentDao(),
        syncStateDao = chatDatabase.syncStateDao(),
        messageMonitor = messageMonitor
    )

    val fileTransferManager = FileTransferManager(workManager)

    val messageSyncOrchestrator = MessageSyncOrchestrator(
        scope = applicationScope,
        sessionStore = sessionStore,
        syncStateDao = chatDatabase.syncStateDao(),
        messageApi = messageApi,
        socketManager = socketManager,
        parser = socketEventParser,
        friendManager = friendManager,
        messageService = messageService,
        groupCallCoordinator = groupCallCoordinator,
        messageMonitor = messageMonitor
    )

    val messagingSessionManager = MessagingSessionManager(
        authApi = authApi,
        sessionStore = sessionStore,
        syncOrchestrator = messageSyncOrchestrator,
        friendManager = friendManager,
        messageService = messageService
    )

    init {
        messageService.attachFileTransferManager(fileTransferManager)
    }
}
