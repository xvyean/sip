# WECHAT_LIKE_GROUP_CALL_REFACTOR_PLAN

> 实施约束：本文是群聊多人音视频通话重构方案。当前阶段只允许改本文档，不修改业务代码。后续进入实现阶段时，按 `superpowers:subagent-driven-development` 分阶段推进，每个阶段先写失败测试，再做最小实现，最后跑目标测试和受影响模块编译。
>
> 核对时间：2026-05-24。已按当前源码重新核对 Android、PC、服务端、contract、WebSocket/sync、RTP 和测试入口。

## 0. 目标

把现有群聊多人通话重构为“微信式群聊视频通话体验”。这里的“微信式”只参考交互逻辑和用户体验：群聊入口、邀请弹层、稍后处理、从群聊加入正在进行的通话、通话房间、最小化、继续/结束语义。不复制微信素材、商标、图标、配色或专有文案。

必须保留：

- 好友、单聊、群聊、文本消息、文件消息。
- Android 和 PC 的一对一语音/视频通话。
- 现有 Ktor/Exposed 后端、WebSocket/sync 信令、Android Compose、Compose Desktop、P2P RTP MVP 媒体链路。

当前工作区 Git 状态异常：目录中能看到 `.git`，但 `git status --short` 和 `git rev-parse --show-toplevel` 返回 `fatal: not a git repository`。后续实现不要承诺 commit/PR，除非先重新确认 Git。

## 1. 当前项目结构

- Android 群聊页：`app/src/main/java/com/example/sip0/feature/chat/ChatScreen.kt`
- Android 顶层通话 overlay 和群通话选择弹层：`app/src/main/java/com/example/sip0/MainActivity.kt`
- Android 群通话状态控制：`app/src/main/java/com/example/sip0/domain/service/GroupCallCoordinator.kt`
- Android 群通话媒体：`app/src/main/java/com/example/sip0/call/AndroidGroupCallMediaPort.kt`、`GroupAudioMediaController.kt`、`AudioEngine.kt`
- Android 一对一通话：`app/src/main/java/com/example/sip0/feature/call/CallRoute.kt`、`app/src/main/java/com/example/sip0/ui/CallScreen.kt`
- Android 群通话 UI policy：`app/src/main/java/com/example/sip0/feature/groupcall/GroupCallUiPolicy.kt`、`GroupCallPermissionPolicy.kt`
- PC 入口/UI：`desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopApp.kt`
- PC 群通话控制：`desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopGroupCallController.kt`
- PC 群通话媒体：`desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopGroupCallMediaPort.kt`、`DesktopGroupVideoEngine.kt`
- PC 一对一通话：`desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopCallController.kt`
- 共享 DTO/规则：`messaging-contract/src/main/kotlin/com/example/sip0/messaging/contract/ApiModels.kt`、`GroupCallStateRules.kt`
- WebSocket 事件解析：`messaging-client-core/src/main/kotlin/com/example/sip0/messaging/client/core/SocketEventParser.kt`、`SocketDomainEvent.kt`
- 服务端：`messaging-server/src/main/kotlin/com/example/sip0/messaging/server/MessagingServer.kt`、`MessagingRepository.kt`、`Storage.kt`
- RTP：`rtp-core/src/main/kotlin/com/example/sip0/core/rtp/MultiPeerRtpSession.kt`、`MultiPeerVideoRtpSession.kt`

### 一对一音视频通话边界

现有一对一音视频通话不应该被这次群通话重构重写：

- Android：`CallOverlay(...)` 由 `CallRoute.kt` 挂载，视频界面已拆到 `VideoCallScreen(...)`，包含本地预览 PiP、底部控制和视频状态展示。
- PC：`DesktopCallController` 维护一对一呼叫状态，`DesktopApp.kt` 在 `DesktopTab.CALL` 内同时承载一对一和群通话面板。
- 当前风险不是一对一能力缺失，而是群通话 overlay 与一对一 overlay/Tab 共用同一显示层时缺少统一仲裁：例如一对一来电、群通话邀请、已加入群通话全屏、群通话最小化同时出现时，应该有显式优先级。
- 重构原则：保留一对一 SIP 呼叫链路和现有 UI 能力，只新增一个跨一对一/群通话的 surface coordinator 或纯 UI policy，统一“谁应该显示在最上层、谁降为横幅/卡片、谁被禁用”。

