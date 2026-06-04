# sip0 启动与联调指南

本文说明如何启动和联调 `sip0` 工程，包括：

- SIP 信令服务
- 消息后端（`messaging-server`）
- Android 客户端
- Windows 桌面客户端
- Android 与桌面端音视频通话
- 群聊多方视频通话与三端验收
- 桌面端监控页

当前工程路径：

```text
G:\study\Third\lab\sip
```

下文命令默认在该目录下、用 PowerShell 执行。

---

## 0. 快速开始（TL;DR）

```powershell
# 进入工程目录
cd G:\study\Third\lab\sip

# 一条命令拉起消息后端 + 桌面客户端（推荐）
.\scripts\start_pc.ps1
```

`start_pc.ps1` 会：先检查 `8081` 上的消息后端是否已就绪，没就绪就用 `:messaging-server:run` 在隐藏窗口里启动它并等待 `http://127.0.0.1:8081/health` 通；然后打印可供手机访问的局域网地址；最后在新窗口里用 `:desktop-client:run` 启动桌面客户端。日志在 `build\logs\pc-start\`。

参数：

- `-NoDesktop`：只起消息后端，不起桌面客户端。
- `-MessagingPort 8081`：指定消息后端端口（默认 `8081`）。

需要手动逐个启动时，见第 5–7 节。Android 端仍建议用 Android Studio 跑（第 6 节）。

---

## 1. 环境要求

- Windows
- JDK 17（直接用 Android Studio 自带的 JBR 即可；JVM 模块编译目标是 Java 11，用 17 运行没问题）
- Android Studio + Android SDK（建议用 Android Studio 自带 SDK）
- 一台 Android 真机或模拟器
- 一个可用的 SIP 服务（本仓库不含 SIP 服务端，见第 4 节）
- 桌面端做视频通话时，Windows 需要可用的摄像头和麦克风

说明：

- 命令行用的是仓库自带的 `gradlew.bat`，不需要单独装 Gradle。
- 若 Gradle 报 `local.properties` 里的 `sdk.dir` 不存在，把 `local.properties` 的 `sdk.dir` 改成本机实际的 Android SDK 路径，或在 Android Studio 里重新 Sync。
- 本机的局域网 IPv4 可用 `ipconfig` 或 `Get-NetIPAddress -AddressFamily IPv4` 查看，后面各端登录都要填这个 IP。

---

## 2. 默认端口

| 用途 | 端口 | 备注 |
| --- | --- | --- |
| SIP 信令 | `5060/UDP` | 由外部 SIP 服务提供 |
| 消息 HTTP / WebSocket | `8081/TCP` | `messaging-server`，绑定 `0.0.0.0` |
| 音频 RTP | 客户端动态分配，默认从 `50000` 段起 | UDP |
| 视频 RTP | 对应音频 RTP 端口 `+2` | UDP |

- SIP 服务和消息后端可以在同一台机器，客户端登录时填同一个 `serverIp` 即可。
- 各端会把 SIP 连到 `serverIp:5060`，消息服务连到 `serverIp:8081`。
- 消息后端端口在 `messaging-server/src/main/resources/application.conf` 里配置（`ktor.deployment.host/port`）；要换端口改这里，或运行时加 `--args="-port=9090"`。

---

## 3. 推荐启动顺序

1. 启动 SIP 服务。
2. 启动消息后端。
3. 用 Android Studio 启动 Android 客户端。
4. 启动 Windows 桌面客户端。
5. 用两个账号分别登录，例如 `100 / 100` 和 `101 / 101`。

> 用 `scripts\start_pc.ps1` 时，第 2、4 步会被一并完成。

---

## 4. 启动 SIP 服务

本仓库**不包含** SIP 服务端（`sip-core` 只是客户端用的 SIP/SDP 逻辑）。请使用外部 SIP 服务，例如 `minisipserver.exe`。

确认它在监听 `5060/UDP`：

```powershell
Get-NetUDPEndpoint -LocalPort 5060 -ErrorAction SilentlyContinue
# 或
netstat -ano -p UDP | findstr 5060
```

如果 SIP 服务不在本机，记下它所在机器的局域网 IP，后续各端登录都填这个 IP。

---

## 5. 启动消息后端

模块是 `:messaging-server`，基于 Ktor + Netty，绑定 `0.0.0.0:8081`。

```powershell
cd G:\study\Third\lab\sip
.\gradlew.bat :messaging-server:run
```

健康检查（启动成功后应返回 `{"status":"ok"}`）：

```powershell
Invoke-WebRequest -UseBasicParsing http://127.0.0.1:8081/health
```

- 数据目录：`messaging-server/data/`（相对运行时工作目录，对应 `application.conf` 的 `messaging.dataDir = "./data"`）。
- 若 `8081` 被占用，先查占用进程：

```powershell
Get-NetTCPConnection -LocalPort 8081 -State Listen | ForEach-Object {
    "{0}:{1} pid={2}" -f $_.LocalAddress, $_.LocalPort, $_.OwningProcess
}
```

---

## 6. 启动 Android 客户端

### 6.1 用 Android Studio（推荐）

1. 用 Android Studio 打开 `G:\study\Third\lab\sip`。
2. 等待 Gradle Sync 完成。
3. 选择运行配置 `app`，选真机或模拟器。
4. 点击 Run / Debug。

### 6.2 用命令行

```powershell
# 构建 debug APK
.\gradlew.bat :app:assembleDebug
# 产物：app\build\outputs\apk\debug\app-debug.apk

