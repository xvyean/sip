# Video Lag Optimization And Desktop Monitor Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use `superpowers:subagent-driven-development` or `superpowers:executing-plans` when implementing this plan. Before executing any concrete task, first create a focused task plan, review that plan for simplification and source-code impact, then execute only the reviewed plan.

**Goal:** Reduce Android-to-desktop video call lag and stutter, and add persistent desktop-side monitoring for messages, files, and video call events.

**Architecture:** Treat video optimization and desktop monitoring as separate work streams that meet only at stable call/message event boundaries. Video-frame paths must stay free of monitor persistence writes. Monitoring data is stored locally as a small JSON file on the desktop client, not in a new database.

**Tech Stack:** Kotlin, Gradle, Compose Desktop, Android MediaCodec, JavaCV/FFmpeg, shared RTP core, JSON file persistence.

---

## Execution Rules For Later Work

For every implementation step below:

- First inspect the relevant files and state exactly what must change for that step.
- Write a small task-specific plan before editing code.
- Review that task plan before execution:
  - Can the change be smaller?
  - Can it avoid touching unrelated files?
  - Can it be tested without brittle timing assumptions?
  - Does it keep monitor writes out of the video frame/decode/render loop?
  - Does it preserve existing behavior unless the requirement explicitly changes it?
- Only after that review, execute the task.
- Use TDD for behavior changes: write the failing test, verify it fails, implement the smallest fix, then verify it passes.
- Use subagents for independent investigation or implementation slices, but keep write scopes separated to avoid conflicts.
- After each major stage, run the relevant Gradle tests before moving on.

## Scope

### Included

- Optimize desktop display of video sent from Android.
- Improve desktop-side RTP/decode/render behavior where needed.
- Add persistent monitoring in the desktop client only.
- Desktop monitor should show:
  - Sent and received message counts.
  - Counts by type: text, image, audio, video file, generic file.
  - Last sent/received time per type.
  - Video call request, answer, first remote frame, end, failure timestamps.
  - Recent video call records.

### Excluded

- Android monitor UI.
- Android monitor persistence.
- Server-side admin panel.
- New database for monitor data.
- Per-frame video metrics persistence.

## Stage 1: Video Diagnostic Baseline

**Purpose:** Gather enough evidence to decide whether the dominant issue is desktop decode/render backlog, RTP packet loss/reordering, or both.

**Likely files:**

- `rtp-core/src/main/kotlin/com/example/sip0/core/rtp/VideoRtpSession.kt`
- `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopVideoCallEngine.kt`
- `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopCallController.kt`

**Plan:**

- Add lightweight counters/logs for RTP sequence gaps, FU-A starts/ends, FU-A drops, reconstructed NAL size, and NAL timestamp.
- Add desktop timing logs for `feedNal`, `grabImage`, frame conversion, and remote preview publication interval.
- Keep diagnostics bounded and readable. Do not log every frame forever unless gated by first-N events or periodic summaries.

**Tests:**

- Add or extend RTP tests for FU-A continuous, missing, and out-of-order sequences.
- Add desktop tests for diagnostics behavior only if it can be done without brittle sleeps.

**Review checkpoint:**

- If logs show desktop conversion is consistently slow, prioritize Stage 2.
- If logs show RTP gaps/reordering around IDR frames, prioritize Stage 4 after Stage 3.

## Stage 2: Remove Desktop PNG Frame Roundtrip

**Purpose:** Remove a clear CPU/GC hotspot in desktop video display.

**Likely files:**

- `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopVideoCallEngine.kt`
- `desktop-client/src/test/kotlin/com/example/sip0/desktop/DesktopVideoCallEngineTest.kt`

**Plan:**

- Replace per-frame `ImageIO.write(..., "png")` plus `ImageIO.read(...)` with direct `BufferedImage` copying.
- Ensure copied images do not share mutable source backing data that JavaCV may reuse.
- Remove now-unused PNG/ImageIO imports after tests pass.

**Tests:**

- Add a unit test proving the copied `BufferedImage` is independent from the source image.
- Run `:desktop-client:test`.

**Review checkpoint:**

- Confirm this change only touches frame conversion and related tests.
- Confirm no monitor code is involved.

## Stage 3: Decouple RTP Receive From FFmpeg Feed

**Purpose:** Prevent RTP receive thread blocking on FFmpeg pipe writes or slow decoding.

**Likely files:**

