# SIP0 Call Experience Polish Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Polish the SIP0 Android call experience with draggable video PiP, animated video controls, localized call states, and small desktop call-label touch-ups.

**Architecture:** Keep all protocol and media behavior unchanged. Add pure UI helper functions for PiP placement and status labels, test those helpers on the JVM, then wire them into the existing Compose call screens. Desktop work stays limited to text formatting in the existing `DesktopApp.kt` call panel and `DesktopUiFormatters.kt`.

**Tech Stack:** Kotlin, Jetpack Compose Material 3, Compose animation APIs, Compose pointer input, JUnit 4 for Android JVM tests, JUnit 5 for desktop tests, Gradle wrapper.

---

## File Structure

- Modify `app/src/main/java/com/example/sip0/ui/UiDisplayFormatters.kt`
  - Add `PipCorner`, `PipSafeArea`, `PipPoint`, `pipOffsetForCorner`, `nearestPipCorner`, and `callStatusLabel`.
- Modify `app/src/test/java/com/example/sip0/ui/UiDisplayFormattersTest.kt`
  - Add tests for PiP corner snapping, safe bottom inset placement, and call status localization.
- Modify `app/src/main/java/com/example/sip0/feature/call/CallRoute.kt`
  - Replace the private call status localization with the shared `callStatusLabel`.
- Modify `app/src/main/java/com/example/sip0/ui/CallScreen.kt`
  - Add draggable local preview PiP.
  - Add animated show/hide video controls.
  - Refine voice-call and call control labels without changing callbacks.
- Modify `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopUiFormatters.kt`
  - Add desktop call state/status helper labels.
- Modify `desktop-client/src/test/kotlin/com/example/sip0/desktop/DesktopUiFormattersTest.kt`
  - Test desktop call labels.
- Modify `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopApp.kt`
  - Use desktop helper labels for call panels and group video placeholders.

Git commits are skipped in this workspace because `git rev-parse --show-toplevel` returns `fatal: not a git repository`.

---

### Task 1: Android PiP And Call Label Helpers

**Files:**
- Modify: `app/src/main/java/com/example/sip0/ui/UiDisplayFormatters.kt`
- Test: `app/src/test/java/com/example/sip0/ui/UiDisplayFormattersTest.kt`

- [ ] **Step 1: Add failing tests for PiP and status labels**

Add these tests to `UiDisplayFormattersTest`:

```kotlin
@Test
fun pipOffsetUsesSafeAreaForEachCorner() {
    val safeArea = PipSafeArea(start = 16, top = 24, end = 16, bottom = 120)

    assertEquals(PipPoint(16, 24), pipOffsetForCorner(PipCorner.TopStart, 400, 800, 100, 140, safeArea))
    assertEquals(PipPoint(284, 24), pipOffsetForCorner(PipCorner.TopEnd, 400, 800, 100, 140, safeArea))
    assertEquals(PipPoint(16, 540), pipOffsetForCorner(PipCorner.BottomStart, 400, 800, 100, 140, safeArea))
    assertEquals(PipPoint(284, 540), pipOffsetForCorner(PipCorner.BottomEnd, 400, 800, 100, 140, safeArea))
}

@Test
fun nearestPipCornerSnapsByDraggedPreviewCenter() {
    val safeArea = PipSafeArea(start = 16, top = 24, end = 16, bottom = 120)

    assertEquals(PipCorner.TopStart, nearestPipCorner(20, 30, 400, 800, 100, 140, safeArea))
    assertEquals(PipCorner.TopEnd, nearestPipCorner(280, 30, 400, 800, 100, 140, safeArea))
    assertEquals(PipCorner.BottomStart, nearestPipCorner(20, 560, 400, 800, 100, 140, safeArea))
    assertEquals(PipCorner.BottomEnd, nearestPipCorner(280, 560, 400, 800, 100, 140, safeArea))
}

@Test
fun callStatusLabelLocalizesKnownStatuses() {
    assertEquals("未登录", callStatusLabel("Not logged in"))
    assertEquals("正在呼叫", callStatusLabel("Calling"))
    assertEquals("正在连接", callStatusLabel("Starting video"))
    assertEquals("通话中", callStatusLabel("In call"))
    assertEquals("视频通话中", callStatusLabel("Video call active"))
    assertEquals("通话已结束", callStatusLabel("Call ended"))
    assertEquals("通话失败：network", callStatusLabel("Call failed: network"))
    assertEquals("自定义状态", callStatusLabel("自定义状态"))
}
```

- [ ] **Step 2: Run tests to verify they fail before implementation**

