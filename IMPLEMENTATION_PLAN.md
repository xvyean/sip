# 群聊多人视频通话 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use `superpowers:subagent-driven-development` or `superpowers:executing-plans` when this plan is approved for implementation. Steps use checkbox syntax for tracking. This document is analysis and planning only; do not write business code until the owner confirms the plan.

**Goal:** 在现有 SIP/RTP 一对一通话和消息系统基础上，补齐群聊模型，并实现“群聊中发起多人视频通话，群成员可加入或不加入”的可测试版本。

**Architecture:** 先把服务端、Android 端和桌面端的会话模型从“一对一 dm”扩展为“DIRECT/GROUP”。多人通话分为控制面和媒体面：控制面复用消息服务端的 REST + WebSocket 做邀请、加入、离开、成员状态同步；媒体面第一版沿用现有局域网 SIP/RTP 思路做小规模 mesh RTP，不引入 WebRTC/SFU。若目标是微信级公网稳定性和大群规模，后续应切换到 SFU 媒体服务器方案。

**Tech Stack:** Kotlin, Gradle, Android Jetpack Compose, Room, DataStore, Retrofit, OkHttp WebSocket, WorkManager, Ktor, Exposed, SQLite, Compose Desktop, JavaCV/FFmpeg, SIP over UDP, SDP, RTP, G.711, H.264.

---

## 1. 当前项目结构和技术栈

### 1.1 Gradle 模块

- `app/`: Android 手机端。入口是 `app/src/main/java/com/example/sip0/MainActivity.kt` 和 `Sip0Application.kt`。
- `desktop-client/`: PC 桌面端。入口是 `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopApp.kt`，Compose Desktop 主类为 `com.example.sip0.desktop.DesktopAppKt`。
- `messaging-server/`: Ktor 消息服务端。入口是 `messaging-server/src/main/kotlin/com/example/sip0/messaging/server/MessagingServer.kt`，默认端口 `8081`。
- `messaging-contract/`: Android、桌面端、服务端共用 DTO 和事件类型。
- `messaging-client-core/`: PC 端复用的消息 REST/WebSocket 客户端核心。
- `sip-core/`: JVM 版 SIP/SDP 栈，主要给桌面端使用。
- `rtp-core/`: JVM 版 RTP/G.711/H.264 RTP 栈，主要给桌面端使用。

### 1.2 手机端技术栈和入口目录

- UI: Jetpack Compose，页面集中在 `app/src/main/java/com/example/sip0/feature/*` 和 `app/src/main/java/com/example/sip0/ui/*`。
- 导航入口: `MainActivity.kt` 中 `Sip0App()`，底部 Tab 包括 Dial、Chats、Friends、Monitor。
- 本地存储: Room，`ChatDatabase.kt`，实体和 DAO 在 `data/local/entity`、`data/local/dao`。
- 会话状态: DataStore，`app/session/SessionStore.kt`。
- 网络: Retrofit + OkHttp，API 在 `data/remote/api`，动态 host 在 `DynamicBaseUrlInterceptor.kt`。
- 实时消息: OkHttp WebSocket，`data/realtime/MessagingSocketManager.kt`。
- 文件任务: WorkManager，`UploadAttachmentWorker.kt`、`DownloadAttachmentWorker.kt`。

### 1.3 PC 端技术栈和入口目录

- UI: Compose Desktop，主要集中在 `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopApp.kt`。
- 本地存储: Exposed + SQLite，`DesktopDatabase.kt`，数据文件位于用户目录 `.sip0-desktop/desktop-chat.db`。
- 网络: Retrofit + OkHttp，复用 `messaging-client-core` 的 API、拦截器、WebSocket。
- 音频: Java Sound，`DesktopAudioEngine.kt`。
- 视频: JavaCV/OpenCV 摄像头采集、FFmpeg H.264 编码/解码，`DesktopVideoCallEngine.kt`。
- 通话控制: `DesktopCallController.kt` 和 `CallPorts.kt`。

### 1.4 音视频通话相关代码位置

手机端:

- 信令编排: `app/src/main/java/com/example/sip0/feature/call/CallViewModel.kt`
- 信令/媒体端口适配: `app/src/main/java/com/example/sip0/feature/call/CallPorts.kt`
- SIP UDP 客户端: `app/src/main/java/com/example/sip0/sip/SipClient.kt`
- SDP 构造/解析: `app/src/main/java/com/example/sip0/sip/Sdp.kt`
- 通话媒体控制: `app/src/main/java/com/example/sip0/call/CallManager.kt`
- 前台通话服务: `app/src/main/java/com/example/sip0/call/CallService.kt`
- 音频 RTP: `app/src/main/java/com/example/sip0/media/AudioEngine.kt`, `RtpSession.kt`, `G711Codec.kt`
- 视频 RTP/编码/解码/相机: `VideoRtpSession.kt`, `VideoEncoder.kt`, `VideoDecoder.kt`, `CameraEngine.kt`, `GlFrameRenderer.kt`
- 通话 UI: `app/src/main/java/com/example/sip0/feature/call/CallRoute.kt`, `app/src/main/java/com/example/sip0/ui/CallScreen.kt`, `VideoSurfaceView.kt`

