# SIP0 UI Refresh Design

Date: 2026-05-20

## Goal

Upgrade SIP0's Android and desktop Compose interfaces from functional default controls to a coherent IM-style product UI. The first implementation round focuses on visual system, Android core messaging/call surfaces, and desktop three-column layout while preserving all existing SIP, RTP, messaging, database, and media-transfer behavior.

## Scope

- Android theme refresh with a stable Teal / Forest Green color system.
- Android conversation list, chat detail, message bubbles, attachment affordances, input bar, and call controls.
- Desktop root layout changed from top tabs to a left navigation rail and right work area.
- Desktop chat module changed to a conversation list plus chat detail layout with richer list items and message bubbles.
- Desktop call surfaces receive a cleaner video area and floating control treatment without replacing the existing SwingPanel video renderer.

Out of scope for this round:

- Drag-to-corner PiP placement.
- Full blur/glass shader effects.
- Database schema, SIP/RTP protocol behavior, sync logic, auth flow, and server APIs.
- Large cross-platform design-system extraction.

## Visual System

The shared visual language uses:

- Primary: `#19423A`
- Primary dark: `#0F2F29`
- Secondary / accent: `#C86B24`
- Light background: `#F4F0E8`
- Light surface: `#FFFBF4` or `#FFFFFF`
- Dark call background: `#0F1E1B` / `#101312`
- Main text: `#1A201E`
- Secondary text: `#5C6360`

Components should use medium radii for buttons and input fields, larger radii for cards and panels, and asymmetric bubbles for chat messages. Strong shadows are avoided; depth is created with surface contrast and small elevations where supported.

## Android Design

### Theme

`Sip0Theme` should prefer the SIP0 color scheme by default instead of Android dynamic color. Dynamic color can remain available through the parameter, but the default should keep the app visually consistent across devices.

### Navigation

The bottom bar keeps the existing route structure. Each destination uses Material icons and Chinese labels:

- Dial: phone icon, `拨号`
- Chats: chat icon, `会话`
- Friends: people icon, `好友`
- Monitor: analytics / monitor icon, `监控`

### Conversation List

Each conversation row becomes a 72dp-style scan-friendly item:

- Left avatar with deterministic color initials.
- Center title and one-line preview.
- Right unread badge when needed.
- Rounded selected/pressed surface treatment through existing Material interaction.

### Chat Detail

The chat detail screen uses:

- Header with back icon button, avatar/title, and group video action where applicable.
- Message bubbles aligned by direction.
- Incoming messages show avatar; outgoing messages use primary background and light text.
- Bubbles use asymmetric rounded corners.
- Message metadata shows compact time and localized status for outgoing messages.
- Attachments display as a compact preview row with type icon, file name, and one action button.
- Composer becomes one compact row: media icon buttons, rounded text field, send icon/text button.

### Call Screens

Existing call state and media callbacks remain unchanged. UI changes are visual:

- Voice call keeps a dark full-screen background, pulsing avatar, duration/status, and floating pill controls.
- Video call keeps the current remote surface and local preview but moves controls into a centered translucent pill panel at the bottom.
- Local preview remains in the top-end region to avoid control overlap.
- Control icons use mute, speaker, switch-camera, and hangup icons with clear active states.

## Desktop Design

### Root Layout

`DesktopRoot` changes from a top `TabRow` to:

- 72dp left rail with user avatar, module icon buttons, refresh/logout actions.
- Main content area that switches by `DesktopTab`.
- Dark rail and divider for a modern wide-screen layout.

The existing tab state and route behavior remain the source of truth.

### Desktop Chat

The chat tab uses a two-column work area:

- Left: conversation list width around 320dp.
- Right: selected conversation detail.

Conversation rows include avatar, title, preview, formatted last-message time, and unread count badge. Chat detail mirrors Android bubble styling with desktop-appropriate spacing and a compact media toolbar.

### Desktop Call

The call tab keeps existing controller callbacks and SwingPanel video display. The visual shell changes to:

- Dark video/call canvas.
- Floating bottom controls for active calls.
- Cleaner dial card for idle state.
- Incoming call card with stronger accent and clear accept/reject buttons.

## Testing And Verification

Implementation should be verified with:

- Android compile or a focused Gradle task that checks Kotlin/Compose compilation.
- Desktop compile/test task for `desktop-client`.
- Existing unit tests if compilation succeeds quickly enough in the local environment.
- Manual visual smoke through Compose runtime where feasible.

Any verification blocked by local environment, device availability, or Gradle cache/network limits should be reported with the exact command and failure reason.

## Implementation Notes

- Prefer editing UI files only unless build errors require small dependency/import fixes.
- Keep Chinese user-facing labels readable; avoid adding garbled strings.
- Reuse the existing Android `AvatarCircle` where possible; add a desktop-local equivalent if needed.
- Avoid changing message semantics. UI status labels should be derived from existing status fields.
- Keep the first round focused enough that protocol and media stability are not disturbed.