Run:

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.sip0.ui.UiDisplayFormattersTest"
```

Expected: failure because `PipSafeArea`, `PipPoint`, `PipCorner`, `pipOffsetForCorner`, `nearestPipCorner`, and `callStatusLabel` are not defined yet.

- [ ] **Step 3: Add helper implementation**

Add this code to `UiDisplayFormatters.kt` after the existing message helpers:

```kotlin
enum class PipCorner {
    TopStart,
    TopEnd,
    BottomStart,
    BottomEnd
}

data class PipSafeArea(
    val start: Int,
    val top: Int,
    val end: Int,
    val bottom: Int
)

data class PipPoint(
    val x: Int,
    val y: Int
)

fun pipOffsetForCorner(
    corner: PipCorner,
    containerWidth: Int,
    containerHeight: Int,
    pipWidth: Int,
    pipHeight: Int,
    safeArea: PipSafeArea
): PipPoint {
    val minX = safeArea.start.coerceAtLeast(0)
    val minY = safeArea.top.coerceAtLeast(0)
    val maxX = (containerWidth - safeArea.end - pipWidth).coerceAtLeast(minX)
    val maxY = (containerHeight - safeArea.bottom - pipHeight).coerceAtLeast(minY)
    return when (corner) {
        PipCorner.TopStart -> PipPoint(minX, minY)
        PipCorner.TopEnd -> PipPoint(maxX, minY)
        PipCorner.BottomStart -> PipPoint(minX, maxY)
        PipCorner.BottomEnd -> PipPoint(maxX, maxY)
    }
}

fun nearestPipCorner(
    draggedX: Int,
    draggedY: Int,
    containerWidth: Int,
    containerHeight: Int,
    pipWidth: Int,
    pipHeight: Int,
    safeArea: PipSafeArea
): PipCorner {
    val candidates = PipCorner.entries.associateWith {
        pipOffsetForCorner(it, containerWidth, containerHeight, pipWidth, pipHeight, safeArea)
    }
    val draggedCenterX = draggedX + pipWidth / 2
    val draggedCenterY = draggedY + pipHeight / 2
    return candidates.minBy { (_, point) ->
        val centerX = point.x + pipWidth / 2
        val centerY = point.y + pipHeight / 2
        val dx = draggedCenterX - centerX
        val dy = draggedCenterY - centerY
        dx * dx + dy * dy
    }.key
}

fun callStatusLabel(status: String): String {
    return when {
        status.equals("Not logged in", ignoreCase = true) -> "未登录"
        status.equals("Logging in", ignoreCase = true) -> "正在登录"
        status.equals("SIP registered", ignoreCase = true) -> "SIP 已注册"
        status.startsWith("Registration failed:", ignoreCase = true) -> "注册失败：${status.substringAfter(':').trim()}"
        status.equals("SIP registration timed out", ignoreCase = true) -> "SIP 注册超时"
        status.equals("SIP ready", ignoreCase = true) -> "SIP 已就绪"
        status.equals("Logged in", ignoreCase = true) -> "已登录"
        status.equals("Logged out", ignoreCase = true) -> "已退出登录"
        status.startsWith("SIP ready, messaging unavailable:", ignoreCase = true) ->
            "SIP 已就绪，消息服务不可用：${status.substringAfter(':').trim()}"
        status.equals("Incoming video call", ignoreCase = true) -> "收到视频来电"
        status.equals("Incoming call", ignoreCase = true) -> "收到语音来电"
        status.equals("Remote ringing", ignoreCase = true) -> "对方振铃中"
        status.equals("Starting video", ignoreCase = true) -> "正在连接"
        status.equals("In call", ignoreCase = true) -> "通话中"
        status.equals("Starting video call", ignoreCase = true) -> "正在发起视频通话"
        status.equals("Calling", ignoreCase = true) -> "正在呼叫"
        status.equals("Video failed", ignoreCase = true) -> "视频失败"
        status.equals("Video call active", ignoreCase = true) -> "视频通话中"
        status.startsWith("Call failed:", ignoreCase = true) -> "通话失败：${status.substringAfter(':').trim()}"
        status.equals("Call ended", ignoreCase = true) -> "通话已结束"
        status.equals("Call rejected", ignoreCase = true) -> "已拒绝来电"
        status.equals("Remote hangup", ignoreCase = true) -> "对方已挂断"
        status.equals("Connecting messaging", ignoreCase = true) -> "正在连接消息服务"
        status.equals("Unable to resolve local IPv4", ignoreCase = true) -> "无法解析本机 IPv4"
        status.equals("Missing local IP", ignoreCase = true) -> "缺少本机 IP"
        status.equals("Please log in to SIP first", ignoreCase = true) -> "请先完成 SIP 登录"
        status.startsWith("Switch camera failed:", ignoreCase = true) -> "切换摄像头失败：${status.substringAfter(':').trim()}"
        else -> status
    }
}
```

- [ ] **Step 4: Run focused Android formatter tests**

Run:

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.sip0.ui.UiDisplayFormattersTest"
```