PC 端:

- 通话控制: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopCallController.kt`
- 端口接口: `desktop-client/src/main/kotlin/com/example/sip0/desktop/CallPorts.kt`
- 桌面音频: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopAudioEngine.kt`
- 桌面视频: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopVideoCallEngine.kt`
- 桌面视频 UI: `DesktopApp.kt`, `DesktopPreviewImagePanel.kt`
- 共享 SIP/RTP 栈: `sip-core/src/main/kotlin/...`, `rtp-core/src/main/kotlin/...`

---

## 2. 现有好友、聊天、文字消息、文件消息数据流

### 2.1 登录和会话建立

手机端 `CallViewModel.login()` 先完成 SIP 注册，再调用 `MessagingSessionManager.establishSession()` 连接消息系统。消息系统调用 `POST /v1/auth/session`，服务端在 `MessagingRepository.createSession()` 中创建或更新用户、生成 access token/refresh token，并返回 `wsUrl`。

Android 保存会话到 DataStore，PC 保存到 `FileSessionStore`。两端随后刷新好友、会话列表，并启动 WebSocket 同步。

### 2.2 好友功能数据流

服务端表:

- `users`
- `session_tokens`
- `friend_requests`
- `friendships`
- `sync_events`

服务端接口:

- `GET /v1/friends`
- `GET /v1/friends/requests`
- `POST /v1/friends/requests`
- `POST /v1/friends/requests/{requestId}/accept`
- `POST /v1/friends/requests/{requestId}/reject`

服务端事件:

- `friend.requested`
- `friend.accepted`
- `sync.required`

Android 端:

- `FriendManager` 调用 `FriendApi`，写入 `FriendDao`、`FriendRequestDao`。
- `FriendListViewModel` 观察本地 Flow。
- `FriendsScreen.kt` 展示好友、申请、添加好友。

PC 端:

- `DesktopMessagingService` 调用 `FriendApi`，写入 `DesktopDatabase`。
- `DesktopApp.kt` 的 Friends Tab 展示好友和申请。

### 2.3 一对一聊天数据流

当前会话模型是硬编码的一对一模型:

- `directConversationIdFor(userA, userB)` 生成 `dm:<userA>:<userB>`。
- `ConversationDto` 必带 `peerUserId`。
- `MessageDto` 和发送请求必带 `receiverUserId`。
- 服务端 `createOrReuseMessage()` 会校验请求中的 `conversationId` 必须等于两个用户计算出的 `dm:` ID。

文字消息流程:

1. Android `ChatViewModel.sendText()` 调用 `MessageService.sendText(peerUserId, text)`。
2. `MessageService` 先写入本地 `MessageEntity`，状态为 `PENDING`，再调用 `POST /v1/messages/text`。
3. 服务端插入 `messages`，更新发送方和接收方的 `conversation_states`。
4. 服务端写入两个事件: 接收方 `message.created`，发送方 `message.delivered`。
5. 在线端通过 WebSocket 收到事件；离线端下次 `GET /v1/sync?sinceSeq=` 拉取。
6. Android `MessageSyncOrchestrator` 将事件应用到 Room；PC `DesktopMessagingService` 刷新本地 SQLite。

### 2.4 文件、语音消息、视频文件消息数据流

Android 文件消息:

1. `ChatScreen.kt` 通过系统文件选择、录音或视频录制生成 `AttachmentDraft`。
2. `MessageService.sendAttachment()` 把文件复制到 app cache，写入本地 `AttachmentEntity` 和 `MessageEntity`，消息状态为 `UPLOADING`。
3. `FileTransferManager.enqueueUpload()` 启动 `UploadAttachmentWorker`。
4. Worker 上传到 `POST /v1/files`，服务端写入 `attachments` 并保存文件到 `messaging-server/data/uploads`。
5. Worker 再调用 `POST /v1/messages/file`，服务端生成文件消息和 WebSocket 事件。
6. 下载由 `DownloadAttachmentWorker` 调 `downloadByUrl()` 完成。

PC 文件消息:

1. `DesktopApp.kt` 使用 `JFileChooser` 选择文件。
2. `DesktopMessagingService.sendAttachment()` 直接上传文件，再调用 `POST /v1/messages/file`。
3. 附件本地缓存路径写入 `DesktopDatabase.updateAttachmentLocalPath()`。

---

## 3. 现有一对一语音/视频通话实现方式

### 3.1 信令

现有通话不是 WebRTC，也没有 Agora、TRTC、LiveKit、Janus、mediasoup、Jitsi 等 SDK。通话信令是手写 SIP over UDP:

- `REGISTER` 完成用户注册和 Digest 认证。
- `INVITE` 携带 SDP 发起通话。
- 被叫端回复 `100 Trying`、`180 Ringing`、`200 OK`。
- 主叫端发送 `ACK`。
- 挂断使用 `BYE`，未接通取消使用 `CANCEL`，拒接使用 `486 Busy Here`。

SIP 服务器不在本仓库内；代码默认连接外部 SIP 服务器，端口 `5060`。消息服务端 `messaging-server` 不参与一对一通话信令。

### 3.2 SDP 和媒体协商

`SdpBuilder` 生成和解析 SDP:

- 音频: `m=audio <port> RTP/AVP 0 8`，PCMU/PCMA，8 kHz。
- 视频: `m=video <port> RTP/AVP 96`，H.264，90 kHz，`profile-level-id=42e01f;packetization-mode=1`。
- 手机端和 PC 端都用本机局域网 IPv4 写入 `c=IN IP4 <localIp>`。

### 3.3 媒体

音频:

- 手机端: `AudioRecord` 采集、`AudioTrack` 播放，G.711 编解码，`RtpSession` 通过 UDP 发送和接收 RTP。
- PC 端: Java Sound 采集/播放，共享 `rtp-core/RtpSession`。

视频:

- 手机端: Camera2 采集，OpenGL 渲染到 `MediaCodec` 输入 Surface，H.264 编码，`VideoRtpSession` 做 H.264 RTP 打包；远端 H.264 NAL 进入 `VideoDecoder` 后渲染到 `TextureView` Surface。
- PC 端: OpenCV 采集摄像头，JavaCV/FFmpeg 编码 H.264，共享 `rtp-core/VideoRtpSession` 发送；远端 H.264 经 FFmpeg 解码为 `BufferedImage` 后在 Compose Desktop/SwingPanel 显示。

### 3.4 会话模型

现有一对一通话会话模型只存在客户端内存中:

- 手机端 `CallUiState` 和 `CallManager` 记录 `activeCallId`、`remoteUser`、`CallState`、`CallType`。
- PC 端 `DesktopCallState` 和 `DesktopCallController` 记录同类字段。
- 后端没有通话表、房间表、参与者表，也没有通话历史接口。

---

## 4. 当前是否具备群聊模型

当前项目没有完整群聊模型。

证据:

- `messaging-contract/ConversationIds.kt` 只有 `dm:` 一对一 ID。
- `ConversationDto` 强依赖 `peerUserId`，没有 `conversationType`、`groupId`、`memberCount`。
- `MessageDto` 和 `SendTextMessageRequest`、`SendFileMessageRequest` 强依赖 `receiverUserId`。
- 服务端 `ConversationStatesTable` 只有 `peer_user_id`，没有 group 字段。
- 服务端 `MessagesTable` 只有单个 `receiver_user_id`，没有群消息 fan-out 或 per-member read state。
- Android Room 和 PC SQLite 也没有 `groups`、`group_members`、`group_call_sessions`、`participants`。
- WebSocket 事件只有好友、消息、已送达、已读、会话删除、同步要求。

当前已有的“通知机制”是在线 WebSocket 事件和离线 `sync_events` 拉取。Android 只有通话前台服务通知 `CallService`，没有普通消息系统通知，也没有群通话邀请通知。

---

## 5. 推荐目标方案

### 5.1 第一版范围

第一版实现小规模局域网群视频通话:

- 支持创建群聊、群成员列表、群文字消息、群文件消息。
- 在群聊内发起视频通话。
- 群成员收到邀请后可加入、拒绝、忽略。
- 加入成员能看到其他已加入成员的视频画面。
- 一次只允许一个活跃通话，避免与现有一对一 SIP 通话、语音消息录制、视频文件录制抢占摄像头和麦克风。
- 目标参与人数建议限制为 4 人以内，因为 mesh RTP 会随人数增加快速放大带宽和解码压力。

### 5.2 为什么不直接用现有 SIP 一对一模型

现有 SIP 模型只能处理一个 `remoteUser` 和一个 `activeCallId`，媒体层也只向一个远端 IP/端口发送。微信式“群成员可加入或不加入”需要中心化的房间/参与者状态；SIP `INVITE` 点对点模型无法直接表达“群房间内多人可选加入”。

### 5.3 媒体方案选择

推荐第一版使用“消息服务端控制面 + RTP mesh 媒体面”:

- 控制面放在 `messaging-server`，持久化群通话房间和参与者状态。
- 每个加入者发布自己的媒体 endpoint: local IP、audioPort、videoPort、codec。
- 服务端通过 WebSocket 把参与者加入/离开事件广播给群成员。
- 客户端为每个远端参与者建立 RTP 接收和发送关系。

限制:

- 只能可靠覆盖同一局域网或可互通网络。
- 没有 NAT 穿透、ICE、STUN/TURN。
- 4 人以上体验会变差。

生产级后续方案:

- 引入 SFU，例如 LiveKit、mediasoup、Janus 或 Jitsi。
- Android 和 PC 端切换到 WebRTC SDK。
- 服务端只负责 token、房间、权限、群成员校验；媒体服务器负责转发音视频。

---

## 6. 需要改动的模块总览

### 必改模块

- `messaging-contract/`: 增加群、群消息、群通话 DTO 和 WebSocket 事件类型。
- `messaging-server/`: 增加群表、群成员表、群消息 fan-out、群通话房间和参与者状态接口。
- `app/`: 增加 Android 本地群数据表、群聊 UI、群通话邀请 UI、多人通话状态和媒体 mesh。
- `desktop-client/`: 增加 PC 本地群数据表、群聊 UI、群通话邀请 UI、多人通话状态和媒体 mesh。
- `messaging-client-core/`: 增加 PC 可复用的 group/group-call API、Socket 事件解析。

### 建议抽象改造模块

- `rtp-core/`: 增加可复用的多远端 RTP sender 或多 participant RTP session 管理。
- `sip-core/`: 第一版群通话不建议继续扩展 SIP；保留一对一 SIP。群通话控制面走消息 WebSocket。
- `app/src/main/java/com/example/sip0/call/`: 新增 group-call 专用控制器，不要把多人逻辑塞进现有 `CallManager`。
- `desktop-client/src/main/kotlin/com/example/sip0/desktop/`: 新增 group-call 专用 controller/engine，避免破坏现有一对一桌面通话。

---

## 7. 数据库计划

### 7.1 服务端表

新增:

- `groups`
  - `group_id` primary key
  - `name`
  - `avatar_url`
  - `owner_user_id`
  - `created_at`
  - `updated_at`

- `group_members`
  - `group_id`
  - `user_id`
  - `role`: `OWNER`, `ADMIN`, `MEMBER`
  - `display_name`
  - `muted`: boolean/int
  - `joined_at`
  - `updated_at`
  - primary key: `(group_id, user_id)`

- `group_message_reads`
  - `message_id`
  - `user_id`
  - `read_at`
  - primary key: `(message_id, user_id)`

- `group_call_sessions`
  - `call_id` primary key
  - `group_id`
  - `conversation_id`
  - `initiator_user_id`
  - `media_type`: `VIDEO`
  - `status`: `RINGING`, `ACTIVE`, `ENDED`, `EXPIRED`
  - `created_at`
  - `started_at`
  - `ended_at`
  - `expires_at`

- `group_call_participants`
  - `call_id`
  - `user_id`
  - `state`: `INVITED`, `JOINING`, `JOINED`, `DECLINED`, `LEFT`, `MISSED`, `FAILED`
  - `display_name`
  - `media_ip`
  - `audio_port`
  - `video_port`
  - `audio_payload_type`
  - `video_payload_type`
  - `joined_at`
  - `left_at`
  - `updated_at`
  - primary key: `(call_id, user_id)`

修改:

- `conversation_states`
  - 增加 `conversation_type`: `DIRECT` 或 `GROUP`
  - `peer_user_id` 改为 nullable
  - 增加 `group_id`
  - `title` 对群聊取群名

- `messages`
  - 增加 `conversation_type`
  - `receiver_user_id` 改为 nullable
  - 增加 `group_id`
  - 保留现有一对一消息字段兼容 DIRECT

### 7.2 Android Room 表

修改 `ChatDatabase` version 到 `2`，新增迁移。

新增实体:

- `GroupEntity`
- `GroupMemberEntity`
- `GroupCallSessionEntity`
- `GroupCallParticipantEntity`

修改实体:

- `ConversationEntity`: 增加 `conversationType`, `groupId`, `peerUserId: String?`
- `MessageEntity`: 增加 `conversationType`, `groupId`, `receiverUserId: String?`

新增 DAO:

- `GroupDao`
- `GroupMemberDao`
- `GroupCallDao`

### 7.3 PC SQLite 表

在 `DesktopDatabase.kt` 中新增:

- `desktop_groups`
- `desktop_group_members`
- `desktop_group_call_sessions`
- `desktop_group_call_participants`

修改:

- `desktop_conversations` 增加 `conversation_type`, `group_id`，`peer_user_id` 允许为空。
- `desktop_messages` 增加 `conversation_type`, `group_id`，`receiver_user_id` 允许为空。

---

## 8. 接口计划

### 8.1 群聊接口

新增到 `messaging-contract`:

- `ConversationTypeDto`: `DIRECT`, `GROUP`
- `GroupDto`
- `GroupMemberDto`
- `CreateGroupRequest`
- `UpdateGroupRequest`
- `AddGroupMembersRequest`
- `RemoveGroupMemberRequest`
- `SendGroupTextMessageRequest`
- `SendGroupFileMessageRequest`

服务端 REST:

- `POST /v1/groups`
  - 创建群，并把创建者设为 `OWNER`。

- `GET /v1/groups`
  - 返回当前用户所在群。

- `GET /v1/groups/{groupId}`
  - 返回群资料和成员列表。

- `POST /v1/groups/{groupId}/members`
  - 群主或管理员添加成员。

- `DELETE /v1/groups/{groupId}/members/{userId}`
  - 群主或管理员移除成员；成员可退出自己。

- `POST /v1/groups/{groupId}/messages/text`
  - 发送群文字消息。

- `POST /v1/groups/{groupId}/messages/file`
  - 发送群文件、语音文件、视频文件消息。

兼容性修改:

- `GET /v1/conversations` 返回 DIRECT 和 GROUP 会话。
- `GET /v1/conversations/{conversationId}/messages` 对群聊校验当前用户是群成员。
- 保留 `POST /v1/messages/text` 和 `/file` 给一对一聊天使用。

### 8.2 群通话接口

新增 DTO:

- `GroupCallSessionDto`
- `GroupCallParticipantDto`
- `MediaEndpointDto`
- `CreateGroupCallRequest`
- `JoinGroupCallRequest`
- `LeaveGroupCallRequest`
- `UpdateGroupCallParticipantRequest`

服务端 REST:

- `POST /v1/groups/{groupId}/calls`
  - 创建群通话。服务端校验发起者是群成员，写入 `group_call_sessions`，为所有群成员写入初始 participant 状态。发起者状态为 `JOINED` 或 `JOINING`，其他成员状态为 `INVITED`。

- `GET /v1/groups/{groupId}/calls/active`
  - 返回当前群的活跃通话，供进入群聊页面时恢复状态。

- `POST /v1/group-calls/{callId}/join`
  - 成员加入通话，提交 `MediaEndpointDto`。服务端校验成员资格、通话状态、过期时间。

- `POST /v1/group-calls/{callId}/decline`
  - 成员主动拒绝。

- `POST /v1/group-calls/{callId}/leave`
  - 成员离开。

- `POST /v1/group-calls/{callId}/end`
  - 发起者、群主、管理员或最后一名参与者结束通话。

---

## 9. WebSocket 信令计划

### 9.1 事件类型

新增到 `SocketEventTypes`:

- `GROUP_CREATED = "group.created"`
- `GROUP_UPDATED = "group.updated"`
- `GROUP_MEMBER_ADDED = "group.member.added"`
- `GROUP_MEMBER_REMOVED = "group.member.removed"`
- `GROUP_MESSAGE_CREATED = "group.message.created"`
- `GROUP_CALL_INVITED = "group.call.invited"`
- `GROUP_CALL_UPDATED = "group.call.updated"`
- `GROUP_CALL_PARTICIPANT_JOINED = "group.call.participant.joined"`
- `GROUP_CALL_PARTICIPANT_LEFT = "group.call.participant.left"`
- `GROUP_CALL_PARTICIPANT_DECLINED = "group.call.participant.declined"`
- `GROUP_CALL_ENDED = "group.call.ended"`

### 9.2 信令载荷

`GroupCallInvitePayload`:

- `callId`
- `groupId`
- `conversationId`
- `groupTitle`
- `initiatorUserId`
- `initiatorDisplayName`
- `mediaType`
- `createdAt`
- `expiresAt`

`GroupCallParticipantPayload`:

- `callId`
- `groupId`
- `participant`
- `activeParticipants`

`MediaEndpointDto`:

- `userId`
- `ip`
- `audioPort`
- `videoPort`
- `audioPayloadType`
- `videoPayloadType`
- `hasVideo`
- `updatedAt`

### 9.3 事件 fan-out 规则

- 群消息事件发送给所有当前群成员。
- 群通话邀请发送给所有当前群成员，包含发起者本人，便于多端状态同步。
- 参与者加入、离开、拒绝事件发送给所有群成员。
- 已离群用户不能收到后续群消息或通话事件。
- 服务端所有事件仍写入 `sync_events`，保证离线后可通过 `/v1/sync` 补偿。

---

## 10. 前端页面计划

### 10.1 Android

新增或修改:

- `MainActivity.kt`
  - 路由支持 `chat/{conversationId}/{conversationType}/{targetId}/{title}`。
  - 区分 DIRECT 和 GROUP。

- `ConversationScreens.kt`
  - 会话列表显示群聊头像占位、群名、未读数、最后消息。

- `FriendsScreen.kt`
  - 增加“创建群聊”入口，从好友列表选择成员。

- 新增 `feature/group/GroupCreateScreen.kt`
  - 选择好友、填写群名、创建群。

- `ChatScreen.kt`
  - 对群聊隐藏一对一目标逻辑。
  - 顶部增加群信息入口和“发起视频通话”按钮。
  - 群内文件、语音消息、视频文件继续复用现有附件能力。

- 新增 `feature/groupcall/GroupCallInviteOverlay.kt`
  - 显示群视频邀请，按钮为加入、拒绝、稍后。

- 新增 `feature/groupcall/GroupCallScreen.kt`
  - 多人视频宫格。
  - 本地预览。
  - 参与者列表。
  - 静音、摄像头开关、离开。

### 10.2 PC

修改 `DesktopApp.kt`:

- 会话列表支持群聊。
- Friends Tab 增加创建群入口。
- Chats Tab 顶部增加群信息和群视频按钮。
- Call Tab 增加群通话视图或新增 Group Call overlay。

新增:

- `DesktopGroupCallController.kt`
- `DesktopGroupCallMediaEngine.kt`
- `DesktopGroupCallPanel.kt`

---

## 11. 状态管理计划

### 11.1 Android 状态

新增:

- `GroupManager`
  - 负责群列表、群成员、创建群、成员变更。

- `GroupMessageService`
  - 可与 `MessageService` 合并，但建议先拆开，避免把 DIRECT 和 GROUP 分支塞进同一大函数。

- `GroupCallCoordinator`
  - 负责 REST 创建/加入/离开，监听 WebSocket 事件，维护当前群通话状态。

- `GroupCallMediaController`
  - 管理本地采集、编码、多个远端 RTP session、多个远端解码器。

状态枚举:

- `GroupCallUiState.IDLE`
- `INVITED`
- `CREATING`
- `JOINING`
- `IN_CALL`
- `LEAVING`
- `ENDED`
- `FAILED`

并发规则:

- 如果现有 `CallViewModel` 的 `callState != IDLE`，禁止发起或加入群通话。
- 如果群通话 `IN_CALL`，禁止一对一 SIP 呼叫、语音消息录制、视频文件录制。
- 群通话结束必须释放麦克风、摄像头、RTP socket、decoder、encoder。

### 11.2 PC 状态

新增:

- `DesktopGroupService`
- `DesktopGroupCallController`
- `DesktopGroupCallMediaEngine`

PC 端状态与 Android 对齐，但 UI 状态可使用字符串或 enum。建议改为 enum，减少拼写错误。

---

## 12. 媒体实现计划

### 12.1 第一版 mesh RTP

发送:

- 本地音频采集一份 PCM，编码为 G.711 后发给每个已加入参与者。
- 本地视频编码一份 H.264 NAL，复制 RTP 包或重建 RTP header 后发给每个已加入参与者。
- 当前 `RtpSession` 和 `VideoRtpSession` 只支持单远端，需新增多远端 sender 或 session manager。

接收:

- 每个远端参与者维护独立 audio jitter/播放入口和视频 decoder。
- 第一版音频混音可先做简单线性混音，限制同时播放人数。
- 视频 UI 按参与者数量显示 1、2、4 宫格。

端口:

- 每个客户端加入群通话时分配本地 `audioPort`、`videoPort`。
- 服务端只保存 endpoint，不转发媒体。

### 12.2 第二版 SFU 升级边界

如果验收目标要求公网、多网络、6 人以上、弱网恢复，应改为:

- `messaging-server` 增加 SFU token 签发接口。
- Android 接入 WebRTC SDK。
- PC 接入 WebRTC 或浏览器容器。
- 群通话媒体面完全交给 SFU。

---

## 13. 测试方案

### 13.1 服务端测试

扩展 `messaging-server/src/test/kotlin/com/example/sip0/messaging/server/MessagingServerIntegrationTest.kt`:

- 创建群成功，创建者为 `OWNER`。
- 非好友也可被加入群，或者按产品规则要求必须好友；第一版建议只允许添加好友。
- 非群成员不能读取群消息。
- 群文字消息 fan-out 给所有群成员。
- 群文件消息上传后 fan-out 给所有群成员。
- 群消息未读数按成员独立计算。
- 群通话创建后所有群成员收到 `group.call.invited`。
- 成员 join 后所有成员收到 `group.call.participant.joined`。
- 成员 decline 后所有成员收到 `group.call.participant.declined`。
- 最后一名参与者 leave 后通话状态变为 `ENDED`。

命令:

```powershell
.\gradlew.bat :messaging-server:test
```

### 13.2 Contract 和解析测试

新增或扩展:

- `app/src/test/java/com/example/sip0/SocketEventParserTest.kt`
- `messaging-client-core/src/test/kotlin/com/example/sip0/messaging/client/core/SocketEventParserTest.kt`

覆盖:

- 群事件 DTO 序列化/反序列化。
- 未知事件不崩溃。
- `GroupCallInvitePayload`、`GroupCallParticipantPayload` 能被 Android 和 PC 同时解析。

命令:

```powershell
.\gradlew.bat :app:testDebugUnitTest :messaging-client-core:test
```

### 13.3 Android 本地数据和 ViewModel 测试

新增测试:

- `GroupDaoTest`
- `GroupManagerTest`
- `GroupCallCoordinatorTest`
- `GroupCallMediaControllerTest`

覆盖:

- 群会话写入 Room 后会话列表能观察到。
- 群消息入库后按 `conversationId` 排序显示。
- WebSocket invite 事件能把 UI 状态推进到 `INVITED`。
- 忙线状态下拒绝加入并提示。
- leave/end 后释放状态。

命令:

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

### 13.4 PC 测试

新增测试:

- `DesktopGroupDatabaseTest`
- `DesktopGroupMessagingServiceTest`
- `DesktopGroupCallControllerTest`
- `DesktopGroupCallMediaEngineTest`

覆盖:

- 群数据持久化。
- 群事件刷新会话列表和消息列表。
- 群通话 join/leave 状态。
- 多远端参与者事件不会破坏现有一对一视频测试。

命令:

```powershell
.\gradlew.bat :desktop-client:test
```

### 13.5 RTP/media 测试

扩展:

- `rtp-core/src/test/kotlin/com/example/sip0/core/rtp/VideoRtpSessionTest.kt`

新增:

- 多远端 sender 给两个 fake endpoint 发包。
- 一个远端失败不影响另一个远端。
- H.264 FU-A 分片在多远端发送时序列号独立或一致策略明确。
- stop 后所有 socket 关闭。

命令:

```powershell
.\gradlew.bat :rtp-core:test
```

### 13.6 手工验收

最小验收矩阵:

- Android A 创建群，添加 Android B 和 PC C。
- A 在群聊发送文字，B/C 收到。
- B 发送文件，A/C 收到并可下载。
- A 发起群视频，B 选择加入，C 忽略。
- A/B 双方看到对方视频，C 的 UI 显示可加入。
- C 稍后加入，A/B/C 均看到成员状态更新。
- B 离开，A/C 保持通话。
- A 结束通话，所有端退出群通话 UI。
- 通话过程中一对一呼叫入口不可用或提示忙线。

---

## 14. 实施任务清单

### Task 1: 扩展共享契约

**Files:**

- Modify: `messaging-contract/src/main/kotlin/com/example/sip0/messaging/contract/ApiModels.kt`
- Modify: `messaging-contract/src/main/kotlin/com/example/sip0/messaging/contract/ConversationIds.kt`
- Test: `app/src/test/java/com/example/sip0/SocketEventParserTest.kt`
- Test: `messaging-client-core/src/test/kotlin/com/example/sip0/messaging/client/core/SocketEventParserTest.kt`

- [ ] 增加 DIRECT/GROUP 会话类型、Group DTO、GroupCall DTO、群 WebSocket 事件类型。
- [ ] 保持一对一 DTO 字段对旧代码兼容，新增字段使用 nullable 或默认值。
- [ ] 写序列化/反序列化测试。
- [ ] 运行 `.\gradlew.bat :messaging-contract:compileKotlin :app:testDebugUnitTest :messaging-client-core:test`。

### Task 2: 服务端群聊模型

**Files:**

- Modify: `messaging-server/src/main/kotlin/com/example/sip0/messaging/server/Storage.kt`
- Modify: `messaging-server/src/main/kotlin/com/example/sip0/messaging/server/MessagingRepository.kt`
- Modify: `messaging-server/src/main/kotlin/com/example/sip0/messaging/server/MessagingServer.kt`
- Test: `messaging-server/src/test/kotlin/com/example/sip0/messaging/server/MessagingServerIntegrationTest.kt`

- [ ] 新增 groups、group_members、group_message_reads。
- [ ] 修改 conversation_states/messages 支持 GROUP。
- [ ] 增加创建群、成员管理、群消息接口。
- [ ] 群消息 fan-out 写入每个成员的 sync event。
- [ ] 增加权限校验: 非群成员不能读写群。
- [ ] 运行 `.\gradlew.bat :messaging-server:test`。

### Task 3: Android 群聊本地数据和同步

**Files:**

- Modify: `app/src/main/java/com/example/sip0/data/local/ChatDatabase.kt`
- Modify: `app/src/main/java/com/example/sip0/data/local/entity/ConversationEntity.kt`
- Modify: `app/src/main/java/com/example/sip0/data/local/entity/MessageEntity.kt`
- Create: `app/src/main/java/com/example/sip0/data/local/entity/GroupEntity.kt`
- Create: `app/src/main/java/com/example/sip0/data/local/entity/GroupMemberEntity.kt`
- Create: `app/src/main/java/com/example/sip0/data/local/dao/GroupDao.kt`
- Modify: `app/src/main/java/com/example/sip0/data/remote/RemoteMappers.kt`
- Modify: `app/src/main/java/com/example/sip0/data/realtime/SocketDomainEvent.kt`
- Modify: `app/src/main/java/com/example/sip0/data/realtime/SocketEventParser.kt`
- Modify: `app/src/main/java/com/example/sip0/domain/service/MessageSyncOrchestrator.kt`

- [ ] 增加 Room version 2 迁移。
- [ ] 群事件写入本地 group、member、conversation、message 表。
- [ ] 会话列表同时展示 DIRECT/GROUP。
- [ ] 运行 `.\gradlew.bat :app:testDebugUnitTest`。

### Task 4: PC 群聊本地数据和同步

**Files:**

- Modify: `messaging-client-core/src/main/kotlin/com/example/sip0/messaging/client/core/SocketDomainEvent.kt`
- Modify: `messaging-client-core/src/main/kotlin/com/example/sip0/messaging/client/core/SocketEventParser.kt`
- Create or modify: `messaging-client-core/src/main/kotlin/com/example/sip0/messaging/client/core/api/GroupApi.kt`
- Modify: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopDatabase.kt`
- Modify: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopMessagingService.kt`
- Modify: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopApp.kt`