- `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopVideoCallEngine.kt`
- `desktop-client/src/test/kotlin/com/example/sip0/desktop/DesktopVideoCallEngineTest.kt`
- `desktop-client/src/main/kotlin/com/example/sip0/desktop/H264ParameterSetGate.kt`
- `desktop-client/src/test/kotlin/com/example/sip0/desktop/H264ParameterSetGateTest.kt`

**Plan:**

- Add a small bounded queue between RTP listener and decoder feed.
- RTP listener should enqueue accepted NALs quickly and return.
- Decoder feed worker should write NALs to FFmpeg.
- When the queue is full, drop non-IDR slices and wait for the next clean SPS/PPS/IDR sequence.
- Preserve existing decoder reset behavior after corrupted streams.

**Tests:**

- Fake a slow decoder feed and assert incoming RTP callback returns quickly.
- Fill the queue and assert stale non-IDR frames are dropped.
- Assert the next IDR causes SPS/PPS/IDR to be fed again.
- Keep existing decoder failure recovery tests passing.

**Review checkpoint:**

- Confirm no unbounded queue is introduced.
- Confirm frame latency is favored over frame completeness when overloaded.

## Stage 4: Improve RTP FU-A Reordering If Diagnostics Justify It

**Purpose:** Reduce H264 IDR corruption caused by minor UDP packet reordering.

**Likely files:**

- `rtp-core/src/main/kotlin/com/example/sip0/core/rtp/VideoRtpSession.kt`
- `rtp-core/src/test/kotlin/com/example/sip0/core/rtp/VideoRtpSessionTest.kt`

**Plan:**

- Add a small reorder buffer for FU-A fragments within the same RTP timestamp.
- Reassemble fragments in sequence order within a short bounded window.
- Drop incomplete NALs on timeout, sequence gap that cannot be repaired, or timestamp change.
- Do not emit damaged NALs to the decoder.

**Tests:**

- In-order FU-A still reassembles.
- Slightly out-of-order FU-A reassembles.
- Missing FU-A is dropped.
- Timestamp change clears stale partial data.

**Review checkpoint:**

- Only implement this stage if Stage 1 evidence or manual call testing shows RTP reordering/loss is materially contributing.
- Keep the buffer small to avoid adding latency.

## Stage 5: Reduce Desktop UI Recomposition Pressure

**Purpose:** Ensure each video frame updates only the video area, not the whole desktop UI tree.

**Likely files:**

- `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopApp.kt`

**Plan:**

- Move `localPreview.collectAsState()` and `remotePreview.collectAsState()` closer to the call/video UI.
- Avoid collecting video frame flows at `DesktopRoot`.
- Keep chat, friends, and monitor UI independent from per-frame updates.

**Tests:**

- Run desktop tests.
- Manually verify tab switching, call screen, and monitor screen still work.

**Review checkpoint:**

- Do not redesign unrelated UI.
- Keep the change scoped to state collection and video panel rendering.

## Stage 6: Desktop Monitor Data Model And Persistence

**Purpose:** Persist basic monitor data on desktop without introducing a database.

**Likely files:**

- `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopMessageMonitor.kt`
- Create `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopMonitorStore.kt`
- `desktop-client/src/test/kotlin/com/example/sip0/desktop/DesktopMessageMonitorTest.kt`
- Create `desktop-client/src/test/kotlin/com/example/sip0/desktop/DesktopMonitorStoreTest.kt`

**Plan:**

- Extend the snapshot to include message counts, last event times, and recent video call records.
- Store monitor data as JSON at `.sip0-desktop/monitor-stats.json`.
- Use schema versioning.
- Write through an IO dispatcher or background scope.
- Use atomic replace where practical: write temp file, then replace target.
- Keep recent event lists capped, for example 100 entries.

**Desktop monitor event model:**

- Message event:
  - direction: sent or received
  - type: text, image, audio, video, file
  - occurredAt
- Video call event:
  - callId
  - peerUserId
  - direction: incoming or outgoing
  - requestedAt
  - answeredAt
  - firstRemoteFrameAt
  - endedAt
  - result: answered, rejected, missed, failed, ended
  - failureReason

**Tests:**

- Loading missing file returns empty snapshot.
- Save then load preserves message counts and video call records.
- Reset clears memory and persisted JSON.
- Corrupt JSON falls back safely without crashing.

**Review checkpoint:**