Expected: pass.

---

### Task 2: Share Android Call Status Labels

**Files:**
- Modify: `app/src/main/java/com/example/sip0/feature/call/CallRoute.kt`

- [ ] **Step 1: Replace private localization with shared helper**

Add this import:

```kotlin
import com.example.sip0.ui.callStatusLabel
```

Change the login status line to:

```kotlin
Text(callStatusLabel(status), style = MaterialTheme.typography.bodyMedium)
```

Delete the private `localizeCallStatus(status: String): String` function at the bottom of `CallRoute.kt`.

- [ ] **Step 2: Run Android formatter tests again**

Run:

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.sip0.ui.UiDisplayFormattersTest"
```

Expected: pass.

---

### Task 3: Android Video PiP And Control Animation

**Files:**
- Modify: `app/src/main/java/com/example/sip0/ui/CallScreen.kt`

- [ ] **Step 1: Add Compose imports**

Add imports for:

```kotlin
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.onSizeChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
```

- [ ] **Step 2: Add PiP and control state in `VideoCallScreen`**

Inside `VideoCallScreen`, before the root `Box`, add:

```kotlin
var containerSize by remember { mutableStateOf(IntSize.Zero) }
var pipSize by remember { mutableStateOf(IntSize.Zero) }
var pipCorner by remember { mutableStateOf(PipCorner.TopEnd) }
var pipDragOffset by remember { mutableStateOf<PipPoint?>(null) }
var controlsVisible by remember { mutableStateOf(true) }
var isDraggingPip by remember { mutableStateOf(false) }
val controlsCanAutoHide = videoReady && isRemoteVideoReady && videoErrorMessage.isNullOrBlank()

LaunchedEffect(controlsCanAutoHide, controlsVisible, isDraggingPip) {
    if (controlsCanAutoHide && controlsVisible && !isDraggingPip) {
        delay(4_000)
        if (!isDraggingPip) {
            controlsVisible = false
        }
    }
}
```

- [ ] **Step 3: Make the root video area clickable and measurable**

Change the root `Box` modifier to:

```kotlin
Modifier
    .fillMaxSize()
    .background(Color.Black)
    .onSizeChanged { containerSize = it }
    .clickable(
        indication = null,
        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    ) {
        if (!isDraggingPip) {
            controlsVisible = !controlsVisible
        }
    }
```

- [ ] **Step 4: Replace fixed local preview with draggable PiP**

Replace the fixed `.align(Alignment.TopEnd).padding(...).width(100.dp).height(140.dp)` local preview block with a `LocalPreviewPip` composable that:

```kotlin
val safeArea = PipSafeArea(
    start = 16,
    top = 72,
    end = 16,
    bottom = if (controlsVisible) 180 else 40
)
val snappedPip = if (containerSize != IntSize.Zero && pipSize != IntSize.Zero) {
    pipOffsetForCorner(pipCorner, containerSize.width, containerSize.height, pipSize.width, pipSize.height, safeArea)
} else {
    PipPoint(0, 0)
}
val pipPoint = pipDragOffset ?: snappedPip
val pipElevation by animateDpAsState(if (isDraggingPip) 12.dp else 4.dp, label = "pipElevation")

