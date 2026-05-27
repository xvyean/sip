# 群聊多方视频通话完成度审计

更新时间：2026-05-19

## 目标拆解

本功能的完成标准不是单纯编译通过，而是：

1. 群聊内可以发起群视频通话。
2. 群成员可以收到邀请，并选择加入、拒绝或忽略。
3. 未加入成员可以稍后从群聊页加入正在进行的通话。
4. 多个已加入成员之间可以看到彼此视频并听到音频。
5. 支持麦克风、摄像头、退出通话。
6. 发起人退出后，只要仍有其他成员在通话中，通话不被强制结束。
7. Android 和 PC 行为一致。
8. 不破坏好友、文字聊天、文件消息、一对一语音、一对一视频。
9. 有必要的测试、类型检查或最小验证脚本。

## 已有证据

| 需求 | 当前证据 | 状态 |
| --- | --- | --- |
| 群聊入口和发起群视频 | Android `ChatScreen` / PC `DesktopApp` 已有群视频按钮，控制器调用群通话接口 | 已实现，编译验证 |
| 邀请、加入、拒绝、忽略 | Android `GroupCallOverlay`、PC `DesktopGroupCallPanel` 和 WebSocket 事件处理已接入；两端控制器测试覆盖 invite 后 ignore/reject | 已自动化验证控制面 |
| 稍后加入进行中通话 | Android/PC 均有 active call 查询和 join 入口；控制器测试覆盖从群聊页拉取 active call 后加入并启动媒体 | 已自动化验证控制面 |
| 发起人退出不强制结束 | 服务端集成测试覆盖发起人退出后仍保持 active，最后成员退出才结束 | 已自动化验证 |
| 多远端 RTP 基础 | `rtp-core` 新增 `MultiPeerRtpSession`、`MultiPeerVideoRtpSession`，覆盖三端 loopback mesh 互发和后加入 peer update | 已自动化验证 |
| Android 多远端媒体结构 | `AndroidGroupCallMediaAdapter` 使用多远端 RTP，远端按 userId 绑定 `VideoDecoder` / `Surface` | 已编译验证，需真机 |
| PC 多远端媒体结构 | `DesktopGroupVideoEngine` 使用多远端 RTP，远端按 userId 解码到 preview map，UI 网格显示 | 已编译和 Swing 绘制测试，需真机 |
| 摄像头开关 | Android `GroupCallCoordinatorTest`、PC `DesktopGroupCallControllerTest` 覆盖关闭摄像头只停本地采集，不调用整路视频停止，远端视频接收状态保留 | 已自动化验证控制器语义，真实设备仍需验收 |
| 退出/被服务端更新为非 JOINED 后状态清理 | Android/PC 控制器测试覆盖主动退出后停止媒体并清理视频 ready 状态；PC 测试额外覆盖 socket leave/update 后清理状态 | 已自动化验证 |
| 麦克风/摄像头状态同步 | `GroupCallParticipantDto` 增加 `micEnabled` / `cameraEnabled`，`POST /v1/group-calls/{callId}/media-state` 更新状态并广播 `group_call_member_update`；服务端、Android、PC 测试覆盖本端发布和远端接收落地 | 已自动化验证 |
| 兼容现有一对一通话 | 未删除一对一 `CallManager` / `DesktopCallController`，完整 Gradle 测试通过 | 已自动化验证 |
| 文档 | `docs/GROUP_VIDEO_CALL_MVP.md` 记录使用流程和实现边界 | 已完成 |

## 已运行验证

```powershell
.\gradlew.bat :messaging-server:test :messaging-client-core:test :desktop-client:test :app:testDebugUnitTest :sip-core:test :rtp-core:test
```

结果：`BUILD SUCCESSFUL`

本轮复核另用强制重跑命令确认测试不是仅命中 Gradle 缓存：

```powershell
.\gradlew.bat --rerun-tasks :messaging-server:test :messaging-client-core:test :desktop-client:test :app:testDebugUnitTest :sip-core:test :rtp-core:test
```

结果：`BUILD SUCCESSFUL in 49s`，`54 actionable tasks: 54 executed`。JUnit XML 汇总：`25` 个测试报告，`109` 个测试，`0` failures，`0` errors，`0` skipped。