## 2. 当前群聊页面通话入口

### Android

当前 Android 群聊页已经有群视频入口：

- `ChatScreenRoute(...)` 接收 `groupCallState`、`onRefreshActiveGroupCall`、`onStartGroupCall`、`onJoinGroupCall`、`onRestoreGroupCall`。
- `ChatHeader(...)` 在 `isGroupChat == true` 时显示视频按钮。
- `groupCallEntryAction(...)` 决定按钮动作：
  - 无活动通话：`START`
  - 有活动通话且本机未在通话中：`JOIN`
  - 本机已在当前群通话中：`RESTORE`
- 群聊消息列表顶部已有 `GroupCallMessageCard(...)`，用于展示正在进行的群通话卡片。
- `MainActivity.kt` 已经在发起群通话时读取 `groupApi.getGroup(targetId).members`，通过 `groupCallInviteCandidates(...)` 展示成员选择弹层。加载失败时回退到旧的直接发起。

仍需重构：

- `ChatScreen.kt` 中的群通话入口和活动卡片应拆成独立组件。
- `MainActivity.kt` 中的 `GroupCallOverlay(...)` 和 `GroupCallInviteSelectorDialog(...)` 过重，应迁移到 `feature/groupcall/ui`。
- 群通话 overlay 和一对一 `CallOverlay(...)` 并行挂载，缺少统一通话界面仲裁器。

### PC

PC 群聊页也已有群视频入口：

- `DesktopApp.kt` 中 `ChatsScreen(...)` 在 group 会话头部显示群视频按钮。
- 有活动通话时，消息区顶部显示 `DesktopGroupCallMessageCard(...)`。
- 收到邀请时显示 `DesktopGroupCallInvitePrompt(...)`。
- 群通话最小化时显示 `DesktopGroupCallMiniPrompt(...)`。
- `DesktopGroupCallPanel(...)` 在 `DesktopTab.CALL` 渲染群通话房间。
- 当前 PC 发起群通话也已读取群成员并展示 `DesktopGroupCallInviteSelectorDialog(...)`；通话中邀请更多成员已使用 `groupCallAdditionalInviteCandidates(...)`。

仍需重构：

- `DesktopApp.kt` 过大，聊天入口、邀请横幅、最小化横幅、房间、成员列表、视频网格、选择弹层都混在一个文件。
- PC 是 Tab/Panel 形态，Android 是全局 overlay，二者可以形态不同，但应由同一套产品状态驱动。

## 3. 当前多人通话状态能力

已有房间、成员、邀请、加入、拒绝、忽略、退出、继续、结束等基础状态。

### 服务端模型

`Storage.kt` 已有：

- `GroupCallSessionsTable`
  - `callId`
  - `groupId`
  - `conversationId`
  - `initiatorUserId`
  - `mediaType`
  - `status`
  - `createdAt`
  - `startedAt`
  - `endedAt`
  - `expiresAt`
- `GroupCallParticipantsTable`
  - `callId`
  - `userId`
  - `state`
  - `mediaIp`
  - `audioPort`
  - `videoPort`
  - `audioPayloadType`
  - `videoPayloadType`
  - `hasAudio`
  - `hasVideo`
  - `micEnabled`
  - `cameraEnabled`
  - `joinedAt`
  - `leftAt`
  - `updatedAt`

当前 participant 主键是 `(callId, userId)`。这只能表达“一个用户在一个房间中一份参会状态”，不能表达“同账号手机和 PC 同时入会”。如果“多端”要求同账号多设备同时在会，后续必须引入 `participantInstanceId` 或 `deviceId`。

### 共享规则

`GroupCallStateRules.kt` 已有：

