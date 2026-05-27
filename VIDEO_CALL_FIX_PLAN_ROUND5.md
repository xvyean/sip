# Video Call Fix Plan Round 5: Recorder Slow Start and First-IDR Gate

## Context

The fourth-round desktop log changed the failure mode from an opaque video timeout into a clear encoder startup failure:

- Desktop UI shows `Encoder: Desktop video encoder start timed out after 3000ms`.
- Logs show `Desktop video encoder config: codec=H264 ...`.
- Immediately after the timeout, FFmpeg/OpenH264 continues and prints `Output #0, h264 ... Video: h264 (Constrained Baseline)`, which means native recorder startup was slow, not necessarily impossible.
- Desktop receives Android video RTP, SPS, PPS, non-IDR, and IDR.
- Desktop still reports H.264 decode errors before the first IDR, because non-IDR/P frames can be fed after SPS/PPS but before an IDR.

## Diagnosis

1. The default 3 second `FFmpegFrameRecorder.start()` timeout is too aggressive for JavaCV/OpenH264 on this machine.
2. The timeout currently stops the whole video engine even when recorder startup completes a little later.
3. `H264ParameterSetGate` should not start decoder feeding after only SPS/PPS. It must wait for the first IDR and drop all non-IDR frames before that.

## Fix Plan

### Step 1: Test slow recorder startup

- Add a desktop video engine test proving a recorder that starts within the configured timeout reaches `LocalCaptureStarted`.
- Keep the existing short-timeout test proving a truly too-slow start reports `ENCODER`.

### Step 2: Increase default recorder startup budget

- Change default recorder startup timeout from 3 seconds to a conservative 15 seconds.
- Keep the timeout mechanism so a real native hang still produces a clear encoder error.
- Log recorder startup duration after success to help future diagnostics.

### Step 3: Tighten H.264 receive gate

- Cache SPS/PPS only.
- Drop non-IDR frames until the first IDR has been accepted.
- On IDR, feed `SPS -> PPS -> IDR`.
- After the first IDR, pass non-IDR frames normally.
- If SPS/PPS changes later, reset and wait for a new IDR.

### Step 4: Verify

- Run targeted desktop video tests.
- Run full desktop tests.
- Run Android unit tests.

## Success Signals In Next Manual Test

- No `Desktop video encoder start timed out after 3000ms`.
- Preferably see `Desktop video recorder started in ...ms`.
- See `Desktop camera capture started`.
- See `First encoded video NAL sent`.
- See `Dropping remote video slice until first IDR is available` if Android sends P frames before IDR.
- See `First remote IDR received`.
- Ideally see `First remote video frame decoded`.
