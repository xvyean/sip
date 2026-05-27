# SIP0 Call Experience Polish Design

Date: 2026-05-20

## Goal

第二轮 UI 优化聚焦通话体验。目标是在不改变 SIP 注册、呼叫状态机、RTP 媒体流、摄像头采集和音频路由逻辑的前提下，让 Android 通话界面更接近现代 IM / 视频会议产品：视频画面更沉浸、本地预览可拖拽、控制栏更轻巧，语音通话和来电/呼出状态更清晰。

这一轮以 Android 通话页为主战场。桌面端只处理明显影响观感的通话文案、乱码或状态标签问题，不做桌面视频布局大重构。

## Scope

- Android 视频通话本地预览从固定位置升级为可拖拽 PiP 悬浮窗。
- PiP 松手后吸附到最近的四个安全角落，并避开底部控制栏区域。
- 视频通话控制栏支持点击画面显示/隐藏，并使用淡入淡出或滑入滑出动效。
- 语音通话页保留第一轮暗色沉浸风格，进一步强化头像、状态、计时、控制按钮层级。
- 来电、呼出、连接中、通话中、结束等可见状态统一中文化。
- 桌面端仅做小范围通话 UI 文案修正和明显乱码清理。
- 增加可测试的纯逻辑辅助函数，覆盖 PiP 角落吸附和时间/状态展示格式。

Out of scope for this round:

- 修改 SIP、RTP、WebSocket、消息数据库或媒体传输协议。
- 桌面端三栏布局再次重构。
- 桌面端可拖拽 PiP 或群视频网格重排。
- 真正的 GPU blur / glass shader。视觉上可使用半透明深色面板和轻微层次模拟毛玻璃感。
- 新增复杂通话后台悬浮窗、系统级画中画或跨应用浮窗权限。

## User Experience

### Android Video Call

视频通话以远端画面作为主背景。用户点击空白视频区域时，底部控制栏在显示和隐藏之间切换；控制栏默认在进入通话时显示，通话稳定后可以自动淡出，用户再次点击画面即可唤回。

本地预览作为 PiP 悬浮在画面上。用户可以按住拖动，拖动过程中预览跟随手指移动；松手后预览吸附到最近的安全角落。安全角落包括左上、右上、左下、右下，但底部角落需要预留控制栏和系统导航空间，避免遮住挂断、静音、免提等关键操作。

PiP 视觉应有 16dp 左右圆角、细边框和轻微阴影。拖动时可以略微放大或提高阴影，表示它处于可移动状态。没有本地视频帧时，PiP 内显示占位头像/文字，而不是空白黑块。

### Android Voice Call

语音通话页面保持深色全屏基底。中间区域展示对方首字母头像、对方名称、状态文案和通话计时。控制区使用底部半透明 pill 面板，按钮包括静音、免提和挂断；可用状态通过背景填充或 tint 区分。

语音通话不需要自动隐藏控制栏，因为用户没有视频画面可沉浸浏览，控制操作应始终可见。

### Incoming And Outgoing States

所有用户可见状态使用中文展示，例如：

- 来电中
- 正在呼叫
- 正在连接
- 通话中
- 通话已结束
- 麦克风已关闭
- 扬声器已开启

状态文案从现有 call state 和 UI 局部状态派生，不新增业务状态。

## Android Component Design

### PiP State

新增一个 UI 层 PiP 状态模型，建议放在 `CallScreen.kt` 或邻近的 UI helper 文件中：

- `PipCorner`: `TopStart`, `TopEnd`, `BottomStart`, `BottomEnd`
- `PipDragState`: 当前角落、拖动偏移、是否正在拖动
- `snapPipToNearestCorner`: 纯函数，根据容器尺寸、PiP 尺寸、当前偏移、安全内边距计算目标角落

纯逻辑函数应可以在 JVM 单元测试中验证，不依赖 Compose runtime。

### Control Visibility

视频控制栏使用 Compose state 管理：

- 初始可见。
- 点击主视频区域切换可见性。
- 拖动 PiP 时控制栏保持当前状态，不因为拖动误触发隐藏。
- 连接中、来电、呼出等关键状态下控制栏或接听/拒绝操作始终可见。
- 仅已接通的视频通话允许自动隐藏控制栏。

动效使用 Compose 标准动画 API，例如 `AnimatedVisibility`、`fadeIn`、`fadeOut`、`slideInVertically` 和 `slideOutVertically`。实现应轻量，不引入新动画框架。

### Visual Layering

通话页层级从底到顶为：

1. 远端视频或语音背景。
2. 状态文本、头像或远端占位层。
3. 本地 PiP 预览。
4. 底部控制栏。
5. 来电/错误等临时提示。

本地 PiP 的 z-index 高于远端视频，低于关键弹层。控制栏应高于 PiP，确保紧急挂断按钮不会被遮住。

## Desktop Touch-Ups

桌面端第二轮只做小改：

- 检查通话、视频、群视频相关可见中文是否出现乱码。
- 将明显英文状态标签改为中文，保持与 Android 状态一致。
- 保留现有 `DesktopLocalPreviewBounds` 和 SwingPanel 渲染方式。
- 不在这一轮修改桌面本地预览拖拽、群视频布局或渲染管线。

## Testing And Verification

Implementation should be verified with:

- Android focused unit tests for PiP snapping and call UI display formatter helpers.
- Existing Android UI formatter tests.
- Android Kotlin/Compose compile task.
- Desktop Kotlin compile task after any desktop label touch-up.
- Desktop tests if desktop helper logic changes.

Recommended commands:

- `.\gradlew.bat :app:testDebugUnitTest --tests "com.example.sip0.ui.*"`
- `.\gradlew.bat :app:compileDebugKotlin`
- `.\gradlew.bat :desktop-client:compileKotlin`
- `.\gradlew.bat :desktop-client:test`

If Gradle, Android SDK, emulator, or local encoding issues block verification, report the exact command and failure reason.

## Implementation Notes

- Prefer small UI-layer helpers over broad design-system extraction.
- Keep PiP math deterministic and separately testable.
- Avoid changing media callback signatures unless the existing UI already exposes the required state.
- Keep all newly added Chinese strings UTF-8 readable.
- Preserve first-round theme, navigation, chat, and desktop layout changes.
- Treat control visibility and PiP dragging as local presentation state; they should not affect call lifecycle.