- 产品态：`NO_CALL`、`INCOMING_INVITE`、`INVITE_DISMISSED_BUT_ACTIVE`、`JOINABLE_FROM_CHAT`、`JOINING`、`IN_CALL`、`MINIMIZED`、`ENDED`、`EXPIRED`、`DEGRADED`、`FAILED`
- 成员 tile 态：`VIDEO_READY`、`CAMERA_OFF`、`WAITING_VIDEO`、`INVITED`、`RINGING`、`DECLINED`、`IGNORED`、`LEFT`、`DISCONNECTED`、`MISSED`、`FAILED`、`UNKNOWN`
- 入口动作：`START`、`JOIN`、`RESTORE`
- 候选邀请：`groupCallInviteCandidates(...)`
- 通话中追加邀请候选：`groupCallAdditionalInviteCandidates(...)`
- 稍后/拒绝/离开/断线/未接/失败后可重新邀请：`reinvitableGroupCallUserIds(...)`

这些应保留，并继续作为 Android/PC 的共享产品语义来源。

### Android 状态

`GroupCallCoordinator.kt` 的 `GroupCallUiState` 已包含 `session`、`inviteVisible`、`inCall`、`isMinimized`、`isJoining`、麦克风/摄像头开关、视频启动/首帧状态、远端 ready 集合、`dismissedCallIds`、`roomUiState`。

主要问题：

- 和 PC controller 重复维护一套相似状态机。
- 状态中混合了产品语义、媒体健康、平台 UI、英文 status 字符串。
- 本地 endpoint 已改为通过 `GroupCallRtpPortSelector(baseAudioPort = 52000)` 选择候选端口，能跳过已占用的首选端口；但它是“探测后释放，再由 RTP 重新 bind”的 check-then-bind 模式，仍可能被竞态或同机多实例抢占。
- 媒体层 `AndroidGroupCallMediaAdapter.startOrUpdateVideo(...)` 在视频 RTP 启动失败时仍会抛出 `IllegalStateException` 给 coordinator；coordinator 能降级不闪退，但更优解应让 RTP/媒体层返回实际绑定端口和失败原因。

### PC 状态

`DesktopGroupCallController.kt` 的 `DesktopGroupCallState` 与 Android 类似，也包含 `session`、邀请、入会、最小化、媒体状态、远端 ready、`dismissedCallIds` 和派生 `roomUiState`。

主要问题：

- 与 Android 重复。
- 本地 endpoint 已改为通过 `GroupCallRtpPortSelector(baseAudioPort = 54000)` 选择候选端口；同样没有端口预留或实际 bind 后回填，因此只能降低 `EADDRINUSE` 概率，不能从架构上消除。
- PC 群通话 UI 逻辑仍集中在 `DesktopApp.kt`。

## 4. Android 和 PC 通话 UI 是否一致

结论：不完全一致。二者共享一部分产品语义，但 UI 架构和交互形态差异明显。

已一致：

- 群聊内发起/加入/恢复入口。
- 群聊活动通话卡片。
- 邀请、接听、拒绝、稍后、离开、最小化/恢复。
- 发起和通话中邀请更多成员都已有选择弹层。
- 成员状态、摄像头关闭、等待画面、视频失败等展示能力。
- 共享 `GroupCallRoomUiState`/`GroupCallProductState`。

不一致：

- Android 是全局 overlay；PC 是 Tab/Panel + 顶部横幅。
- Android 有切换摄像头按钮；PC 暂无对应能力。
- Android 一对一视频 UI 已拆出 `VideoCallScreen`，群通话 UI 仍在 `MainActivity.kt`；PC 一对一和群通话 UI 都主要在 `DesktopApp.kt`。
- 群通话状态字符串仍有英文直接进入 UI，例如 `Starting group call`、`Group video active`。
- 一对一和群通话之间没有统一显示优先级策略。

## 5. 信令能力矩阵

