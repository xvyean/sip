# SIP0 UI Refresh Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Refresh SIP0 Android and desktop Compose UI with a stable brand theme, polished Android chat/call surfaces, and a desktop left-rail plus two-column chat layout.

**Architecture:** Keep protocol, database, and media logic untouched. Add small testable formatting helpers for display text/time/initials, then use those helpers from Android and desktop UI components. Apply the visual refresh in-place because the current UI is concentrated in a small number of Compose files.

**Tech Stack:** Kotlin 2.0.21, Android Jetpack Compose Material3, Compose Desktop Material, JUnit4/JUnit5, Gradle wrapper.

---

## File Structure

- Modify `app/src/main/java/com/example/sip0/ui/theme/Color.kt`: replace default purple palette with SIP0 brand colors.
- Modify `app/src/main/java/com/example/sip0/ui/theme/Theme.kt`: define full light/dark Material3 schemes and default to stable SIP0 colors.
- Create `app/src/main/java/com/example/sip0/ui/UiDisplayFormatters.kt`: Android-side pure formatting helpers for initials, message status labels, and short time.
- Create `app/src/test/java/com/example/sip0/ui/UiDisplayFormattersTest.kt`: JUnit4 tests for Android display helpers.
- Modify `app/src/main/java/com/example/sip0/MainActivity.kt`: Chinese bottom navigation labels and polished bar colors.
- Modify `app/src/main/java/com/example/sip0/feature/chat/ConversationScreens.kt`: richer conversation rows.
- Modify `app/src/main/java/com/example/sip0/feature/chat/ChatScreen.kt`: header, message bubbles, attachment preview, and compact composer.
- Modify `app/src/main/java/com/example/sip0/ui/CallScreen.kt`: reusable call control pill and visual refinements for audio/video calls.
- Create `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopUiFormatters.kt`: desktop pure display helpers.
- Create `desktop-client/src/test/kotlin/com/example/sip0/desktop/DesktopUiFormattersTest.kt`: JUnit5 tests for desktop display helpers.
- Modify `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopApp.kt`: left rail layout, desktop chat rows/bubbles, media toolbar, and cleaner call shell.

## Task 1: Testable Display Helpers

**Files:**
- Create: `app/src/main/java/com/example/sip0/ui/UiDisplayFormatters.kt`
- Create: `app/src/test/java/com/example/sip0/ui/UiDisplayFormattersTest.kt`
- Create: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopUiFormatters.kt`
- Create: `desktop-client/src/test/kotlin/com/example/sip0/desktop/DesktopUiFormattersTest.kt`

- [ ] **Step 1: Write failing Android formatter tests**

```kotlin
package com.example.sip0.ui

import com.example.sip0.domain.model.MessageStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class UiDisplayFormattersTest {
    @Test
    fun avatarInitialUsesUppercaseFallback() {
        assertEquals("张", avatarInitial("张三"))
        assertEquals("A", avatarInitial(" alice "))
        assertEquals("?", avatarInitial(""))
    }

    @Test
    fun messageStatusIsLocalized() {
        assertEquals("发送中", messageStatusLabel(MessageStatus.PENDING))
        assertEquals("上传中", messageStatusLabel(MessageStatus.UPLOADING))
        assertEquals("已发送", messageStatusLabel(MessageStatus.SENT))
        assertEquals("已送达", messageStatusLabel(MessageStatus.DELIVERED))
        assertEquals("已读", messageStatusLabel(MessageStatus.READ))
        assertEquals("失败", messageStatusLabel(MessageStatus.FAILED))
    }

    @Test
    fun shortMessageTimeUsesLocalHourMinute() {
        assertEquals("08:30", shortMessageTime(1_767_228_600_000L, "UTC"))
    }
}
```

- [ ] **Step 2: Run Android formatter tests and verify failure**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.example.sip0.ui.UiDisplayFormattersTest"`

Expected: compilation fails because `avatarInitial`, `messageStatusLabel`, and `shortMessageTime` do not exist.

- [ ] **Step 3: Implement Android helpers**

```kotlin
package com.example.sip0.ui

import com.example.sip0.domain.model.MessageStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun avatarInitial(name: String): String {
    return name.trim().take(1).uppercase().ifBlank { "?" }
}

fun messageStatusLabel(status: MessageStatus): String {
    return when (status) {
        MessageStatus.PENDING -> "发送中"
        MessageStatus.UPLOADING -> "上传中"
        MessageStatus.SENT -> "已发送"
        MessageStatus.DELIVERED -> "已送达"
        MessageStatus.READ -> "已读"
        MessageStatus.FAILED -> "失败"
    }
}

fun shortMessageTime(epochMillis: Long, zoneId: String = ZoneId.systemDefault().id): String {
    val formatter = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of(zoneId))
    return formatter.format(Instant.ofEpochMilli(epochMillis))
}
```

