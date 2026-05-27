# Android-PC 视频通话第二轮修复计划

## 1. 当前结论

第一轮修复后，问题已经从“Android 相机 session 生命周期竞争”转移到了“视频数据已经采集并编码，但对端始终收不到可解码首帧”。

当前证据表明：

- Android 本地预览已恢复，说明相机启动主链路基本正常。
- Android 日志里出现了编码器统计，说明本地编码器持续在工作。
- Android 与 PC 两端最终都报 `Timed out waiting for remote video frame`，说明双方都没有稳定收到并渲染远端首帧。
- 这更像是媒体发送层或媒体地址层的问题，而不是 SIP 注册、消息服务、音频链路或上轮修复过的 Camera race。

## 2. 当前主假设

### 主假设 A：Android H.264 输出格式与当前 NAL 拆分逻辑不兼容

最优先怀疑点在 [app/src/main/java/com/example/sip0/media/VideoEncoder.kt](</E:/Code/Andorid/sip1/sip1/app/src/main/java/com/example/sip0/media/VideoEncoder.kt:107>)：

- 当前 `splitNalUnits()` 只按 Annex-B 起始码拆分。
- 某些 Android 编码器，尤其是不同厂商的 C2 编码器，可能输出 AVCC/长度前缀格式，而不是 Annex-B。
- 一旦输出格式与 `splitNalUnits()` 假设不一致，就会把整块数据错误地当成单个 NAL 发送，或者把 SPS/PPS/IDR 边界拆错。
- 对端 RTP 接收层只识别合法 H.264 NAL 结构，因此会一直收不到可解码首帧。

### 次假设 B：Android 本机 IP 仍可能写错到 SDP

次级风险在 [app/src/main/java/com/example/sip0/feature/call/CallViewModel.kt](</E:/Code/Andorid/sip1/sip1/app/src/main/java/com/example/sip0/feature/call/CallViewModel.kt:713>)：

- `findLanIpv4()` 仍然只是返回第一个私网 IPv4。
- 真机若同时存在 Wi-Fi、蜂窝、VPN、虚拟网卡，可能把错误地址写进 SDP。
- 该问题会导致“信令正常、音频可能正常、视频 RTP 发错地方”。

当前执行顺序应当先验证并修复主假设 A，再决定是否进入 B。

## 3. 目标

最终结果必须满足：

- Android 发起到 PC 的视频通话，双方都能看到远端画面。
- PC 发起到 Android 的视频通话，双方都能看到远端画面。
- Android 与 PC 两端都不再出现远端首帧超时。
- 第一轮修复成果不回退，即 Android 不再出现 `Session has been closed`。
- 音频通话、SIP 注册、消息连接不回退。

## 4. 非目标

遵循 `Simplicity First` 和 `Surgical Changes`，本轮不做：

- 不重写 RTP 协议实现。
- 不重写桌面端视频引擎。
- 不同时大改 Android Camera、SIP、RTP、UI。
- 不先做大规模联调脚本或监控平台。
- 不在未验证主假设前同时修改多条媒体链路。

## 5. 约束原则

### Think Before Coding

- 先把“编码输出格式不兼容”变成可复现、可断言的失败测试。
- 先确认发送侧 NAL 归一化逻辑，再决定是否动 SDP/IP 选择。
- 每一步都必须能回答“这一步为什么能更接近恢复双向视频通话”。

### Simplicity First

- 第一优先级只修 Android 编码输出归一化，不动桌面端解码器。
- 如果只需要引入一个小型纯 Kotlin NAL 解析器，就不要大改 `VideoEncoder` 结构。
- 如果主问题修复后联调恢复，就不进入 IP 兜底修复。

### Surgical Changes

- 第一轮改动尽量只集中在：
  - [VideoEncoder.kt](/E:/Code/Andorid/sip1/sip1/app/src/main/java/com/example/sip0/media/VideoEncoder.kt:12)
  - 新增一个纯 Kotlin H.264 NAL 归一化工具类
  - 必要时补最少量日志
- 第二轮兜底才考虑：
  - [CallViewModel.kt](/E:/Code/Andorid/sip1/sip1/app/src/main/java/com/example/sip0/feature/call/CallViewModel.kt:713)
  - 新增一个本机 IPv4 路由解析工具

### Goal-Driven Execution

- 所有修改都必须直接服务于“让对端收到可解码远端首帧”。
- 如果某项改动不能直接提升视频首帧成功率，就不进入当前轮次。

### 测试驱动开发

- 先补失败测试。
- 再做最小修复。
- 最后跑模块测试和真机联调。

## 6. 分阶段修复计划

### 阶段 0：冻结诊断模型

目标：

- 把本轮问题与上一轮问题彻底分开。

结论基线：

- 上一轮主问题是 Camera session race。
- 这一轮主问题更像“编码已发生，但远端拿不到合法可解码视频数据”。

观察点：

- Android 是否打印“First encoded video NAL sent”
- PC 是否打印“First remote video NAL received”
- Android 是否打印“VideoDecoder configured with SPS/PPS”
- Android/PC 超时时的诊断字段

退出条件：

- 团队对“先修编码输出归一化，再看 IP 路由”这一优先级达成一致。

### 阶段 1：先补失败测试

目标：

- 用 JVM 单测固定 H.264 输出归一化问题。

建议新增一个纯 Kotlin 工具类，例如：

- `H264NalUnitParser`
- 或 `H264NalUnitExtractor`

