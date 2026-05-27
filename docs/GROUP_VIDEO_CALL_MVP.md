# 群聊多方视频通话 MVP 说明

## 当前已实现

- 服务端新增群聊模型、群成员模型、群消息和群通话会话/参与者状态。
- 服务端新增群通话控制事件：
  - `group_call_invite`
  - `group_call_join`
  - `group_call_leave`
  - `group_call_reject`
  - `group_call_member_update`
  - `group_call_end`
- Android 和 PC 端可以解析群事件，并在会话列表中打开 `group:` 群会话。
- Android 和 PC 端可以从好友列表创建一个包含当前好友的群聊。
- Android 和 PC 端可以在群聊中发送群文字消息。
- Android 和 PC 端可以在群聊页面发起群视频通话控制会话。
- 群成员可以收到邀请，选择加入、拒绝或稍后忽略；Android/PC 控制器测试已覆盖 invite 后 ignore/reject。
- Android 和 PC 端支持未加入成员稍后从群聊页查询 active call 并加入，加入后会连接到已入会成员的媒体 endpoint。
- 已加入成员可以退出；发起人退出后，只要还有成员处于 `JOINED`，服务端通话状态保持 `ACTIVE`。
- Android 和 PC 端 UI 已提供麦克风和摄像头开关状态按钮。
- 共享 `rtp-core` 已新增多远端音频 RTP 和视频 RTP 基础能力，支持一个本地端口向多个远端发送，并能按来源 peer 拆分收到的视频 NAL；单元测试覆盖三端 loopback mesh 互发和后加入 peer update。
- Android 群通话已切换到群媒体端口：音频/视频 RTP 可发送到多个 `JOINED` 远端，远端视频按成员绑定独立 `VideoDecoder` 和 `Surface`。
- PC 群通话已切换到群媒体端口：音频 RTP 可发送到多个远端，视频 RTP 使用群视频引擎按 peer 解码到远端预览 map，并由群通话面板用网格显示。
- Android 和 PC 的群通话摄像头开关已改为只控制本地摄像头采集/编码；关闭摄像头时群 RTP 会话和远端解码继续运行，仍可接收其他成员视频。
- Android 和 PC 主动退出群通话时会停止媒体并清理本地视频状态；PC 收到服务端 leave/member update 后如果当前用户不再是 `JOINED`，也会停止媒体并清理视频状态。
- 群通话参与者状态包含 `micEnabled` 和 `cameraEnabled`；Android/PC 开关麦克风或摄像头时会调用 `POST /v1/group-calls/{callId}/media-state`，服务端通过 `group_call_member_update` 同步给群成员；两端控制器会把远端成员的 mic/camera 状态更新到当前 session。

## 当前未完成

当前 MVP 已完成群通话控制面、双端行为入口，并已补齐 Android/PC 的多远端 RTP 与多远端视频渲染结构。仍需真实多设备联调验证三人同时入会时的摄像头、编码器、H.264 参数集、音频播放叠加和端口占用表现；当前自动化测试只能覆盖控制面、事件解析、编译、RTP 层收发、摄像头开关控制器语义和麦克风/摄像头状态同步。

## 使用流程

1. 启动 `messaging-server`。
2. Android/PC 用户登录 SIP 与消息服务。
3. 互相添加好友。
4. 在 Android 或 PC 的好友页面点击 `Create Group With Friends`。
5. 在会话列表打开新出现的群聊。
6. 在群聊页面点击群视频入口：
   - Android: `Video Call` / `Join Video`
   - PC: `发起群视频` / `加入群视频`
7. 其他群成员会收到邀请，可以加入、拒绝或稍后。
8. 已加入成员可以点击麦克风、摄像头状态按钮或退出。

## 验证命令

```powershell
.\gradlew.bat :messaging-server:test :messaging-client-core:test :desktop-client:test :app:testDebugUnitTest :sip-core:test :rtp-core:test
```

已验证内容：

- 一对一好友、文字消息、文件消息服务端流程仍通过原有测试。
- 服务端群创建、群文字、群通话创建、加入、拒绝、发起人退出、最后成员退出结束通话通过集成测试。
- Android 和 PC 端群通话事件解析通过单元测试。
- Android 和 PC 端群通话控制器覆盖收到邀请后的忽略和拒绝路径。
- Android 和 PC 端群通话控制器覆盖多远端入会和关闭摄像头时保留远端视频接收状态。
- Android 和 PC 端群通话控制器覆盖从群聊页稍后加入 active call 后进入通话并启动媒体。
- Android 和 PC 端群通话控制器覆盖退出通话后的媒体停止和视频状态清理；PC 端额外覆盖 socket leave/update 导致当前用户离会时的清理路径。
- 服务端、Android 和 PC 端覆盖群通话麦克风/摄像头状态同步。
- Android 和 PC 端群通话控制器覆盖收到远端成员 mic/camera 状态更新后的 session 落地。
- Android 和 PC 端新增 UI/状态代码可编译。
- RTP 层覆盖多远端音频发送、视频发送、按来源 peer 拆分收到的视频 NAL、三端 loopback mesh 互发和后加入 peer update。

仍需人工或后续自动化验证：

- 多设备真实 Android/PC 联调。
- 多人 RTP 视频画面。
- 多人音频播放和混音。
- 摄像头/麦克风真实设备开关与媒体发送状态绑定。

可使用 `docs/GROUP_VIDEO_CALL_MANUAL_VALIDATION.md` 记录真实三端验收结果。
