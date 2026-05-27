# Android-PC 视频通话修复计划

## 1. 背景

当前 Android 与 PC 双向视频通话存在同一类失败现象：

- Android 端出现 `Camera: Session has been closed; further changes are illegal.`
- PC 端出现 `Timeout: Timed out waiting for remote video frame`
- 音频通话可持续，SIP 注册与消息链路基本正常

结合现有代码与日志，当前最强根因假设是：

- Android 端视频启动阶段存在相机 session 生命周期竞争
- 本地预览 `Surface` 晚到后触发重绑，旧 session 的异步回调又继续执行，导致已关闭 session 被再次操作
- Android 本地视频发送链路因此提前失败，PC 端收不到 Android 首帧，最终表现为超时

次级风险项是：

- Android 本机 IP 选择逻辑过于粗糙，可能在复杂网络环境下把错误 IP 写进 SDP

## 2. 最终目标

修复后的最终结果必须满足：

- Android 发起到 PC 的视频通话，双方都能看到远端画面
- PC 发起到 Android 的视频通话，双方都能看到远端画面
- Android 不再出现 `Session has been closed`
- PC 不再出现 `Timed out waiting for remote video frame`
- 音频通话、SIP 注册、消息功能不回退

## 3. 非目标

为遵守 `Simplicity First` 和 `Surgical Changes`，本轮明确不做：

- 不重写 SIP 协议栈
- 不重写 RTP/H.264 打包逻辑
- 不重写桌面端视频引擎
- 不做大规模 UI 改版
- 不同时处理所有潜在网络问题

只有在主问题修复后仍能稳定复现时，才进入次级风险项处理。

## 4. 约束原则

### Think Before Coding

- 先验证“Android 相机 session 竞争”是否能解释当前全部主要现象
- 先做可重复、可证伪的失败测试，再决定改动点
- 明确阶段入口和出口，避免一边改一边扩大范围

### Simplicity First

- 第一轮只修 Android 视频启动生命周期
- 优先选择延迟 preview 绑定、会话代际保护、幂等重绑等小改动
- 不为了测试方便大规模拆结构，只提炼最小必要的可测逻辑

### Surgical Changes

- 改动主要集中在：
  - `app/src/main/java/com/example/sip0/feature/call/CallViewModel.kt`
  - `app/src/main/java/com/example/sip0/call/CallManager.kt`
  - `app/src/main/java/com/example/sip0/media/CameraEngine.kt`
  - 必要时增加一个很小的纯 Kotlin 协调器类
- 桌面端仅保留观察性增强，不作为首轮主修对象

### Goal-Driven Execution

- 每个阶段只服务于“恢复双向视频通话”这个目标
- 如果某项改动不能直接提高视频启动稳定性，就不进入首轮实现

### 测试驱动开发

- 先补失败测试
- 再做最小修复
- 最后通过模块测试和真机联调验证

## 5. 优化后的实施策略

相比上一版计划，本版做了三点优化：

1. 把“主根因修复”和“次级网络兜底”明确拆成两轮，避免同时处理 Camera 与 IP 选择导致排障失焦。
2. 针对 Camera2 难以直接做 JVM 单测的问题，优先引入一个极小的“视频启动/preview 绑定协调逻辑”作为纯 Kotlin 可测层，先把时序逻辑测稳，再接入真实 CameraEngine。
3. 每个阶段都增加退出条件，避免“感觉改好了”但没有达到可交付状态。

## 6. 分阶段修复计划

### 阶段 0：冻结问题模型

目标：

- 确认首要修复对象是 Android 视频启动生命周期，而不是 SIP、消息或桌面端编码器

行动：

- 固定当前故障描述与日志判据
- 统一使用以下链路事件作为观察点：
  - 远端视频 surface 可用
  - 本地 preview surface 可用
  - Camera 打开
  - Capture session 配置完成
  - Preview 重新绑定
  - 首个编码 NAL 发出
  - 首个远端 NAL 收到
  - 首个远端 frame 渲染

退出条件：

- 所有后续改动均以“消除 Android 本地视频发送链路提前失败”为直接目标

### 阶段 1：先写失败测试

目标：

- 用测试把当前故障行为固定下来

优先测试层级：

1. 先扩展已有 ViewModel 测试
2. 再补一个小而纯的启动协调逻辑测试
3. 最后再补必要的回归测试

拟新增测试：

- `CallViewModel` 在视频通话建立时，`remoteSurface` 和 `localPreviewSurface` 任意先后到达，都不会重复启动视频链路
- 本地 preview surface 晚到时，不应触发破坏性 stop/restart
- 远端 surface 短暂销毁又恢复时，不应误杀整条视频链路
- 当旧 session 的异步回调晚到时，必须被判为过期并忽略
- 视频链路稳定启动后，`LocalCaptureStarted` 与 `FirstRemoteFrameReceived` 的状态推进必须保持正确

