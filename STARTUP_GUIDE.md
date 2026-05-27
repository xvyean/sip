# sip0 启动与联调指南

本文说明如何启动和联调 `sip0` 工程，包括：

- SIP 服务
- 消息后端
- Android 客户端
- Windows 桌面客户端
- Android 与桌面端视频通话
- 群聊多方视频通话 MVP 与三端验收
- 桌面端监控页

当前工程路径：

```powershell
D:\study\特色化实践\sip1\sip1
```

## 1. 环境要求

- Windows
- JDK 17
- Android Studio
- Android SDK，建议使用 Android Studio 自带 SDK
- Android 真机或模拟器
- 可用的 SIP 服务
- 如需桌面端视频通话，Windows 机器需要可用摄像头和麦克风

说明：如果命令行 Gradle 提示 `local.properties` 里的 `sdk.dir` 不存在，可以在 Android Studio 中重新同步工程，或把 `local.properties` 的 `sdk.dir` 改成当前机器实际 Android SDK 路径。

## 2. 默认端口

当前工程默认使用：

- SIP 信令：`5060/UDP`
- 消息 HTTP / WebSocket：`8081`
- 音频 RTP：客户端动态计算，默认从 `50000` 段开始
- 视频 RTP：对应音频 RTP 端口 `+2`

说明：

- SIP 服务和消息后端部署在同一台机器时，客户端登录时填写同一个 `serverIp` 即可。
- Android 和 Desktop 都会把 SIP 连接到 `serverIp:5060`。
- Android 和 Desktop 都会把消息服务连接到 `serverIp:8081`。

## 3. 推荐启动顺序

1. 启动 SIP 服务。
2. 启动消息后端。
3. 用 Android Studio 启动 Android 客户端。
4. 启动 Windows 桌面客户端。
5. 使用两个账号分别登录，例如 `100 / 100` 和 `101 / 101`。

## 4. 启动 SIP 服务

如果使用外部 SIP 服务，例如 `minisipserver.exe`，确认它正在监听：

```powershell
netstat -ano | findstr 5060
```

如果 SIP 服务不在本机，记住它所在机器的局域网 IP。后续 Android 和桌面端登录时都要填写这个 IP。

## 5. 启动消息后端

消息后端模块是 `:messaging-server`，默认监听 `8081`。

启动命令：

```powershell
cd D:\study\特色化实践\sip1\sip1
.\gradlew.bat :messaging-server:run
```

默认数据目录：

```text
messaging-server/data/
```

如果 `8081` 被占用，先检查占用进程：

```powershell
netstat -ano | findstr 8081
```

## 6. 启动 Android 客户端

推荐使用 Android Studio 调试：

1. 用 Android Studio 打开工程目录 `D:\study\特色化实践\sip1\sip1`。
2. 等待 Gradle Sync 完成。
3. 选择运行配置 `app`。
4. 选择真机或模拟器。
5. 点击 Run 或 Debug。

Android 登录参数：

- `Username`：例如 `100`
- `Password`：例如 `100`
- `Server IP`：SIP 服务和消息后端所在机器的 IP

说明：

- 登录成功后，SIP 会连接 `serverIp:5060`。
- 消息模块会连接 `serverIp:8081`。
- Android 端用于联调通话、消息和文件收发。
- 当前后台监控功能只要求在桌面端查看，Android 端不需要额外监控页。

## 7. 启动 Windows 桌面客户端

开发联调时推荐直接用 Gradle 运行：

```powershell
cd D:\study\特色化实践\sip1\sip1
.\gradlew.bat :desktop-client:run
```

桌面端登录参数：

- `SIP 用户`：例如 `101`
- `密码`：例如 `101`
- `服务器 IP`：SIP 服务和消息后端所在机器的 IP

桌面端本地数据目录：

```text
%USERPROFILE%\.sip0-desktop
```

其中监控持久化文件为：

```text
%USERPROFILE%\.sip0-desktop\monitor-stats.json
```

## 8. Android 与 Desktop 联调

推荐账号：

- Android：`100 / 100`
- Desktop：`101 / 101`

联调步骤：

1. Android 登录 `100`。
2. Desktop 登录 `101`。
3. Android 呼叫 Desktop，先测试语音通话。
4. Android 呼叫 Desktop，再测试视频通话。
5. Desktop 呼叫 Android，验证反向语音/视频通话。
6. 双向发送文本、图片、音频、视频文件、普通文件。
7. 在桌面端 Monitor 页查看消息和视频通话监控数据。

视频通话优化后，桌面端接收 Android 视频时已做这些处理：

- 去掉每帧 PNG 编码/解码转换，降低 CPU 和 GC 压力。
- RTP 接收线程与 FFmpeg decoder feed 解耦，减少接收线程被慢解码阻塞。
- RTP FU-A 分片支持轻微乱序重组，降低大 IDR 帧损坏概率。
- 视频帧状态收集下沉到通话界面，减少整棵桌面 UI 每帧重组。

## 8.1 群聊多方视频通话三端验收

群聊多方视频通话 MVP 使用消息服务做群通话控制面，媒体面使用局域网 RTP mesh，不依赖新的 WebRTC/SFU 服务。三端必须位于同一可互通局域网，或者已经配置好 UDP RTP 端口互通。

推荐账号：

- Android A：`100 / 100`
- Android B：`101 / 101`
- PC C：`102 / 102`

验收前确认：