建议职责：

- 输入编码器 output buffer 字节数组。
- 支持 Annex-B 起始码格式。
- 支持 AVCC/长度前缀格式。
- 输出标准化后的裸 NAL 列表，不带起始码。
- 能从 codec config 数据中拆出 SPS/PPS。

建议新增测试：

1. Annex-B 单个 NAL 能正确拆出。
2. Annex-B 多个 NAL 能按边界正确拆出。
3. AVCC 长度前缀格式能正确拆出多个 NAL。
4. codec config 中的 SPS/PPS 能正确拆出。
5. 无起始码且无合法长度前缀的垃圾输入不会被误判成合法视频 NAL。
6. Key frame 到来时，SPS/PPS 仍会按既有策略先于 IDR 发出。

优先测试目录：

- 在 `app/src/test/java/com/example/sip0/media/` 下新增纯单元测试。

退出条件：

- 至少有一组测试能在当前实现下失败，并且失败能对应“长度前缀输出无法被当前逻辑正确拆分”。

### 阶段 2：最小修复 Android H.264 输出归一化

目标：

- 保证 `VideoEncoder` 无论面对 Annex-B 还是 AVCC，都能输出标准化裸 NAL。

最小改动方案：

1. 从 [VideoEncoder.kt](</E:/Code/Andorid/sip1/sip1/app/src/main/java/com/example/sip0/media/VideoEncoder.kt:199>) 提炼解析逻辑到独立工具类。
2. 让工具类先判断数据是否含有起始码。
3. 若没有起始码，则尝试按 4 字节长度前缀解析。
4. 若两种格式都不成立，则安全丢弃并打印最小必要诊断日志。
5. 保持现有编码器启动参数、RTP 打包逻辑、`requestKeyFrame()` 逻辑不变。

禁止扩大范围：

- 不改 `VideoRtpSession` 分片规则。
- 不改桌面端 `DesktopVideoCallEngine` 的解码实现。
- 不在这一阶段改 SDP builder。

退出条件：

- 新增的 H.264 归一化测试全部转绿。
- 现有 `:app:testDebugUnitTest` 全部通过。

### 阶段 3：补最少量可观测性

目标：

- 让第二轮真机联调失败时，能立刻区分是“没发出去”还是“发出去了但地址不对”。

允许增加的日志：

- Android 侧首个发送 NAL 的类型和长度。
- Android 侧 codec config NAL 是否被提取成功。
- Android 超时时打印：
  - `localCaptureStarted`
  - `firstEncodedNalLogged`
  - `firstRemoteNalLogged`
  - `remoteDecoderConfigured`
  - `firstRemoteFrameRendered`
- PC 超时时继续打印现有 `describeStartupState()`

注意：

- 不要增加大量噪声日志。
- 只记录首个关键事件和超时诊断摘要。

退出条件：

- 单次失败时，能明确判断卡在“编码/NAL 归一化”“RTP 接收”“远端解码”哪一层。

### 阶段 4：若主问题仍未解决，再进入本机 IP 兜底修复

进入条件：

- 阶段 2 完成后，Android/PC 仍然双向超时。
- 日志显示本地编码与 NAL 发送已经发生，但对端完全收不到远端 NAL。

目标：

- 让 Android 像桌面端一样按到 SIP 服务器的路由来选择本机 IPv4，而不是随便取第一个私网地址。

建议方案：

1. 参考桌面端的 `resolveDesktopLocalIpv4()` 策略：
   [DesktopCallController.kt](/E:/Code/Andorid/sip1/sip1/desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopCallController.kt:44)
2. 提炼 Android 端 `LocalIpv4Resolver`：
   - 优先通过 UDP connect 到 SIP 服务器获取路由出口地址
   - 失败时再回退到接口扫描
3. 只替换 [CallViewModel.kt](</E:/Code/Andorid/sip1/sip1/app/src/main/java/com/example/sip0/feature/call/CallViewModel.kt:713>) 这一处本机 IP 解析
4. 为纯排序/回退逻辑补 JVM 测试

退出条件：

- Android SDP 中的媒体地址与真实出口网卡一致。

### 阶段 5：端到端验收

验证顺序：

1. Android -> PC 视频通话
2. PC -> Android 视频通话
3. 双方向各连续重拨 5 次
4. 每次建立后保持 15 秒
5. 每次过程中测试静音、挂断、再次呼叫

验收标准：

- 双方都能在合理时间内显示远端画面。
- Android 不再报视频启动超时。
- PC 不再报 `Timed out waiting for remote video frame`。
- 第一轮修复成果不回退。
- 音频链路、消息链路仍然正常。

## 7. 实施顺序建议

严格按以下顺序执行：

1. 新增 H.264 NAL 归一化失败测试
2. 提炼纯 Kotlin 解析器
3. 最小修改 Android `VideoEncoder`
4. 跑 `:app:testDebugUnitTest`
5. 做一轮真机 Android <-> PC 联调
6. 只有在仍失败时，再进入 Android 本机 IP 路由解析修复

## 8. 交付判断

本轮计划完成后，应当能明确得到以下两种结果之一：

- 结果 A：通过 Android 编码输出归一化修复，双向视频恢复正常
- 结果 B：确认编码输出已正常，问题收敛到 SDP/IP 路由地址层，再进入下一小轮修复

无论哪种结果，都必须比当前状态更可验证、更可定位，而不是继续停留在“双方都超时但不知道卡在哪里”。