实现建议：

- 如果现有 `CameraEngine` 直接依赖 Android Camera2 难以单测，则提炼一个最小的纯 Kotlin 协调器，例如：
  - `VideoStartupCoordinator`
  - 或 `CameraSessionStateMachine`
- 该协调器只负责时序决策，不直接持有 Android 资源

退出条件：

- 至少有 1 个测试能在当前代码下稳定失败，并且失败能映射到当前根因假设

### 阶段 2：最小修复 Android 视频启动竞争

目标：

- 消除 Android 相机 session 的生命周期竞争

计划改动：

#### 2.1 CallManager

- 不再把“视频逻辑已开始”误等同于“可以安全附加 preview surface”
- 为本地 preview 引入 `pendingPreviewSurface` 概念：
  - preview surface 先到时先缓存
  - 等 camera capture session 真正 ready 后再消费
- 确保 `attachPreviewSurface()` 是安全且幂等的
- 确保 `startVideoMedia()` 在同一轮建立过程中只能成功启动一次

#### 2.2 CameraEngine

- 为 capture session 引入代际或活动标识
- `onConfigured()` / `onConfigureFailed()` 到来时必须先校验当前 session 是否仍然有效
- 旧 session 回调晚到时直接忽略，不再对已关闭 session 调 `setRepeatingRequest()`
- `attachPreviewSurface()` 仅在“session 已稳定、preview 确实发生变化”时才重配

#### 2.3 CallViewModel

- 仅在必要时调整 `onLocalPreviewSurfaceAvailable()` 的触发策略
- 避免 UI surface 刚创建就打断尚未完成的底层 camera 启动
- 保持 ViewModel 仍然只做编排，不侵入底层视频实现细节

退出条件：

- 新增失败测试全部转绿
- 现有视频相关回归测试不回退

### 阶段 3：补充最小观察性增强

目标：

- 让下一轮联调能快速确认卡在哪个阶段

允许的增强：

- 仅补最小必要日志，不做无关日志泛滥
- 日志必须能回答三个问题：
  - Android 是否真正开始采集本地视频
  - Android 是否真正发出首个编码 NAL
  - PC 是否真正收到 Android 的首个远端 NAL/首帧

建议日志点：

- Camera session generation / current generation
- Preview surface attach 被接受或被忽略
- First encoded NAL sent
- First remote NAL received
- First remote frame rendered

退出条件：

- 单次联调失败时，能够仅凭关键日志快速判断是 Camera、发送链路、还是接收链路失败

### 阶段 4：端到端联调验收

目标：

- 验证真实修复结果满足最终目标

联调顺序：

1. Android -> PC 视频通话
2. PC -> Android 视频通话
3. 双方向各连续重拨 5 次
4. 每次建立后保持 15 秒以上
5. 每次挂断后再次拨打，确认可重复建立

必查项：

- Android 本地预览是否稳定出现
- Android 是否持续发送视频，不在建立后几秒内自杀
- PC 是否能在合理时间内显示 Android 远端画面
- Android 是否能持续接收并显示 PC 远端画面
- 挂断后再次拨打是否仍正常

退出条件：

- 双向互拨全部成功
- 连续重拨无复发
- 无新增音频回退

## 7. 次级风险处理条件

只有当阶段 2 和阶段 4 完成后仍存在以下现象，才进入第二轮修复：

- 某些网络环境下偶发“通话建立但永远收不到远端视频”
- Android/PC 不在同一网络环境时表现不稳定
- 日志显示 Android 已成功启动本地视频采集与编码，但对端依旧收不到视频

第二轮再处理：

- Android 本机 IP 选择逻辑
- 参考桌面端“按路由解析本地 IPv4”的方式做最小对齐

## 8. 验收标准

本计划完成后，以下条件必须同时成立：

- Android 与 PC 可双向正常视频互通
- Android 不再出现 `Session has been closed`
- PC 不再出现远端视频首帧超时
- Android 与 PC 的本地预览和远端画面都能稳定显示
- 连续多轮重拨后仍稳定
- 音频通话、SIP 注册、消息连接不回退

## 9. 实施顺序建议

推荐严格按以下顺序执行：

1. 扩展失败测试
2. 提炼最小协调逻辑
3. 小范围修改 `CallManager`
4. 小范围修改 `CameraEngine`
5. 必要时微调 `CallViewModel`
6. 补最小观察性日志
7. 跑测试
8. 做真机与 PC 联调

不要跳步，不要在第一轮同时修 Camera 与 IP 选择。
