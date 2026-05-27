# Video Call Fix Plan Round 3: Desktop Encoder Startup and H.264 Receive Robustness

## Context

This plan targets the latest desktop-side log captured during a desktop-to-Android video call on 2026-04-21.

Observed symptoms:

- Android: video startup timeout.
- Desktop: local preview has no image, then remote video timeout.

Key log evidence:

- Desktop RTP is bound and Android-to-desktop RTP is arriving:
  - `Desktop video RTP bound local=50204 remote=10.29.161.108:50202`
  - `First remote video NAL received (16 bytes)`
- Desktop local capture/encoder never reaches ready state:
  - `localCaptureStarted=false`
  - `encoderStarted=false`
  - no `Desktop camera capture started`
  - no `First encoded video NAL sent`
- Desktop H.264 decoder receives data but cannot decode a frame:
  - `non-existing PPS 0 referenced`
  - `decode_slice_header error`
  - `no frame`
  - `remoteNalReceived=true`
  - `remoteFrameReceived=false`
- Desktop FFmpeg/OpenH264 rejects the configured encoder profile:
  - `Undefined constant or missing '(' in 'baseline'`
  - `Unable to parse option value "baseline"`
  - `Error setting option profile to value baseline.`

Current best diagnosis:

- Primary Android timeout cause: desktop encoder/capture path does not start, so Android receives no desktop video RTP.
- Primary desktop local preview cause: desktop video recorder startup blocks or fails before `Desktop camera capture started`, so the capture loop never publishes preview frames.
- Desktop remote video cause: Android video RTP arrives, but desktop H.264 decode path is not robust to missing/out-of-order SPS/PPS, or Android is not consistently sending PPS before slices.

## Principles

- Think Before Coding: verify the failing path with focused logs/tests before changing behavior.
- Simplicity First: prefer removing one incompatible encoder option before changing codecs or media architecture.
- Surgical Changes: keep changes local to desktop video engine and small H.264 helpers unless evidence requires Android changes.
- Goal-Driven Execution: every phase has an observable success signal.
- Test-Driven Development: add failing unit tests for state transitions and H.264 parameter-set handling before implementation.

## Goals

- Desktop local preview becomes visible during a video call.
- Desktop logs `Desktop camera capture started`.
- Desktop logs `First encoded video NAL sent`.
- Android logs `First remote video NAL received` or equivalent receive-side evidence.
- Desktop remote video decoder receives SPS and PPS before slices and eventually logs `First remote video frame decoded`.
- Existing Android unit tests and new desktop unit tests pass.

## Non-Goals

- Do not rewrite RTP, SIP, or SDP negotiation.
- Do not replace the whole desktop media stack.
- Do not add transcoding, NAT traversal, or TURN/STUN work in this round.
- Do not change audio behavior unless a compile/test failure requires it.

## Phase 1: Lock Down Encoder Failure with Tests

Files likely involved:

- `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopVideoCallEngine.kt`
- `desktop-client/src/test/kotlin/com/example/sip0/desktop/DesktopVideoCallEngineTest.kt`

Test first:

- Add a fake `DesktopVideoRecorder` whose `start()` throws.
- Assert the engine emits `VideoSessionEvent.Failed(VideoFailureStage.ENCODER, ...)`.
- Assert diagnostics show `localCaptureStarted=false`, `encoderStarted=false`, and a useful `lastError`.
- Add a fake slow/blocking recorder-start scenario if practical, or at least document it with a regression test around timeout/logging if the existing architecture allows it cleanly.

Implementation:

- Keep error handling in `startCaptureLoop` explicit for recorder startup failures.
- Improve the failure message if needed so desktop logs identify encoder startup failure immediately instead of only timing out later.

Success signal:

- A recorder startup failure produces a clear `Video failure [ENCODER]` event/log before the remote-video timeout.

## Phase 2: Make Desktop H.264 Encoder Startup Portable

Files likely involved:

- `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopVideoCallEngine.kt`

Test first:

- Add a small unit test around recorder configuration metadata if the class remains directly testable.
- Preferred assertion: `startupDescription` and setup no longer claim an unsupported hard-coded `profile=baseline` when using OpenH264.
- If native FFmpeg smoke testing is stable locally, add a guarded/manual smoke test plan rather than a brittle CI test.

Implementation:

- Remove `setVideoOption("profile", "baseline")` from `FfmpegDesktopVideoRecorder`.
- Keep simple known-good options:
  - `preset=ultrafast`
  - `tune=zerolatency`
  - `pixelFormat=YUV420P`
  - `format=h264`
- Update `startupDescription` to match the real configuration.
- Do not switch codecs unless removing the profile option still fails.

Success signal:

- Desktop logs `Desktop video encoder config: ...`.
- Desktop logs `Desktop camera capture started`.
- Desktop logs `First encoded video NAL sent`.
- Android no longer reports `remoteNalReceived=false` after desktop media starts.

## Phase 3: Add H.264 NAL-Type Diagnostics on Desktop

Files likely involved:

- `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopVideoCallEngine.kt`

Test first:

- Add a focused helper test for NAL type extraction:
  - SPS type 7.
  - PPS type 8.
  - IDR type 5.
  - non-IDR type 1.

Implementation:

- Log first few remote NAL types and sizes on desktop:
  - first SPS
  - first PPS
  - first IDR
  - first non-IDR
- Keep logs low-volume with `AtomicBoolean` flags.
- Include NAL type in `First remote video NAL received`.

Success signal:

- The next desktop log clearly shows whether PPS ever arrives from Android.

## Phase 4: Make Desktop Remote Decode Wait for SPS/PPS

Files likely involved:

- `desktop-client/src/main/kotlin/com/example/sip0/desktop/DesktopVideoCallEngine.kt`
- optional new helper: `desktop-client/src/main/kotlin/com/example/sip0/desktop/H264ParameterSetGate.kt`
- optional test: `desktop-client/src/test/kotlin/com/example/sip0/desktop/H264ParameterSetGateTest.kt`

Test first:

- Given SPS then IDR but no PPS, assert IDR is not fed to the decoder yet.
- Given SPS, PPS, IDR, assert output order is SPS, PPS, IDR.
- Given configured SPS/PPS and a later IDR, assert cached SPS/PPS are prepended before IDR.
- Given non-IDR before configured state, assert it is dropped or delayed instead of feeding the decoder invalid slices.

Implementation:

- Introduce a tiny H.264 parameter-set gate/cache on the desktop receive path.
- Cache SPS and PPS NALs by type.
- Do not feed slice NALs to FFmpeg until both SPS and PPS are known.
- Before every IDR, feed cached SPS and PPS first, then the IDR.
- Keep existing `FfmpegDesktopRemoteVideoDecoder` and RTP code intact.

Success signal:

- Desktop no longer repeatedly logs `non-existing PPS 0 referenced`.
- Desktop logs `First remote video frame decoded`.

## Phase 5: Verify End-to-End

Commands:

```powershell
.\gradlew.bat :desktop-client:test
.\gradlew.bat :app:testDebugUnitTest
```

Manual run:

```powershell
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$OutputEncoding = [System.Text.Encoding]::UTF8
$env:JAVA_TOOL_OPTIONS = "-Dfile.encoding=UTF-8"
.\gradlew.bat :desktop-client:run 2>&1 | Tee-Object -FilePath .\desktop-call-round3.log
```

Android logcat filters:

```text
CallViewModel
CallManager
VideoEncoder
VideoDecoder
VideoRtpSession
CameraEngine
SipClient
```

Pass criteria:

- Desktop local preview visible.
- Android local preview visible.
- Android receives desktop video NALs.
- Desktop receives Android SPS and PPS.
- At least one side renders a remote frame; ideally both do.
- No regression in SIP registration, INVITE, ACK, BYE, audio startup.

## Fallback Decisions

If removing `profile=baseline` is not enough:

- Try no profile option first.
- Then try encoder-specific options only after confirming the actual encoder name in logs.
- Avoid forcing `libx264` unless the runtime definitely includes it.

If desktop still receives SPS but no PPS from Android:

- Inspect Android `VideoEncoder.extractCodecConfigNals()` output and log NAL types for `csd-0` and `csd-1`.
- Fix Android config NAL emission only if desktop diagnostics prove PPS is never sent.

If desktop sends video but Android still receives none:

- Re-check desktop RTP target `10.29.161.108:50202`.
- Check Android `VideoRtpSession` receive logs and firewall/network path.
- Do not change codec code until packet arrival is proven.

## Expected Change Size

Target size:

- 1 small desktop encoder configuration change.
- 1 small H.264 parameter-set helper with tests.
- Low-volume diagnostics.

Avoid:

- Large refactors.
- Cross-module API churn.
- New dependencies.