| 能力 | 当前支持度 | 证据 | 主要缺口 |
| --- | --- | --- | --- |
| 群通话发起 | 支持 | `POST /v1/groups/{groupId}/calls`、`createGroupCall(...)`、Android/PC `startCall(...)` | 活动房间唯一性只靠查询后插入，缺少数据库级 active 唯一约束 |
| 选择邀请成员 | 已支持 | `CreateGroupCallRequest.invitedUserIds`、Android/PC 选择弹层 | 选择弹层仍在顶层大文件里，未组件化 |
| 群成员收到邀请 | 支持前台 WebSocket/sync | `group_call_invite`、`SocketEventParser`、Android/PC `applyInvite` | 没有 Android 前台服务/系统通知/锁屏来电 |
| 群成员加入 | 支持 | `POST /v1/group-calls/{callId}/join` | 同账号多设备会覆盖同一 userId participant |
| 群成员拒绝 | 支持 | `POST /v1/group-calls/{callId}/reject`，状态写 `DECLINED` | `DECLINED`/`REJECTED` 命名需继续收口 |
| 群成员忽略/稍后 | 支持 | `POST /v1/group-calls/{callId}/ignore`、本地 `dismissedCallIds` | dismissed 只在内存中，重启丢失 |
| 从群聊加入正在进行的通话 | 支持 | `GET /v1/groups/{groupId}/calls/active`、活动卡片、未邀请成员 late join 测试 | 需要更稳定的群聊卡片 UX 和历史摘要 |
| 成员退出 | 支持 | `POST /v1/group-calls/{callId}/leave` | 已覆盖 active/terminal 重复 leave 幂等返回当前 session 且不重复广播；断线未自动变 `DISCONNECTED` |
| 通话继续 | 支持 | 发起人离开后，只要仍有 `JOINED` 成员，房间保持 `ACTIVE` | 需要 UI 明确“离开不是结束所有人” |
| 通话结束 | 部分支持 | 最后一个 `JOINED` 离开后服务端 `ENDED`；`/end` 当前返回 Conflict | 无主持人强制结束所有人 |
| 响铃状态 | 支持且部分幂等 | `POST /ringing`，重复 ringing 不再重复广播 | 无服务端邀请超时后自动 `MISSED` |
| 媒体状态同步 | 支持 | `POST /media-state` 同步 mic/camera | 不同步端口占用、音频不可用、解码失败、无首帧等健康原因 |

## 6. 应保留的部分

- 好友、单聊、群聊、文件消息、语音消息、视频消息流程。
- 一对一 SIP 语音/视频通话流程：Android `CallViewModel`/`CallRoute`/`VideoCallScreen`，PC `DesktopCallController`/`CallScreen`。
- 群聊基础模型：`GroupDto`、`GroupMemberDto`、`ConversationDto`、`MessageDto`、`groupConversationIdFor(...)`。
- 现有群通话 REST/WebSocket 事件名，作为兼容层继续保留。
- `GroupCallSessionDto`、`GroupCallParticipantDto`、`MediaEndpointDto`。
- `GroupCallStateRules.kt` 的共享产品规则。
- 成员选择邀请函数：`groupCallInviteCandidates(...)`、`groupCallAdditionalInviteCandidates(...)`。
- `MultiPeerRtpSession`、`MultiPeerVideoRtpSession`，作为 MVP 媒体基础保留。
- 现有自动化测试体系：`messaging-contract:test`、`messaging-client-core:test`、`messaging-server:test`、`app:testDebugUnitTest`、`desktop-client:test`、`sip-core:test`、`rtp-core:test`。

## 7. 需要重构的部分

- Android `GroupCallCoordinator` 与 PC `DesktopGroupCallController` 重复状态机。
- `GroupCallRoomUiState` 已输出基础 `surfaceMode`、`primaryAction`、`invitePolicy`、`availableControls` 和成员 tile 状态，但 Android/PC UI 仍没有完全围绕这些共享字段渲染。
- Android `MainActivity.kt` 中的群通话 overlay 和成员选择弹层。
- PC `DesktopApp.kt` 中的群通话入口、横幅、面板、成员网格、选择弹层。
- 一对一通话和群通话之间的显示优先级/冲突策略。
- 同账号多设备语义：当前以 `userId` 作为 participant 主键。
- 媒体端口已有候选选择器，但缺少“保留端口直到 RTP session 接管”或“RTP 绑定到 0 后回填真实端口”的机制，仍可能触发 `EADDRINUSE`、重启残留、同机多端冲突。
- `AudioRecord` 创建失败、RTP bind 失败、视频无首帧、解码失败还需要更细粒度降级和 UI 原因。
- `MISSED`、`DISCONNECTED`、过期、后台通知仍缺服务端/系统级治理。