- [ ] 增加 PC 本地 group/member 表。
- [ ] 群事件刷新 PC 群聊 UI。
- [ ] 群文字、群文件在 PC 可收发。
- [ ] 运行 `.\gradlew.bat :messaging-client-core:test :desktop-client:test`。

### Task 5: 服务端群通话控制面

**Files:**

- Modify: `messaging-contract/src/main/kotlin/com/example/sip0/messaging/contract/ApiModels.kt`
- Modify: `messaging-server/src/main/kotlin/com/example/sip0/messaging/server/Storage.kt`
- Modify: `messaging-server/src/main/kotlin/com/example/sip0/messaging/server/MessagingRepository.kt`
- Modify: `messaging-server/src/main/kotlin/com/example/sip0/messaging/server/MessagingServer.kt`
- Test: `messaging-server/src/test/kotlin/com/example/sip0/messaging/server/MessagingServerIntegrationTest.kt`

- [ ] 新增 group_call_sessions 和 group_call_participants。
- [ ] 实现 create/join/decline/leave/end REST 接口。
- [ ] 所有状态变化写入 sync event 并实时 WebSocket fan-out。
- [ ] 过期通话进入 `EXPIRED`，加入接口拒绝过期 call。
- [ ] 运行 `.\gradlew.bat :messaging-server:test`。

