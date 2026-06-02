# sip0

这是一个局域网即时通信项目，包含 Android 客户端、桌面客户端、消息服务端，以及基于 SIP/RTP 的音视频通话模块。

## 功能概览

- 账号、好友、群聊和消息通信
- Android 客户端和桌面客户端
- 一对一音视频通话
- 群视频通话邀请、加入、离开和成员状态同步
- 群视频媒体使用点对点 UDP RTP mesh：音频 G711，视频 H.264 over RTP

## 模块结构

- `app`: Android 客户端
- `desktop-client`: 桌面客户端
- `messaging-server`: Ktor 消息服务端
- `messaging-client-core`: 客户端公共通信逻辑
- `messaging-contract`: 服务端与客户端共享的数据契约
- `sip-core`: SIP/SDP 核心逻辑
- `rtp-core`: RTP 音视频传输逻辑

## 环境要求

- JDK
- Android Studio 或 Android SDK
- Gradle Wrapper

## 启动 PC 端

```powershell
.\scripts\start_pc.ps1
```

脚本会启动 `messaging-server`，检查 `8081` 是否可用，并启动 `desktop-client`。

## 单独启动消息服务端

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
.\gradlew.bat :rtp-core:test
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :desktop-client:test
```

## 注意事项

- Android、桌面端和服务端需要处于同一局域网内。
- 群视频不再依赖 LiveKit 或服务器媒体转发。
- 群视频使用点对点 RTP mesh，不设置人数硬上限；参与人数越多，对每台设备的上行、解码和网络压力越高。