Box(
    modifier = Modifier
        .offset { IntOffset(pipPoint.x, pipPoint.y) }
        .width(108.dp)
        .height(148.dp)
        .onSizeChanged { pipSize = it }
        .zIndex(2f)
        .shadow(pipElevation, RoundedCornerShape(16.dp))
        .clip(RoundedCornerShape(16.dp))
        .background(Color.Black)
        .border(1.5.dp, Color.White.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
        .pointerInput(containerSize, pipSize, controlsVisible) {
            detectDragGestures(
                onDragStart = {
                    isDraggingPip = true
                    controlsVisible = true
                    pipDragOffset = pipOffsetForCorner(
                        pipCorner,
                        containerSize.width,
                        containerSize.height,
                        pipSize.width,
                        pipSize.height,
                        safeArea
                    )
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    val current = pipDragOffset ?: snappedPip
                    val maxX = (containerSize.width - pipSize.width - safeArea.end).coerceAtLeast(safeArea.start)
                    val maxY = (containerSize.height - safeArea.bottom - pipSize.height).coerceAtLeast(safeArea.top)
                    pipDragOffset = PipPoint(
                        x = (current.x + dragAmount.x.roundToInt()).coerceIn(safeArea.start, maxX),
                        y = (current.y + dragAmount.y.roundToInt()).coerceIn(safeArea.top, maxY)
                    )
                },
                onDragEnd = {
                    val current = pipDragOffset ?: snappedPip
                    pipCorner = nearestPipCorner(
                        current.x,
                        current.y,
                        containerSize.width,
                        containerSize.height,
                        pipSize.width,
                        pipSize.height,
                        safeArea
                    )
                    pipDragOffset = null
                    isDraggingPip = false
                },
                onDragCancel = {
                    pipDragOffset = null
                    isDraggingPip = false
                }
            )
        }
) {
    VideoSurface(
        modifier = Modifier.fillMaxSize(),
        onSurfaceAvailable = onLocalSurfaceAvailable,
        onSurfaceDestroyed = onLocalSurfaceDestroyed
    )
    if (!isLocalPreviewReady) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.call_local_preview_pending),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center
            )
        }
    }
}
```

If the inline block makes `VideoCallScreen` too long, extract it to a private `LocalPreviewPip` composable in the same file with the same parameters and callbacks.

- [ ] **Step 5: Animate the bottom video controls**

Wrap the existing bottom `Column` containing remote user/duration and `CallControlPill` in:

```kotlin
AnimatedVisibility(
    visible = controlsVisible || !controlsCanAutoHide,
    enter = fadeIn(tween(160)) + slideInVertically { it / 3 },
    exit = fadeOut(tween(160)) + slideOutVertically { it / 3 },
    modifier = Modifier
        .align(Alignment.BottomCenter)
        .zIndex(3f)
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, bottom = 42.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(22.dp))
                .background(Color.Black.copy(alpha = 0.48f))
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = remoteUser,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White
            )
            Text(
                text = duration,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.78f)
            )
        }
        CallControlPill(
            isMuted = isMuted,
            isSpeaker = isSpeaker,
            onMute = onMute,
            onSpeaker = onSpeaker,
            onHangup = onHangup,
            canSwitchCamera = canSwitchCamera,
            onSwitchCamera = onSwitchCamera
        )
    }
}
```

Keep the existing call callbacks unchanged.

- [ ] **Step 6: Compile Android after UI changes**

Run:

```powershell
.\gradlew.bat :app:compileDebugKotlin
```

Expected: pass.

---

### Task 4: Android Voice And Control Copy Polish

**Files:**
- Modify: `app/src/main/java/com/example/sip0/ui/CallScreen.kt`

- [ ] **Step 1: Add clearer voice-call status text**

In `InCallScreen`, add a status line between `remoteUser` and `duration`:

```kotlin
Text(
    text = "通话中",
    style = MaterialTheme.typography.titleMedium,
    color = Color.White.copy(alpha = 0.68f)
)
```

Keep `duration` visible below it.

- [ ] **Step 2: Improve mute and speaker content descriptions**

In `CallControlPill`, change control labels to state-aware descriptions:

```kotlin
contentDescription = if (isMuted) "麦克风已关闭" else "麦克风已开启"
contentDescription = if (isSpeaker) "扬声器已开启" else "听筒模式"
```

- [ ] **Step 3: Run Android compile again**

Run:

```powershell
.\gradlew.bat :app:compileDebugKotlin
```

Expected: pass.

---

### Task 5: Desktop Call Label Touch-Ups

**Files:**
- Modify: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopUiFormatters.kt`
- Test: `desktop-client/src/test/kotlin/com/example/sip0/desktop/DesktopUiFormattersTest.kt`
- Modify: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopApp.kt`

- [ ] **Step 1: Add failing desktop helper tests**

Add to `DesktopUiFormattersTest`:

```kotlin
@Test
fun desktopCallStateLabelsAreLocalized() {
    assertEquals("空闲", desktopCallStateLabel("IDLE"))
    assertEquals("正在呼叫", desktopCallStateLabel("TRYING"))
    assertEquals("对方振铃中", desktopCallStateLabel("RINGING"))
    assertEquals("通话中", desktopCallStateLabel("ESTABLISHED"))
    assertEquals("UNKNOWN", desktopCallStateLabel("UNKNOWN"))
}