# 连上设备/模拟器后直接安装并运行
.\gradlew.bat :app:installDebug
```

### 登录参数

- `Username`：例如 `100`
- `Password`：例如 `100`
- `Server IP`：SIP 服务和消息后端所在机器的局域网 IP

说明：

- 登录成功后，SIP 连 `serverIp:5060`，消息模块连 `serverIp:8081`。
- 监控页只在桌面端要求，Android 端不需要。

---

## 7. 启动 Windows 桌面客户端

开发联调推荐直接用 Gradle 运行：

```powershell
cd G:\study\Third\lab\sip
.\gradlew.bat :desktop-client:run
```

需要打包成本机安装包时（基于 Compose Desktop）：

```powershell
# 当前系统对应的安装包
.\gradlew.bat :desktop-client:packageDistributionForCurrentOS
# 或只打 MSI / EXE
.\gradlew.bat :desktop-client:packageMsi
.\gradlew.bat :desktop-client:packageExe
```

登录参数：

- `SIP 用户`：例如 `101`
- `密码`：例如 `101`
- `服务器 IP`：SIP 服务和消息后端所在机器的局域网 IP

> 各端登录界面填的 `服务器 IP` 会覆盖代码里的默认值；默认值在 `DesktopCallState.serverIp`（桌面）和 Android 端对应配置里，按需修改即可。

桌面端本地数据目录：

```text
%USERPROFILE%\.sip0-desktop
```

其中监控持久化文件：

```text
%USERPROFILE%\.sip0-desktop\monitor-stats.json
```

---

## 8. Android 与 Desktop 联调

推荐账号：

- Android：`100 / 100`
- Desktop：`101 / 101`

联调步骤：

1. Android 登录 `100`。
2. Desktop 登录 `101`。
3. Android 呼叫 Desktop，先测语音。
4. Android 呼叫 Desktop，再测视频。
5. Desktop 呼叫 Android，验证反向语音 / 视频。
6. 双向发送文本、图片、音频、视频文件、普通文件。
7. 在桌面端 Monitor 页查看消息和视频通话监控数据。

---

## 8.1 群聊多方视频通话三端验收

群视频用消息服务做控制面，媒体面走局域网 RTP mesh（音频 G711，视频 H.264 over RTP），不依赖 WebRTC/SFU。三端须在同一可互通局域网，或已配好 UDP RTP 端口互通。

推荐账号：

- Android A：`100 / 100`
- Android B：`101 / 101`
- PC C：`102 / 102`

验收前确认：

- `messaging-server` 已启动，端口 `8081`。
- SIP 服务已启动，端口 `5060/UDP`。
- 两台 Android 和一台 PC 都已授权摄像头、麦克风。
- 三端登录填同一个可互通的服务器 IP。

本地构建产物：

- Android debug APK：`app/build/outputs/apk/debug/app-debug.apk`
- Desktop client：`desktop-client/build/...`（`run` 直接运行，或用上节打包命令生成安装包）
- Messaging server jar：`messaging-server/build/libs/`

核心流程：

1. Android A、Android B、PC C 分别登录。
2. 三端互加好友，创建包含 `100`、`101`、`102` 的群聊。
3. 群聊里先发一条文字，确认三端群消息同步正常。
4. Android A 在群聊页发起群视频。
5. Android B 加入，PC C 先忽略邀请。
6. 确认 A/B 能互看视频、互听音频，且 C 未加入不影响 A/B。
7. PC C 从群聊页加入正在进行的群视频。
8. 确认 A/B/C 互相能看到已加入成员的视频，音频可听。
9. 分别测试开关麦克风、开关摄像头，确认状态同步到其他端。
10. Android A 退出，确认 B/C 不被强制结束。
11. B/C 最后退出，确认通话状态和 UI 都清理干净。

详细记录见 `docs/GROUP_VIDEO_CALL_MANUAL_VALIDATION.md`；实现与自动化验证范围见 `docs/GROUP_VIDEO_CALL_MVP.md`、`docs/GROUP_VIDEO_CALL_COMPLETION_AUDIT.md`。

---

## 9. 桌面端 Monitor 页

显示内容：

- 已发送 / 已接收消息总数
- 按类型统计：`TEXT`、`IMAGE`、`AUDIO`、`VIDEO`、`FILE`
- 每种类型最近收发时间
- 最近视频通话记录（请求、接听、首帧、结束、失败时间）

持久化到：

```text
%USERPROFILE%\.sip0-desktop\monitor-stats.json
```

注意：只记录消息和通话生命周期事件，不记录每一帧视频，不在解码/渲染循环里写监控文件。点击 Reset 清空当前监控数据和持久化文件。

---

## 10. 常见问题

### 10.1 消息页不可用

通常是 SIP 登录成功、但消息后端没起或 `8081` 不通。先确认：

```powershell
Invoke-WebRequest -UseBasicParsing http://127.0.0.1:8081/health
Get-NetTCPConnection -LocalPort 8081 -State Listen -ErrorAction SilentlyContinue
```

再确认客户端填的 `Server IP` 是消息后端所在机器的 IP。手机端要用消息后端的**局域网 IP**，不是 `127.0.0.1`。

### 10.2 桌面端视频通话失败 / 对端看不到桌面画面

典型表现：手机端一直“正在等待”，桌面端日志出现 `Unknown: ... grab() ... Could not grab frame. (Has start() been called?)`。这是**桌面端摄像头抓帧失败**（`OpenCVFrameGrabber.grab()`），导致采集/编码循环退出、停止向外发送。优先检查：

- 摄像头是否被其他程序占用（Zoom / Teams / 浏览器 / 相机 App），或是否开了**第二个桌面客户端实例**抢占摄像头。
- 上一通电话的抓帧器是否没释放干净——重启桌面客户端再试。
- 摄像头索引是否正确、是不是虚拟摄像头。
- 麦克风权限和设备是否正常。
- 各端是否填了正确的 `Server IP`。
- 防火墙是否拦了 UDP RTP 端口。
- SIP SDP 里的 IP 是不是局域网可访问地址，而不是虚拟网卡 / Docker 网卡地址。

### 10.3 桌面端能显示对端视频但卡顿

收集桌面端控制台日志，关注：

- RTP FU-A 是否有 sequence gap
- `remoteNalQueueDropCount` 是否增加
- `lastRemoteFeedMs` / `lastRemoteGrabMs` / `lastRemoteFrameConvertMs`

若 `remoteNalQueueDropCount` 持续增加，说明解码端追不上输入，先降低发送端码率或分辨率再对比。

### 10.4 Monitor 页没有数据

检查：是否用桌面端收发过消息、是否发起/接听过视频通话、`%USERPROFILE%\.sip0-desktop\monitor-stats.json` 是否存在。

### 10.5 命令行日志乱码

`gradle.properties` 里设置了 `-Dfile.encoding=GBK`，Windows 中文环境下控制台输出按 GBK 编码。若用其他终端看到乱码，把终端编码切到 GBK / 936，或改该参数为 `UTF-8` 后重跑。

---

## 11. 测试命令

日常开发建议跑：

```powershell
.\gradlew.bat :rtp-core:test :desktop-client:test :app:testDebugUnitTest
```

群视频相关完整验证：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\verify_group_video_mvp.ps1
```

该脚本执行完整 Gradle 测试、汇总 JUnit 报告，结果写入 `build/reports/group-video-mvp-verification.txt`。报告通过后仍需做真实三端媒体验收。

可选的 Android 模拟器安装/启动 smoke：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\android_emulator_smoke.ps1 -Avd Small_Phone
```

只测单个模块：

```powershell
.\gradlew.bat :messaging-server:test
.\gradlew.bat :desktop-client:test
.\gradlew.bat :rtp-core:test
.\gradlew.bat :app:testDebugUnitTest
```

---

## 12. 当前建议

- 日常联调固定用 `100 / 100` 和 `101 / 101`。
- 启动顺序：SIP 服务 → 消息后端 → Android 客户端 → Desktop 客户端（或直接 `scripts\start_pc.ps1` 起后两者）。
- Android 端用 Android Studio Run/Debug，桌面端用 `:desktop-client:run`，方便看日志、复现通话/消息/监控问题。
</content>
</invoke>
