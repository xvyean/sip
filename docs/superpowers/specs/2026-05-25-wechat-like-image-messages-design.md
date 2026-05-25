# WeChat-like Image Messages Design

## Goal

Make image messages behave like WeChat: the chat bubble shows the image content immediately, tapping the image opens a larger preview, and saving to local storage is an explicit action from the preview screen.

## Scope

- Android chat UI only.
- Keep the existing attachment transport and database model.
- Detect image messages from `AttachmentEntity.mimeType` starting with `image/`.
- Preserve the existing file, audio, and video attachment behavior.

## Approach

Image attachments continue to use `MessageType.FILE` so server contracts, Room enums, and sync parsing do not need a migration. The chat bubble chooses an image source in this order: `localPath`, `thumbnailUrl`, then `remoteUrl`. Coil renders that source directly in the message list, so remote images are visible before the user downloads them.

Tapping an image opens a full-screen preview dialog. The preview shows the same best available image source at a larger size and exposes a save action. Save downloads the original `remoteUrl` when needed and writes the image to the device media collection; already-local sent images are copied to the same destination.

## Components

- `ChatScreen.kt` remains the UI entry point.
- Add small image-message helpers near the chat UI to keep detection, source selection, and save behavior explicit.
- Use Coil Compose, already available in `app/build.gradle.kts`, for local and remote image rendering.
- Use Android `MediaStore` for user-visible image saving.

## Testing

- Add JVM unit tests for image attachment detection and source selection.
- Run the focused unit test first to verify failure before implementation.
- Run `:app:testDebugUnitTest` after implementation.

## Git Workflow

Commit after each logical change:

1. Spec and plan.
2. Failing tests.
3. Image preview UI implementation.
4. Save-to-local implementation and final verification.