- [ ] **Step 4: Write failing desktop formatter tests**

```kotlin
package com.example.sip0.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DesktopUiFormattersTest {
    @Test
    fun desktopAvatarInitialUsesFallback() {
        assertEquals("群", desktopAvatarInitial("群聊"))
        assertEquals("B", desktopAvatarInitial(" bob "))
        assertEquals("?", desktopAvatarInitial(""))
    }

    @Test
    fun desktopMessageStatusIsLocalized() {
        assertEquals("发送中", desktopMessageStatusLabel("PENDING"))
        assertEquals("上传中", desktopMessageStatusLabel("UPLOADING"))
        assertEquals("已发送", desktopMessageStatusLabel("SENT"))
        assertEquals("已送达", desktopMessageStatusLabel("DELIVERED"))
        assertEquals("已读", desktopMessageStatusLabel("READ"))
        assertEquals("失败", desktopMessageStatusLabel("FAILED"))
        assertEquals("CUSTOM", desktopMessageStatusLabel("CUSTOM"))
    }

    @Test
    fun desktopShortTimeUsesLocalHourMinute() {
        assertEquals("08:30", desktopShortMessageTime(1_767_228_600_000L, "UTC"))
        assertEquals("", desktopShortMessageTime(0L, "UTC"))
    }
}
```

- [ ] **Step 5: Run desktop formatter tests and verify failure**

Run: `.\gradlew.bat :desktop-client:test --tests "com.example.sip0.desktop.DesktopUiFormattersTest"`

Expected: compilation fails because `desktopAvatarInitial`, `desktopMessageStatusLabel`, and `desktopShortMessageTime` do not exist.

- [ ] **Step 6: Implement desktop helpers**

```kotlin
package com.example.sip0.desktop

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun desktopAvatarInitial(name: String): String {
    return name.trim().take(1).uppercase().ifBlank { "?" }
}

fun desktopMessageStatusLabel(status: String): String {
    return when (status.uppercase()) {
        "PENDING" -> "发送中"
        "UPLOADING" -> "上传中"
        "SENT" -> "已发送"
        "DELIVERED" -> "已送达"
        "READ" -> "已读"
        "FAILED" -> "失败"
        else -> status
    }
}

fun desktopShortMessageTime(epochMillis: Long, zoneId: String = ZoneId.systemDefault().id): String {
    if (epochMillis <= 0L) return ""
    val formatter = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of(zoneId))
    return formatter.format(Instant.ofEpochMilli(epochMillis))
}
```

- [ ] **Step 7: Run formatter tests and verify pass**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.example.sip0.ui.UiDisplayFormattersTest" :desktop-client:test --tests "com.example.sip0.desktop.DesktopUiFormattersTest"`

Expected: both formatter test classes pass.

## Task 2: Android Theme And Navigation

**Files:**
- Modify: `app/src/main/java/com/example/sip0/ui/theme/Color.kt`
- Modify: `app/src/main/java/com/example/sip0/ui/theme/Theme.kt`
- Modify: `app/src/main/java/com/example/sip0/MainActivity.kt`

- [ ] **Step 1: Replace Android color constants**

Set `Color.kt` to define SIP0 colors:

```kotlin
package com.example.sip0.ui.theme

import androidx.compose.ui.graphics.Color

val Sip0Primary = Color(0xFF19423A)
val Sip0PrimaryDark = Color(0xFF0F2F29)
val Sip0Secondary = Color(0xFFC86B24)
val Sip0Background = Color(0xFFF4F0E8)
val Sip0Surface = Color(0xFFFFFBF4)
val Sip0TextPrimary = Color(0xFF1A201E)
val Sip0TextSecondary = Color(0xFF5C6360)
val Sip0DarkBackground = Color(0xFF121615)
val Sip0DarkSurface = Color(0xFF1C2220)
```

- [ ] **Step 2: Update Material3 schemes**

In `Theme.kt`, build light/dark schemes with the new colors and set `dynamicColor: Boolean = false`.

- [ ] **Step 3: Polish bottom navigation labels**

In `MainActivity.kt`, change route labels to `拨号`, `会话`, `好友`, `监控`, keep the existing icon mapping, and use `labelSmall` for labels.

- [ ] **Step 4: Run Android compile**

Run: `.\gradlew.bat :app:compileDebugKotlin`

Expected: task exits 0.

## Task 3: Android Conversation List And Chat Detail

**Files:**
- Modify: `app/src/main/java/com/example/sip0/feature/chat/ConversationScreens.kt`
- Modify: `app/src/main/java/com/example/sip0/feature/chat/ChatScreen.kt`
- Use: `app/src/main/java/com/example/sip0/ui/UiDisplayFormatters.kt`

- [ ] **Step 1: Update conversation rows**

Use `AvatarCircle`, richer spacing, one-line preview, unread `Badge`, and `shortMessageTime(conversation.lastMessageAt)`.