@Test
fun desktopGroupVideoPlaceholdersAreLocalized() {
    assertEquals("群视频启动失败", desktopGroupVideoPlaceholderLabel(hasError = true, isStarting = false, hasPeer = true, isRemoteReady = true))
    assertEquals("群视频启动中", desktopGroupVideoPlaceholderLabel(hasError = false, isStarting = true, hasPeer = true, isRemoteReady = true))
    assertEquals("等待其他成员加入", desktopGroupVideoPlaceholderLabel(hasError = false, isStarting = false, hasPeer = false, isRemoteReady = true))
    assertEquals("等待对方视频", desktopGroupVideoPlaceholderLabel(hasError = false, isStarting = false, hasPeer = true, isRemoteReady = false))
    assertEquals("群视频通话中", desktopGroupVideoPlaceholderLabel(hasError = false, isStarting = false, hasPeer = true, isRemoteReady = true))
}
```

- [ ] **Step 2: Run desktop formatter test to verify failure**

Run:

```powershell
.\gradlew.bat :desktop-client:test --tests "com.example.sip0.desktop.DesktopUiFormattersTest"
```

Expected: failure because `desktopCallStateLabel` and `desktopGroupVideoPlaceholderLabel` are not defined yet.

- [ ] **Step 3: Add desktop helper implementation**

Add to `DesktopUiFormatters.kt`:

```kotlin
fun desktopCallStateLabel(state: String): String {
    return when (state.uppercase()) {
        "IDLE" -> "空闲"
        "TRYING" -> "正在呼叫"
        "RINGING" -> "对方振铃中"
        "ESTABLISHED" -> "通话中"
        else -> state
    }
}

fun desktopGroupVideoPlaceholderLabel(
    hasError: Boolean,
    isStarting: Boolean,
    hasPeer: Boolean,
    isRemoteReady: Boolean
): String {
    return when {
        hasError -> "群视频启动失败"
        isStarting -> "群视频启动中"
        !hasPeer -> "等待其他成员加入"
        !isRemoteReady -> "等待对方视频"
        else -> "群视频通话中"
    }
}
```

- [ ] **Step 4: Wire desktop labels into `DesktopApp.kt`**

Change `DesktopGroupCallPanel` null session text:

```kotlin
Text("暂无群通话")
```

Change `groupParticipantStatus`:

```kotlin
private fun groupParticipantStatus(participant: com.example.sip0.messaging.contract.GroupCallParticipantDto): String {
    val state = when (participant.state.uppercase()) {
        "INVITED" -> "已邀请"
        "JOINED" -> "已加入"
        "LEFT" -> "已离开"
        "REJECTED" -> "已拒绝"
        else -> participant.state
    }
    if (participant.state != "JOINED") return state
    val mic = if (participant.micEnabled) "麦克风开" else "已静音"
    val camera = if (participant.cameraEnabled) "摄像头开" else "摄像头关"
    return "$state · $mic · $camera"
}
```

Change `groupVideoPlaceholder` to:

```kotlin
private fun groupVideoPlaceholder(state: DesktopGroupCallState): String {
    return desktopGroupVideoPlaceholderLabel(
        hasError = !state.videoErrorMessage.isNullOrBlank(),
        isStarting = state.videoStarting,
        hasPeer = state.mediaPeerUserId != null,
        isRemoteReady = state.isRemoteVideoReady
    )
}
```

Change the call state line in `CallScreen`:

```kotlin
Text("当前状态：${desktopCallStateLabel(state.callState.name)}", color = Color(0xFF6B7270), style = MaterialTheme.typography.caption)
```

- [ ] **Step 5: Run desktop formatter tests**

Run:

```powershell
.\gradlew.bat :desktop-client:test --tests "com.example.sip0.desktop.DesktopUiFormattersTest"
```

Expected: pass.

---

### Task 6: Final Verification

**Files:**
- Verify all files changed in Tasks 1-5.

- [ ] **Step 1: Run focused Android tests**

Run:

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.sip0.ui.UiDisplayFormattersTest"
```

Expected: pass.

- [ ] **Step 2: Run Android compile**

Run:

```powershell
.\gradlew.bat :app:compileDebugKotlin
```

Expected: pass.

- [ ] **Step 3: Run desktop formatter tests**

Run:

```powershell
.\gradlew.bat :desktop-client:test --tests "com.example.sip0.desktop.DesktopUiFormattersTest"
```

Expected: pass.

- [ ] **Step 4: Run desktop compile**

Run:

```powershell
.\gradlew.bat :desktop-client:compileKotlin
```

Expected: pass.

- [ ] **Step 5: Report results**

Report:

- Files changed.
- Which verification commands passed.
- Any verification command that failed or was blocked, with exact failure reason.
- Note that media and SIP logic were not changed.