### Task 6: Android 群通话控制器和 UI

**Files:**

- Create: `app/src/main/java/com/example/sip0/feature/groupcall/GroupCallViewModel.kt`
- Create: `app/src/main/java/com/example/sip0/feature/groupcall/GroupCallScreen.kt`
- Create: `app/src/main/java/com/example/sip0/feature/groupcall/GroupCallInviteOverlay.kt`
- Create: `app/src/main/java/com/example/sip0/domain/service/GroupCallCoordinator.kt`
- Modify: `app/src/main/java/com/example/sip0/MainActivity.kt`
- Modify: `app/src/main/java/com/example/sip0/feature/chat/ChatScreen.kt`
- Modify: `app/src/main/java/com/example/sip0/domain/service/CallOverlayCoordinator.kt`

- [ ] 群聊页面可发起群视频。
- [ ] 收到邀请时显示加入/拒绝/稍后。
- [ ] 忙线时禁止加入并调用 decline 或展示本地不可用。
- [ ] 群通话状态和现有一对一通话互斥。
- [ ] 运行 `.\gradlew.bat :app:testDebugUnitTest`。

### Task 7: Android 多人 RTP 媒体

**Files:**

- Create: `app/src/main/java/com/example/sip0/call/group/GroupCallMediaController.kt`
- Create: `app/src/main/java/com/example/sip0/media/MultiPeerRtpSender.kt`
- Create: `app/src/main/java/com/example/sip0/media/MultiPeerVideoRtpSender.kt`
- Reuse or modify: `app/src/main/java/com/example/sip0/media/AudioEngine.kt`
- Reuse or modify: `app/src/main/java/com/example/sip0/media/VideoEncoder.kt`
- Reuse or modify: `app/src/main/java/com/example/sip0/media/VideoDecoder.kt`