- [ ] **Step 2: Add chat screen helper composables**

Inside `ChatScreen.kt`, add focused private composables:

- `ChatHeader`
- `MessageBubble`
- `AttachmentPreview`
- `ComposerBar`
- `MediaIconButton`

Use existing callbacks and `MessageWithAttachment`; do not alter `ChatViewModel`.

- [ ] **Step 3: Replace message card body**

Render each message through `MessageBubble`. Outgoing uses primary background and white text; incoming uses surface variant and normal text. Use `messageStatusLabel(item.message.status)` for outgoing metadata.

- [ ] **Step 4: Replace two-row composer**

Collapse file/audio/video actions and text input into one row with icon buttons and a rounded `OutlinedTextField`.

- [ ] **Step 5: Run Android formatter tests and compile**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.example.sip0.ui.UiDisplayFormattersTest" :app:compileDebugKotlin`

Expected: tests and compile task exit 0.

## Task 4: Android Call Controls

**Files:**
- Modify: `app/src/main/java/com/example/sip0/ui/CallScreen.kt`

- [ ] **Step 1: Add reusable control pill**

Add a `CallControlPill` composable using `IconButton`s for mute, speaker, optional camera switch, and hangup.

- [ ] **Step 2: Apply to voice call**

Replace the lower button block in `InCallScreen` with the floating pill while keeping `PulsingAvatar`, `duration`, and existing callbacks.

- [ ] **Step 3: Apply to video call**

Replace the full-width black control slab in `VideoCallScreen` with a bottom-centered translucent pill and compact remote user/duration text above it.

- [ ] **Step 4: Run Android compile**

Run: `.\gradlew.bat :app:compileDebugKotlin`

Expected: task exits 0.

## Task 5: Desktop Left Rail And Chat UI

**Files:**
- Modify: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopApp.kt`
- Use: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopUiFormatters.kt`

- [ ] **Step 1: Add desktop visual helpers**

Add local composables in `DesktopApp.kt`:

- `DesktopAvatar`
- `DesktopNavRail`
- `DesktopNavButton`
- `DesktopConversationItem`
- `DesktopMessageBubble`
- `DesktopAttachmentPreview`
- `DesktopMediaToolButton`

- [ ] **Step 2: Replace top TabRow**

Change the logged-in root from `Column` with top status and `TabRow` to a `Row` with `DesktopNavRail` and a weighted main content `Box`. Keep `selectedTab` behavior and existing callbacks.

- [ ] **Step 3: Rework desktop chat**

In `ChatsScreen`, use a 320dp conversation list and a right chat panel. Replace `TextButton` list rows with `DesktopConversationItem`, and replace simple cards with `DesktopMessageBubble`.

- [ ] **Step 4: Collapse desktop media controls**

Replace the row of large `Button`s with icon-like compact buttons beside the message input.

- [ ] **Step 5: Run desktop helper tests and compile**

Run: `.\gradlew.bat :desktop-client:test --tests "com.example.sip0.desktop.DesktopUiFormattersTest" :desktop-client:compileKotlin`

Expected: tests and compile task exit 0.

## Task 6: Desktop Call Shell

**Files:**
- Modify: `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopApp.kt`

- [ ] **Step 1: Add desktop call control row**

Add a `DesktopCallControls` composable for mute and hangup, using compact rounded buttons.

- [ ] **Step 2: Apply to video call mode**

Keep `DesktopCallVideoPanel` unchanged, but place state text and controls in a floating bottom panel instead of a heavy full-width footer.

- [ ] **Step 3: Apply to idle/incoming call mode**

Make the idle dial UI a centered card on a dark/oat background and make incoming call actions visually prominent.

- [ ] **Step 4: Run desktop compile**

Run: `.\gradlew.bat :desktop-client:compileKotlin`

Expected: task exits 0.

## Task 7: Final Verification

**Files:**
- Read: `docs/superpowers/specs/2026-05-20-sip0-ui-refresh-design.md`

- [ ] **Step 1: Run focused tests**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.example.sip0.ui.UiDisplayFormattersTest" :desktop-client:test --tests "com.example.sip0.desktop.DesktopUiFormattersTest"`

Expected: formatter tests pass.

- [ ] **Step 2: Run compile verification**

Run: `.\gradlew.bat :app:compileDebugKotlin :desktop-client:compileKotlin`

Expected: both compile tasks exit 0.

- [ ] **Step 3: Run available desktop tests if time permits**

Run: `.\gradlew.bat :desktop-client:test`

Expected: desktop tests exit 0, or any environment-specific failure is captured exactly.

- [ ] **Step 4: Check spec coverage**

Review the spec sections and confirm implementation covers:

- Android stable theme.
- Android conversation list and chat detail.
- Android call visual controls.
- Desktop left rail layout.
- Desktop chat list/detail.
- Desktop call shell.
- Protocol/media/data behavior unchanged.