## 8. 微信式目标体验

### 群聊中

- 群聊右上角保留视频入口。
- 无通话时点击进入成员选择，然后发起群视频。
- 有通话正在进行且自己未加入时，群聊中显示活动通话卡片，点击加入。
- 收到邀请后点“稍后”，本地不再反复弹邀请，但群聊卡片仍可加入。
- 自己已入会并最小化时，群聊中可恢复。

### 收到邀请

- 前台显示群视频邀请弹层/横幅：
  - 群名
  - 发起人
  - 已加入/被邀请成员摘要
  - 拒绝
  - 稍后
  - 接听
- 拒绝：服务端广播成员已拒绝。
- 稍后：仅关闭本地邀请 UI，房间继续。
- 超时未处理：服务端标记 `MISSED`，后续仍可从群聊加入。

### 通话房间

- 已加入成员展示视频 tile。
- 摄像头关闭展示头像和“摄像头已关闭”。
- 已加入但未收到首帧展示“正在等待画面”，不能无解释黑屏。
- 已邀请、响铃、拒绝、稍后、离开、断线、未接、失败都有明确状态。
- 底部控制：麦克风、摄像头、切换摄像头、邀请成员、最小化、离开。
- 离开仅表示自己退出；只要还有其他 `JOINED` 成员，房间继续。
- 最后一个 `JOINED` 成员离开后，房间结束。

## 9. 分阶段重构计划

### Phase 0: 行为冻结和测试安全网

当前已有：

- 后端集成测试覆盖群消息、群通话 create/ringing/join/media-state/reject/ignore/reinvite/leave/end。
- 后端已覆盖选择邀请、未邀请成员后续从群聊加入、空邀请开放房间。
- 后端已覆盖重复 join/ringing/reject/ignore 不重复广播。
- Android/PC controller 已覆盖发起选择邀请、通话中选择邀请、媒体启动失败降级、最小化/恢复、远端视频 ready、mic/camera 状态同步。

继续补齐：

- Android/PC UI 层入口策略测试：成员选择弹层打开、空选择提示、加载群成员失败回退。
- 一对一通话 busy 时群通话入口禁用/冲突态。
- 重复 leave 的产品语义测试：当前已覆盖 active call 内重复 leave、以及最后成员离开导致通话 `ENDED` 后再次 leave，均返回当前 session 且不重复广播事件。
- 通话中 invite 选择弹层候选规则覆盖 UI 侧。

验证：

```powershell
.\gradlew.bat :messaging-contract:test
.\gradlew.bat :messaging-server:test --tests "com.example.sip0.messaging.server.MessagingServerIntegrationTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.sip0.domain.service.GroupCallCoordinatorTest"
.\gradlew.bat :desktop-client:test --tests "com.example.sip0.desktop.DesktopGroupCallControllerTest"
```

### Phase 1: 后端房间生命周期收口

目标：服务端成为群通话生命周期唯一事实来源。

要改：

- 活动房间唯一性：事务内二次确认，最好加数据库级 active 唯一约束或等价保护。
- 抽统一生命周期转换函数：create、ringing、join、reject、ignore、leave、reinvite、media update、missed timeout、disconnected、expired、final end。
- 保留并扩展重复 leave 幂等语义：已离开的成员重复退出应返回当前 session 且不重复广播；非成员或终态下非 `LEFT` 参与者仍应按权限/状态拒绝。
- 增加 `MISSED`：被邀请后超时无 join/reject/ignore 时自动或懒触发转未接。
- 增加 `DISCONNECTED`：WebSocket 短断不等于离开，长时间无心跳才转断线。
- 明确 `/end`：MVP 保持“最后一人离开自动结束”；若要主持人结束所有人，另设权限和事件。

验证：

```powershell
.\gradlew.bat :messaging-server:test --tests "com.example.sip0.messaging.server.MessagingServerIntegrationTest"
```

### Phase 2: 信令协议语义统一