- [ ] 一个本地采集源向多个远端发送音频和视频。
- [ ] 每个远端参与者独立解码视频。
- [ ] 释放参与者时只关闭该参与者资源。
- [ ] 结束群通话时释放全部资源。
- [ ] 运行 `.\gradlew.bat :app:testDebugUnitTest`。

### Task 8: PC 群通话控制器、UI 和媒体

**Files:**

- Create: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopGroupCallController.kt`
- Create: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopGroupCallMediaEngine.kt`
- Create: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopGroupCallPanel.kt`
- Modify: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopApp.kt`
- Reuse or modify: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopAudioEngine.kt`
- Reuse or modify: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopVideoCallEngine.kt`

- [ ] PC 可收到群视频邀请。
- [ ] PC 可加入、离开、拒绝。
- [ ] PC 多宫格显示远端视频和本地预览。
- [ ] 群通话不破坏现有一对一桌面通话。
- [ ] 运行 `.\gradlew.bat :desktop-client:test`。

### Task 9: 监控、通知和验收

**Files:**

- Modify: `app/src/main/java/com/example/sip0/call/CallService.kt`
- Modify: `app/src/main/java/com/example/sip0/monitor/MessageMonitor.kt`
- Modify: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopMessageMonitor.kt`
- Modify: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopMonitorStore.kt`