后续补充了最小验证脚本：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\verify_group_video_mvp.ps1
```

脚本已实际运行通过，输出：`BUILD SUCCESSFUL in 37s`，`54 actionable tasks: 54 executed`，`JUnit summary: reports=25 tests=109 failures=0 errors=0 skipped=0`。脚本同时明确提示仍需真实 Android A + Android B + PC C 媒体验收。

脚本会生成固定验证报告：`build/reports/group-video-mvp-verification.txt`。本轮用 `-SkipRerun` 验证报告生成逻辑，报告内容为：`tests=109`，`failures=0`，`errors=0`，`remainingGate=real Android A + Android B + PC C media validation`。

本轮还构建了本地调试产物：

```powershell
.\gradlew.bat :app:assembleDebug :desktop-client:jar :messaging-server:jar
```

结果：`BUILD SUCCESSFUL in 16s`。产物包括 `app/build/outputs/apk/debug/app-debug.apk`、`desktop-client/build/libs/desktop-client.jar`、`messaging-server/build/libs/messaging-server.jar`。桌面端和消息后端联调仍建议使用 Gradle `run` 任务启动，以便保留控制台日志。

本轮实际检查了当前环境的设备条件：`adb` 未加入 PATH，但 `local.properties` 指向的 SDK 中存在 `C:\Users\tianq\AppData\Local\Android\Sdk\platform-tools\adb.exe`；执行该 adb 的 `devices` 命令返回空列表。因此当前环境没有正在运行或已连接的 Android A / Android B，无法完成真实三端媒体验收。SDK emulator 可列出两个 AVD：`Medium_Phone_API_36.1`、`Small_Phone`，两者均启用音频输入和摄像头配置，可用于安装/启动 smoke，但不能替代真实双 Android 设备的摄像头和音频验收。PC C 侧能看到 `USB2.0 HD UVC WebCam` 摄像头，以及麦克风、扬声器/耳机音频端点，状态均为 `OK`。

尝试用 `scripts/android_emulator_smoke.ps1 -Avd Small_Phone` 启动 Android smoke。结果失败，脚本生成 `build/reports/android-emulator-smoke-Small_Phone.txt` 及 emulator stdout/stderr 日志。关键错误：`Not enough space to create userdata partition. Available: 5931.88 MB ... need 7372.80 MB.` 因此当前环境连 AVD 安装/启动 smoke 也无法完成。

覆盖范围：

- 服务端群创建、群消息、群通话创建/加入/拒绝/退出/结束。
- Android 和 PC WebSocket 群通话事件解析。
- Android/PC 收到群通话邀请后可以本地忽略，或调用 reject 接口拒绝并隐藏邀请。
- PC 群通话控制器把多个 joined 远端传给群媒体端口。
- PC 群视频网格 Swing 绘制。
- Android/PC 关闭摄像头时保留群视频接收状态，不停止整路群视频媒体。
- Android/PC 从群聊页稍后加入 active call 后会发布本端 endpoint、进入 `inCall`，并把已 `JOINED` 的远端传给媒体端口。
- Android/PC 主动退出时停止群媒体并清理视频状态；PC 收到 socket leave/member update 导致当前用户不再 `JOINED` 时也会清理媒体状态。
- Android/PC 关闭麦克风、关闭摄像头会通过群通话控制接口同步 `micEnabled` / `cameraEnabled` 给其他成员。
- Android/PC 收到远端成员 `group_call_member_update` 后，会把远端 `micEnabled` / `cameraEnabled` 更新到当前 session 参与者状态。
- RTP 层多远端音频发送、视频发送、视频按来源 peer demux，并新增三端 loopback mesh 与后加入成员收发验证。
- Android/PC 编译和现有单元测试。

## Prompt-to-artifact checklist

| 明确要求 | 证据 | 审计状态 |
| --- | --- | --- |
| 群聊页发起视频通话入口 | Android `ChatScreen.kt`，PC `DesktopApp.kt` 群聊按钮 | 已实现 |
| 群成员加入、拒绝、忽略 | Android `GroupCallOverlay`，PC `DesktopGroupCallPanel`，服务端 join/reject 端点；两端控制器 invite ignore/reject 测试 | 已实现并自动化覆盖控制面 |
| 未加入成员稍后加入 | Android/PC active call 查询和 join 入口，服务端 `GET /v1/groups/{groupId}/calls/active`；两端控制器测试覆盖 late join 后启动媒体 | 已实现并自动化覆盖控制面 |
| 已加入成员看到/听到其他成员 | Android/PC 多远端 RTP、视频解码和 UI 网格结构；`rtp-core` 多 peer 与三端 loopback 测试 | 代码和 RTP 单元测试已覆盖，真实三端媒体未验收 |
| 开关麦克风、摄像头、退出 | Android/PC 控制器和媒体端口，`/media-state` 状态同步，leave 端点 | 控制面已自动化覆盖，真实设备开关仍需验收 |
| 发起人退出不强制结束 | `MessagingServerIntegrationTest.groupMessagingAndGroupCallControlFlowWorks` | 已自动化覆盖 |
| Android 和 PC 行为一致 | 两端均有群通话入口、邀请、加入、拒绝、忽略、退出、mic/camera 状态同步 | 已实现并编译/单元测试覆盖 |
| 不破坏现有好友、文字、文件、一对一语音/视频 | 原有服务端、Android、PC、SIP/RTP 测试随全量命令通过；一对一代码未删除 | 已回归自动化覆盖 |
| 后端房间/状态/通知接口 | `GroupCallSessionsTable`、`GroupCallParticipantsTable`、Ktor group call routes | 已实现 |
| 信令事件 | `group_call_invite/join/leave/reject/member_update/end` | 已实现并解析测试覆盖 |
| 手机端多人视频页面和状态管理 | `MainActivity.kt` overlay，`GroupCallCoordinator.kt`，`AndroidGroupCallMediaPort.kt` | 已实现，真机媒体未验收 |
| PC 端多人视频页面和状态管理 | `DesktopGroupCallController.kt`，`DesktopGroupCallPanel`，`DesktopGroupVideoEngine.kt` | 已实现，真机媒体未验收 |
| README 或新增文档 | `STARTUP_GUIDE.md`、`docs/GROUP_VIDEO_CALL_MVP.md`、`docs/GROUP_VIDEO_CALL_MANUAL_VALIDATION.md`、`scripts/verify_group_video_mvp.ps1` 和本审计文档 | 已更新 |
| Build/lint/test 或最接近验证 | 全量 Gradle 测试命令和 `scripts/verify_group_video_mvp.ps1` 均 `BUILD SUCCESSFUL` | 已验证 |

## 未被自动化完全覆盖

以下项目仍需真实设备联调，不能仅凭 JVM/Android unit test 判定完成：

1. Android A、Android B、PC C 三端同时加入同一群视频通话。
2. 三端摄像头是否都能正常打开、编码、发送。
3. 多个远端 H.264 SPS/PPS/IDR 到达顺序是否能让每个 decoder 稳定出首帧。
4. 多路音频同时到达时，当前简单播放写入是否满足可听性，是否需要显式混音。
5. 同一局域网内多端端口分配是否冲突。
6. Android/PC 摄像头关闭后，本地采集停止但远端视频接收在真实设备上是否稳定。

## 当前阻塞条件

### 已完成的分析

- 已确认项目没有引入 WebRTC/SFU，群通话 MVP 采用消息服务控制面 + 局域网 RTP mesh 媒体面的实现边界。
- 已确认后端具备群、群成员、群消息、群通话会话、群通话参与者状态模型。
- 已确认 Android 和 PC 均已接入群聊入口、群视频入口、邀请/加入/拒绝/忽略/退出、麦克风/摄像头状态同步和多人视频 UI 容器。
- 已确认自动化测试覆盖服务端三成员控制面、一个成员拒绝不影响其他成员、发起人退出不强制结束、RTP 三端 loopback mesh、Android/PC 控制器状态清理。

### 已尝试的路径

- 运行服务端、client core、PC、Android unit、SIP、RTP 全量相关 Gradle 测试。
- 增加 RTP 三端 loopback 测试，模拟 3 个端点全互发和后加入 peer update。
- 增加 Android/PC 控制器 late join 测试，模拟未加入成员从群聊页加入 active call 并连上已加入远端。
- 增加 Android/PC 控制器 invite ignore/reject 测试，模拟收到邀请后的忽略和拒绝路径。
- 增加 Android/PC 控制器退出通话后的媒体停止和视频状态清理测试。
- 增加 Android/PC 控制器远端 mic/camera 状态接收测试，模拟收到 `group_call_member_update` 后更新 session participant。
- 增加 PC socket leave/member update 导致当前用户不再 `JOINED` 时的状态清理测试。

### 阻塞原因

当前环境没有真实 Android A、Android B、PC C 三端设备联调条件，也没有可替代真实摄像头、麦克风、H.264 硬解/软解和局域网端口占用行为的端到端媒体测试环境。因此无法安全断言“真实用户能同时看到彼此视频并听到音频”已经完成。

### 需要补充的具体信息或条件

- 可运行 Android 客户端的两台设备或模拟器，并允许摄像头/麦克风权限。
- 一台可运行 PC 客户端的 Windows 设备，并具备可用摄像头/麦克风。
- 三端位于同一可互通局域网，或提供明确的端口转发/NAT 规则。
- 可用于三端登录的测试账号，例如 `100`、`101`、`102`，以及消息服务和 SIP 服务的实际地址。
- 按下方手工验收步骤执行后的结果，包括首帧是否稳定、音频是否可听、摄像头关闭后远端接收是否保持。

## 手工验收步骤

可直接使用 `docs/GROUP_VIDEO_CALL_MANUAL_VALIDATION.md` 作为验收记录表。

1. 启动 `messaging-server`。
2. Android A 登录用户 100，Android B 登录用户 101，PC C 登录用户 102。
3. 三端互加好友，创建包含 100/101/102 的群聊。
4. A 在群聊中发起视频通话。
5. B 选择加入，C 先忽略；确认 A/B 可通话，C 可从群聊页加入。
6. C 加入后确认 A/B/C 三端都出现多远端画面，且至少能听到其他端音频。
7. B 关闭麦克风、关闭摄像头、再恢复，确认状态同步。
8. A 退出，确认 B/C 通话不被强制结束。
9. B/C 最后退出，确认通话结束事件同步到所有端。
10. 回归一对一语音、一对一视频、文字消息、文件消息。

## 当前结论

代码层面的 MVP 结构已补齐，并通过现有自动化验证；但缺少三端真实音视频联调证据。因此当前不能把目标标记为完全完成。