目标：WebSocket 和 sync 完整表达邀请、加入、拒绝、稍后、成员状态、媒体状态、结束。

要改：

- 保留现有事件名，新增/明确 payload 元信息：
  - `reason`
  - `actorUserId`
  - `deviceId` 或 `participantInstanceId`
  - `changedUserIds`
  - `serverTime`
- 明确广播范围：
  - `group_call_create` 给 active 群成员，用于群聊活动卡片。
  - `group_call_invite` 只给被邀请成员，用于邀请弹层。
  - `group_call_member_update` 给 active 群成员，用于成员状态同步。
- 确保离线 sync 与 WebSocket 结果一致。

验证：

```powershell
.\gradlew.bat :messaging-client-core:test
.\gradlew.bat :messaging-server:test
```

### Phase 3: 共享群通话状态核心

目标：Android 和 PC 不再各自维护重复产品状态机。

建议新增：

- `messaging-client-core/src/main/kotlin/com/example/sip0/messaging/client/core/groupcall/GroupCallControllerCore.kt`

要下沉：

- apply invite/create/join/leave/reject/ignore/member/media/end event。
- dismissed call policy。
- active call -> join fallback。
- late join。
- invite target calculation。
- product status derivation。
- control availability。

当前 `GroupCallRoomUiState` 已具备：

- `surfaceMode`: `HIDDEN`、`INVITE`、`CHAT_CARD`、`ROOM`、`FLOATING`、`ENDED`
- `primaryAction`: `ACCEPT`、`JOIN`、`RESTORE`、`NONE`
- `availableControls`: `MUTE`、`CAMERA`、`SWITCH_CAMERA`、`INVITE`、`MINIMIZE`、`LEAVE`
- `invitePolicy`: `MODAL`、`CHAT_CARD_ONLY`、`HIDDEN`
- `participants`: 成员 tile 状态、媒体 peer、本人标记、麦克风/摄像头状态

后续 Phase 3 的重点不是再新增这些字段，而是让 Android/PC controller 和 UI 真正以这份共享状态为主，减少手写 `inviteVisible`、`inCall`、`isMinimized`、`status` 字符串分支。

Android/PC controller 只保留：

- 权限申请。
- 本地 endpoint 构建。
- 媒体 port start/update/stop。
- Surface/BufferedImage 绑定。
- 平台 UI state collect。

验证：

```powershell
.\gradlew.bat :messaging-contract:test --tests "com.example.sip0.messaging.contract.GroupCallStateRulesTest"
.\gradlew.bat :messaging-client-core:test
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.sip0.domain.service.GroupCallCoordinatorTest"
.\gradlew.bat :desktop-client:test --tests "com.example.sip0.desktop.DesktopGroupCallControllerTest"
```

### Phase 4: Android 群通话 UI 组件化

目标：Android 形成移动端群视频体验：群聊入口、邀请弹层、全屏房间、最小化浮窗、成员网格、底部控制分层明确。

建议新建：

- `app/src/main/java/com/example/sip0/feature/groupcall/ui/GroupCallInviteModal.kt`
- `GroupCallRoomScreen.kt`
- `GroupCallFloatingWindow.kt`
- `GroupCallMemberGrid.kt`
- `GroupCallControls.kt`
- `GroupCallLocalPreviewPip.kt`
- `GroupCallMemberStatusSheet.kt`
- `GroupCallInviteSelectorDialog.kt`

从 `ChatScreen.kt` 拆出：

- `GroupCallEntryButton.kt`
- `GroupCallActiveCard.kt`

要改：

- 入口无通话时打开成员选择；有通话时加入/恢复。
- 发起默认选中 active 非自己成员，允许取消，允许 0 个被邀请成员创建开放房间。
- 邀请弹层由共享 `surfaceMode == INVITE` 驱动，返回键等价“稍后”。
- 房间直接消费共享 `memberTiles`，每个无画面 tile 显示原因。
- 本地预览改成可拖拽 PiP，复用一对一视频安全区域策略。
- 底部控制固定且不遮挡关键内容；邀请成员打开选择列表。
- 新增 `CallSurfaceCoordinator` 或纯函数，统一一对一来电、群邀请、群房间、最小化浮层的优先级。