- [ ] Android 群通话中使用前台服务通知，文案区分一对一和群通话。
- [ ] Desktop Monitor 记录群通话邀请、加入、首帧、离开、失败。
- [ ] Android Monitor 至少记录群消息和群通话事件计数。
- [ ] 执行完整 Gradle 测试。
- [ ] 按手工验收矩阵完成 Android A / Android B / PC C 联调。

完整测试命令:

```powershell
.\gradlew.bat test
.\gradlew.bat :app:testDebugUnitTest :messaging-server:test :messaging-client-core:test :desktop-client:test :sip-core:test :rtp-core:test
```

---

## 15. 风险和决策点

1. 当前项目没有群聊基础模型，不能只改通话页面。必须先改契约、服务端数据模型、客户端本地数据模型。
2. 当前一对一通话不经过 `messaging-server`，群通话必须新增房间/参与者控制面，否则无法表达“加入或不加入”。
3. RTP mesh 只适合局域网和小人数。若需要公网和大群，必须引入 WebRTC/SFU。
4. Android Room 当前使用 `fallbackToDestructiveMigration()`，服务端 Exposed 当前只 create 表。正式保留数据需要补显式迁移；课程演示环境可使用清库迁移，但计划中仍建议写迁移。
5. 群消息会改变 `ConversationDto`、`MessageDto` 的核心假设，必须保持 DIRECT 兼容测试，防止现有一对一好友/聊天/文件消息回退。
6. 多人视频会抢占摄像头、麦克风、编码器、RTP 端口。第一版强制全局只允许一个活跃通话。

---

## 16. 实施前确认项

建议确认以下产品约束后再开始写业务代码:

- 第一版是否接受“局域网小规模 RTP mesh”，还是一开始就要 WebRTC/SFU。
- 群成员是否必须是好友才能添加。
- 群通话最多人数限制使用 4 人还是 6 人。
- 群主/管理员是否可以强制结束群通话。
- 群消息已读是否需要显示“谁已读”，还是只需要当前用户清未读。