- Confirm no Android monitor files are touched.
- Confirm no new database is added.

## Stage 7: Desktop Message Monitoring Integration

**Purpose:** Feed desktop message events into the persistent monitor.

**Likely files:**

- `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopMessagingService.kt`
- `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopContainer.kt`
- `desktop-client/src/test/kotlin/com/example/sip0/desktop/DesktopMessageMonitorTest.kt`

**Plan:**

- Keep existing message send/receive hooks.
- Convert message types consistently:
  - `TEXT` -> text
  - `AUDIO` -> audio
  - `VIDEO` -> video file
  - image MIME or message type -> image if available
  - everything else -> file
- Avoid double counting received messages during sync and websocket replay by using stable message IDs if available.

**Tests:**

- Sending text increments sent text count.
- Sending attachment increments the correct type.
- Incoming message addressed to the desktop user increments received count.
- Message for another user is ignored.
- Replayed same message is not double-counted if ID dedupe is implemented.

**Review checkpoint:**

- If reliable dedupe requires too much plumbing, document the limitation and keep the first implementation simple.

## Stage 8: Desktop Video Call Monitoring Integration

**Purpose:** Record video call lifecycle timestamps in the desktop monitor.

**Likely files:**

- `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopCallController.kt`
- `desktop-client/src/main/kotlin/com/example/sip0/desktop/VideoSessionEvent.kt`
- `desktop-client/src/test/kotlin/com/example/sip0/desktop/DesktopCallControllerTest.kt`
- `desktop-client/src/test/kotlin/com/example/sip0/desktop/DesktopMessageMonitorTest.kt`

**Plan:**

- Record outgoing video request when `makeVideoCall()` starts.
- Record incoming video request when an incoming SDP has video.
- Record answered timestamp when a video call is accepted or established.
- Record first remote frame timestamp when `VideoSessionEvent.FirstRemoteFrameReceived` arrives.
- Record ended timestamp on hangup or remote ended.
- Record failed timestamp and reason on `VideoSessionEvent.Failed` or remote video timeout.

**Tests:**

- Outgoing video call creates a call monitor record.
- Incoming video call creates a call monitor record.
- First remote frame updates the active call record.
- Hangup closes the active call record.
- Failure closes the active call record with failure reason.

**Review checkpoint:**

- Record only signaling/video lifecycle events, not video frames.
- Keep monitor dependency injected into controller or a narrow observer to avoid global state.

## Stage 9: Desktop Monitor UI

**Purpose:** Show the persistent monitor data in the existing desktop Monitor tab.

**Likely files:**

- `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopApp.kt`

**Plan:**

- Show total sent/received.
- Show counts and last event time by type.
- Show recent video call records with direction, peer, requested time, first frame time, end time, and result.
- Keep the UI simple and functional.

**Tests:**

- Prefer model/unit tests for formatting helpers if extracted.
- Manually verify the desktop monitor tab after running the app.

**Review checkpoint:**

- Do not make the monitor screen collect video frame flows.
- Do not add expensive formatting work to high-frequency paths.

## Stage 10: Full Verification

**Commands:**

```powershell
$env:ANDROID_HOME='C:\Users\86182\AppData\Local\Android\Sdk'
$env:ANDROID_SDK_ROOT=$env:ANDROID_HOME
.\gradlew.bat :rtp-core:test :desktop-client:test :app:testDebugUnitTest --rerun-tasks
.\gradlew.bat :app:assembleDebug :desktop-client:createDistributable
```

**Manual checks:**

- Android calls desktop with video enabled.
- Desktop remote video starts and remains closer to real time.
- Long-running video does not become increasingly delayed.
- Desktop monitor shows message/file counts.
- Desktop monitor shows video call lifecycle timestamps.
- Restart desktop app and verify monitor data persists.
- Confirm `monitor-stats.json` grows only with message and call events, not video frames.

## Subagent Strategy

- Subagent A: RTP diagnostics and optional FU-A reorder buffer.
- Subagent B: Desktop decoder/render optimization and queue decoupling.
- Subagent C: Desktop monitor persistence model and tests.
- Subagent D: Desktop monitor integration and UI.

Each subagent must receive a separate write scope. No subagent should modify Android monitor code because Android monitoring is out of scope.

## Final Integration Rule

Before declaring the work complete, rerun all verification commands and summarize the actual outputs. If a command cannot be run, state why and list the remaining risk.