验证：

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.sip0.feature.groupcall.GroupCallUiPolicyTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.sip0.GroupCallOverlayModeTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.sip0.ui.UiDisplayFormattersTest"
.\gradlew.bat :app:compileDebugKotlin
```

### Phase 5: PC 群通话 UI 对齐

目标：保留桌面布局优势，但和 Android 使用同一产品语义。

建议新建：

- `desktop-client/src/main/kotlin/com/example/sip0/desktop/groupcall/DesktopGroupCallEntryButton.kt`
- `DesktopGroupCallActiveCard.kt`
- `DesktopGroupCallInviteBanner.kt`
- `DesktopGroupCallMiniBanner.kt`
- `DesktopGroupCallInviteSelectorDialog.kt`
- `DesktopGroupCallRoomPanel.kt`
- `DesktopGroupCallMemberGrid.kt`
- `DesktopGroupCallControls.kt`
- `DesktopGroupCallMemberList.kt`

要改：

- 聊天头部入口：无通话打开成员选择，有通话加入/恢复。
- 房间布局：顶部群名和状态，中间视频网格，右侧成员状态，底部控制条。
- 邀请横幅和最小化横幅由共享 `GroupCallRoomUiState` 驱动。
- 一对一和群通话互斥/优先级显式化。
- 若 PC 不支持切换摄像头，隐藏该控制；若支持，则补 media port 能力。

验证：

```powershell
.\gradlew.bat :desktop-client:test --tests "com.example.sip0.desktop.DesktopGroupCallControllerTest"
.\gradlew.bat :desktop-client:test --tests "com.example.sip0.desktop.DesktopUiFormattersTest"
.\gradlew.bat :desktop-client:compileKotlin
```

### Phase 6: 媒体健壮性和黑屏治理

目标：手机端加入多端视频通话不闪退；端口冲突、AudioRecord 失败、无首帧、摄像头关闭、解码失败都进入可解释状态。

当前已具备：

- `GroupAudioMediaController` 对 `AudioRecord`/RTP 启动失败会回调失败并清理，不直接抛出到 caller。
- Android/PC controller 对媒体启动失败会保持通话状态并进入 `DEGRADED`。
- 部分测试已覆盖 `Cannot create AudioRecord`、`Address already in use`、媒体 startup failure。
- `GroupCallRtpPortSelector` 已在 Android `GroupCallCoordinator` 和 PC `DesktopGroupCallController` 接入：先按用户号计算首选端口，再按 4 递增尝试最多 64 组 audio/video 端口，最后回退到临时端口提供器。

仍需改：

- 动态端口绑定从“探测端口”升级为“真实占用端口”：
  - 方案 A：新增 `ReservedGroupCallPorts`，先占用 UDP socket，创建/join 成功后把 socket 转交给 RTP session。
  - 方案 B：允许 RTP session bind `0` 或候选端口，启动成功后暴露实际 `localPort`，再通过 join/media update 上报真实 endpoint。
  - 方案 C：保留当前 selector 作为兼容降级，但 RTP bind 失败时自动重选端口并重新上报。
- 同一 callId 本地只允许一个 audio RTP session 和一个 video RTP session。
- `updatePeers` 只更新 peer，不重复创建 socket。
- AudioRecord 失败应同步为本人“麦克风不可用/音频降级”，视频继续。
- `EADDRINUSE` 自动换端口；若仍失败，进入 `DEGRADED` 并显示原因。
- 每个远端 peer 建立健康状态：
  - 无 endpoint：已邀请/响铃/离开。
  - 有 endpoint 无首帧：等待画面。
  - 摄像头关闭：摄像头已关闭。
  - 解码失败：视频失败。
  - 网络断开：连接中断。

验证：

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.sip0.call.GroupAudioMediaControllerTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.sip0.domain.service.GroupCallCoordinatorTest"
.\gradlew.bat :messaging-contract:test --tests "com.example.sip0.messaging.contract.GroupCallRtpPortSelectorTest"
.\gradlew.bat :rtp-core:test
.\gradlew.bat :desktop-client:test --tests "com.example.sip0.desktop.DesktopGroupCallControllerTest"
```