- `messaging-server` 已启动，HTTP / WebSocket 端口为 `8081`。
- SIP 服务已启动，端口为 `5060/UDP`。
- 两台 Android 和一台 PC 都已允许摄像头、麦克风权限。
- 三端登录时填写同一个可互通的服务器 IP。

本地构建产物：

- Android debug APK：`app/build/outputs/apk/debug/app-debug.apk`
- Desktop client jar：`desktop-client/build/libs/desktop-client.jar`
- Messaging server jar：`messaging-server/build/libs/messaging-server.jar`

桌面端和消息后端联调时仍建议按前文使用 `:desktop-client:run` 和 `:messaging-server:run` 启动，便于观察控制台日志。

核心流程：

1. Android A、Android B、PC C 分别登录。
2. 三端互加好友，创建包含 `100`、`101`、`102` 的群聊。
3. 在群聊里先发送一条文字消息，确认三端群消息同步正常。
4. Android A 在群聊页面点击群视频入口发起通话。
5. Android B 选择加入，PC C 先忽略或不处理邀请。
6. 确认 A/B 能看到对方视频并听到音频，且 C 未加入不影响 A/B 通话。
7. PC C 从群聊页面点击加入正在进行的群视频。
8. 确认 A/B/C 都能看到其他已加入成员的视频画面，且音频可听。
9. 分别测试关闭/恢复麦克风、关闭/恢复摄像头，确认状态同步到其他端。
10. Android A 退出通话，确认 B/C 通话不被强制结束。
11. B/C 最后退出，确认通话状态和 UI 都清理完成。

详细记录表见 `docs/GROUP_VIDEO_CALL_MANUAL_VALIDATION.md`。实现说明和当前自动化验证范围见 `docs/GROUP_VIDEO_CALL_MVP.md`、`docs/GROUP_VIDEO_CALL_COMPLETION_AUDIT.md`。

## 9. 桌面端 Monitor 页

桌面端 Monitor 页会显示：

- 已发送消息总数
- 已接收消息总数
- 按类型统计：`TEXT`、`IMAGE`、`AUDIO`、`VIDEO`、`FILE`
- 每种类型最近收发时间
- 最近视频通话记录
- 视频通话请求、接听、首帧、结束、失败时间

监控数据会持久化到：

```text
%USERPROFILE%\.sip0-desktop\monitor-stats.json
```

注意：

- 监控只记录消息和通话生命周期事件。
- 不记录每一帧视频。
- 不会在视频解码、渲染循环里写监控文件。
- Android 端不要求提供监控 UI。

## 10. 常见问题

### 10.1 消息页不可用

通常表示：

- SIP 登录成功了；
- 但消息后端没有启动，或者 `8081` 不通。

先确认：

```powershell
netstat -ano | findstr 8081
```

再确认客户端填写的 `Server IP` 是消息后端所在机器的 IP。

### 10.2 桌面端视频通话失败

优先检查：

- Windows 摄像头是否可用。
- 摄像头是否被其他程序占用。
- 麦克风权限和设备是否正常。
- Android 和 Desktop 是否填写了正确的 `Server IP`。
- 防火墙是否拦截 UDP RTP 端口。
- SIP SDP 中的 IP 是否是局域网可访问 IP，而不是虚拟网卡或 Docker 网卡地址。

### 10.3 桌面端能显示 Android 视频但仍卡顿

优先收集桌面端控制台日志，关注：

- RTP FU-A 是否有 sequence gap。
- `remoteNalQueueDropCount` 是否增加。
- `lastRemoteFeedMs`
- `lastRemoteGrabMs`
- `lastRemoteFrameConvertMs`

如果 `remoteNalQueueDropCount` 持续增加，说明解码端仍追不上输入，应优先降低 Android 编码码率或分辨率再对比。

### 10.4 Monitor 页没有数据

检查：

- 是否使用桌面端发送或接收过消息。
- 是否发起或接听过视频通话。
- `%USERPROFILE%\.sip0-desktop\monitor-stats.json` 是否存在。
- 点击 Reset 会清空当前监控数据和持久化文件内容。

## 11. 测试命令

日常开发建议跑：

```powershell
.\gradlew.bat :rtp-core:test :desktop-client:test :app:testDebugUnitTest
```

群聊多方视频通话相关完整验证建议跑：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\verify_group_video_mvp.ps1
```

该脚本会执行完整 Gradle 测试、汇总 JUnit 报告，并把结果写入 `build/reports/group-video-mvp-verification.txt`。报告通过后，仍需完成真实 Android A / Android B / PC C 媒体验收。

可选的 Android 模拟器安装/启动 smoke：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\android_emulator_smoke.ps1 -Avd Small_Phone
```

该脚本会启动指定 AVD、安装 `app-debug.apk`、尝试启动 Android app，并写入 `build/reports/android-emulator-smoke-<AVD>.txt`。它只能验证安装/启动，不能替代三端真实音视频验收。

只测桌面端：

```powershell
.\gradlew.bat :desktop-client:test
```

只测 RTP：

```powershell
.\gradlew.bat :rtp-core:test
```

只测 Android 单元测试：

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

## 12. 当前建议

日常联调固定使用：

- `100 / 100`
- `101 / 101`

并保持启动顺序：

1. SIP 服务
2. 消息后端
3. Android 客户端
4. Desktop 客户端

Android 端建议直接用 Android Studio Run/Debug；桌面端建议用 `:desktop-client:run`。这样最方便观察日志和复现通话、消息、监控问题。
