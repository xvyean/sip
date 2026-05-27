# sip0

这是一个局域网即时通信项目，包含 Android 客户端、桌面客户端、消息服务端以及音视频通话相关模块。当前版本已经将群视频通话媒体层重构为 LiveKit/WebRTC，以提升视频通信的稳定性和流畅度。

## 功能概览

- 账号、好友、群聊和消息通信
- Android 客户端
- 桌面客户端
- 群视频通话邀请与加入流程
- 基于 LiveKit 自托管 WebRTC SFU 的音视频通信
- 保留旧 RTP/H.264 媒体代码作为 legacy fallback

## 模块结构

- `app`: Android 客户端
- `desktop-client`: 桌面客户端
- `messaging-server`: Ktor 消息服务端
- `messaging-client-core`: 客户端公共通信逻辑
- `messaging-contract`: 服务端与客户端共享的数据契约
- `sip-core`: SIP/通信核心逻辑
- `rtp-core`: 旧 RTP 媒体传输代码

## 环境要求

- JDK
- Android Studio 或 Android SDK
- Gradle Wrapper
- LiveKit Server

## 启动 LiveKit

当前局域网 LiveKit 地址配置为：

```text
ws://10.29.92.2:7880
```

在 LiveKit Server 所在机器上启动：

```powershell
livekit-server --dev --bind 0.0.0.0 --node-ip 10.29.92.2
```

开发模式下默认 API Key 和 Secret 为：

```text
devkey
secret
```

对应配置位于：

```text
messaging-server/src/main/resources/application.conf
```

## 启动消息服务端

```powershell
.\gradlew.bat :messaging-server:run
```

服务端默认监听：

```text
0.0.0.0:8081
```

## 运行测试

```powershell
.\gradlew.bat :messaging-server:test
.\gradlew.bat :messaging-client-core:test
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :desktop-client:test
```

## 分支说明

- `master`: 当前 LiveKit/WebRTC 重构后的版本
- `original-before-livekit`: LiveKit 重构之前的项目版本

## 注意事项

- Android、桌面端和服务端需要处于同一局域网内。
- 如果服务器 IP 变化，需要同步修改 `application.conf` 中的 `livekit.url`。
- LiveKit 服务需要在测试群视频前保持运行。
