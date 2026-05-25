# WeChat-like Image Messages Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Show image messages inline before download, open them in a large preview, and save them locally only when the user chooses to save.

**Architecture:** Keep the existing attachment model and detect images by MIME type. Extract pure helper functions for image detection and source selection, then use them from `ChatScreen.kt` with Coil and a `MediaStore` save helper.

**Tech Stack:** Kotlin, Android Jetpack Compose, Coil Compose, Room entities, Android `MediaStore`, Gradle JVM unit tests.

---

### Task 1: Image Attachment Helpers

**Files:**
- Create: `app/src/main/java/com/example/sip0/feature/chat/ImageAttachmentPolicy.kt`
- Test: `app/src/test/java/com/example/sip0/feature/chat/ImageAttachmentPolicyTest.kt`

- [ ] **Step 1: Write failing tests**

Create tests for:

```kotlin
isImageMimeType("image/png") == true
isImageMimeType("IMAGE/JPEG") == true
isImageMimeType("video/mp4") == false
bestImageSource(localPath, thumbnailUrl, remoteUrl) == localPath
bestImageSource(null, thumbnailUrl, remoteUrl) == thumbnailUrl
bestImageSource("", null, remoteUrl) == remoteUrl
bestImageSource("", "", "") == null
```

- [ ] **Step 2: Run the focused test and verify RED**

Run:

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests com.example.sip0.feature.chat.ImageAttachmentPolicyTest
```

Expected: compilation fails because `ImageAttachmentPolicy` does not exist yet.

- [ ] **Step 3: Implement helper functions**

Add:

```kotlin
internal fun isImageMimeType(mimeType: String): Boolean =
    mimeType.trim().startsWith("image/", ignoreCase = true)

internal fun bestImageSource(
    localPath: String?,
    thumbnailUrl: String?,
    remoteUrl: String?
): String? = listOf(localPath, thumbnailUrl, remoteUrl)
    .firstOrNull { !it.isNullOrBlank() }
```

- [ ] **Step 4: Run focused test and commit**

Run the same Gradle test. Commit the helper and test.

### Task 2: Inline Image Bubble Preview

**Files:**
- Modify: `app/src/main/java/com/example/sip0/feature/chat/ChatScreen.kt`

- [ ] **Step 1: Route image attachments away from the generic file row**

In `AttachmentPreview`, if `attachment` is image MIME and has a source, render an image thumbnail instead of the icon/file-name row.

- [ ] **Step 2: Use Coil AsyncImage**

Add a clipped image preview with a stable max bubble size and `ContentScale.Crop`.

- [ ] **Step 3: Preserve non-image behavior**

Audio, video, and normal files continue to show icon, file name, size, and download/open button.

- [ ] **Step 4: Run app unit tests and commit**

Run:

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests com.example.sip0.feature.chat.ImageAttachmentPolicyTest
```

Then commit the UI change.

### Task 3: Large Preview and Save Action

**Files:**
- Modify: `app/src/main/java/com/example/sip0/feature/chat/ChatScreen.kt`

- [ ] **Step 1: Add preview state**

Keep a `var previewImageAttachment by remember { mutableStateOf<AttachmentEntity?>(null) }` in `ChatScreenRoute`.

- [ ] **Step 2: Open preview on image tap**

Image bubble tap sets `previewImageAttachment`. Non-image tap keeps existing download/open behavior.

- [ ] **Step 3: Add full-screen dialog**

Show an image preview dialog with close and save buttons. The image uses the same source selection logic, with `ContentScale.Fit`.

- [ ] **Step 4: Implement save helper**

Save from `localPath` when available, otherwise fetch `remoteUrl` through `URL.openStream()`, then write bytes to `MediaStore.Images.Media`.

- [ ] **Step 5: Run unit tests and commit**

Run:

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

Commit the save-preview change.

### Task 4: Final Verification

**Files:**
- No new files expected.

- [ ] **Step 1: Check git diff**

Run:

```powershell
git status --short
git log --oneline -5
```

- [ ] **Step 2: Run final verification**

Run:

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

- [ ] **Step 3: Report exact result**

Report changed files, commit hashes, test command, and any remaining manual Android validation needed.