### Phase 7: 群聊时间线和通话摘要

目标：让群通话成为群聊的一部分，而不是纯悬浮临时能力。

要改：

- 新增系统消息或通话摘要消息类型：
  - 群视频通话已发起。
  - 某某加入。
  - 某某退出。
  - 通话已结束，持续时间 xx:xx。
- 活动通话卡片仍由 active call 查询驱动，不依赖历史消息。
- 通话结束后显示历史摘要，不再显示活动卡片。

验证：

```powershell
.\gradlew.bat :messaging-contract:test :messaging-server:test
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :desktop-client:test
```

## 10. 最小可验收 MVP

- Android 可以从群聊右上角打开成员选择并发起群视频。
- PC 可以从群聊右上角打开成员选择并发起群视频。
- A 发起后，选中的 B/C 收到邀请。
- 未被选中的群成员能看到群聊活动通话卡片，并可后续加入。
- B 接听后进入房间，A/B 能互相看到视频或明确的等待/关闭/失败状态。
- C 拒绝后，其他成员能看到 C 已拒绝。
- C 点击稍后后，本地邀请弹层关闭，但群聊活动卡片仍可加入。
- A 离开后，如果 B/C 仍有人在通话中，房间继续。
- 最后一个 joined 成员离开后，房间结束。
- 最小化后可以回到群聊并恢复通话。
- 所有无画面 tile 都有明确原因，不出现无解释黑屏。
- `AudioRecord` 创建失败不导致进程闪退。
- RTP 端口冲突不导致进程闪退，最好自动换端口并上报实际 endpoint；至少进入可解释降级状态。
- 一对一语音和一对一视频原有流程不回退。

## 11. 必跑验证清单

自动化：

```powershell
.\gradlew.bat :messaging-contract:test
.\gradlew.bat :messaging-client-core:test
.\gradlew.bat :messaging-server:test
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :desktop-client:test
.\gradlew.bat :sip-core:test
.\gradlew.bat :rtp-core:test
.\gradlew.bat :app:compileDebugKotlin
.\gradlew.bat :desktop-client:compileKotlin
```

手工三端联调：

- Android A + Android B + PC C 同一群。
- A 选择 B/C 发起群视频。
- B 接听，C 稍后。
- C 从群聊活动卡片加入。
- B 关闭摄像头，A/C 看到 camera-off 状态。
- C 网络断开，A/B 看到 disconnected 或等待状态。
- Android 上模拟麦克风不可用，确认不闪退。
- 占用本地 RTP 端口，确认自动换端口或显示降级，不闪退。
- A 离开，B/C 通话继续。
- 最后一人离开，所有端看到通话结束。

## 12. 风险和边界

- 当前多人音视频是 P2P mesh RTP MVP，不是产品级 WebRTC/SFU 架构。三端可作为 MVP，更多成员会遇到带宽、NAT、CPU、编码、丢包、回声和音频混音问题。
- 如果要产品级群视频，后续应引入 WebRTC 或 SFU/MCU，至少需要 NAT traversal、jitter buffer、丢包恢复、带宽自适应、回声消除和设备管理。
- 当前 participant 以 `userId` 为主键；同账号手机和 PC 同时入会必须引入设备级 participant。
- 当前邀请主要依赖前台 WebSocket/sync；接近移动端来电体验需要 Android 前台服务、系统通知、锁屏/后台策略和权限治理。
- 当前过期、未接、断线最好由服务端定时任务驱动；MVP 懒触发会有体验延迟。

## 13. 推荐执行顺序

1. Phase 0：补齐当前行为安全网。
2. Phase 1 + Phase 2：先收口后端生命周期和信令语义。
3. Phase 6：优先解决手机闪退、端口冲突和黑屏根因。
4. Phase 3：下沉共享状态机，减少 Android/PC 分叉。
5. Phase 4 + Phase 5：做 Android/PC 微信式体验 UI 对齐。
6. Phase 7：补群聊时间线和通话摘要。

这个顺序优先保护现有聊天和一对一通话，同时先处理最容易导致黑屏、闪退和状态分裂的根因。
