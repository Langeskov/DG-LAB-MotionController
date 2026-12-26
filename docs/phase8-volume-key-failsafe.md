# Phase 8 — Volume-key E-STOP experiment and fail-safe behavior

> Status: implementation committed for device validation. **Not yet built or verified on a physical device.**
> Current target for the first manual pass: Redmi K90 PM / HyperOS 4.0 / Android 17.
> This phase does not claim a certified hardware emergency-stop function. The device-side physical stop remains unverified.

## 1. Volume-key stop input

The app creates an Android `MediaSession` and installs a relative `VolumeProvider`. It does not play audio and does not declare the `mediaPlayback` foreground-service type. To be selected by AOSP's default volume-session picker, it publishes a synthetic active `PlaybackState` only while ARMED, plus explicit metadata (`MOTION CONTROLLER` / `EMERGENCY KEY ROUTE · NO AUDIO`) and no transport actions. This can surface a media-control card in SystemUI; the card is a compatibility side effect, not an audio player. The session state is cleared and the session deactivated on STOP, E-STOP, engine shutdown or service destruction.

Input mapping:

- `ADJUST_RAISE`: first volume-up press; give one short haptic acknowledgement.
- `ADJUST_SAME`: release marker; the next `ADJUST_RAISE` within 450ms triggers the latched E-STOP.
- `ADJUST_LOWER`: cancel the pending double-press sequence.
- Repeated `ADJUST_RAISE` without an intervening release marker is treated as a held-key repeat and ignored.
- If an OEM does not route the release marker, the shortcut deliberately fails closed; it must not infer a double-press from two repeated raise callbacks.

The session being active only means the app registered its remote-volume endpoint and synthetic active state. It **does not** prove SystemUI routed physical key events to the app. HyperOS and other OEM implementations must be tested individually. AOSP's default volume session picker filters for `PlaybackState.isActive()` and a session that can handle volume keys; a null/inactive playback state will not be selected.

While the control session is active, both volume keys are reserved by this remote-volume session; normal media-volume adjustment may be unavailable. Stopping control releases the session. This tradeoff is disclosed in PRE-FLIGHT and on OPERATION.

## 2. Feedback behavior

- First volume-up callback: short haptic pulse and a pending-first-press status on OPERATION.
- Valid second press: E-STOP latch is applied immediately, the volume session is released, and a distinct double haptic pattern is emitted.
- The UI reports a command-chain state, not physical device confirmation. Vibration means the app received/handled an input; it does not mean the BLE device physically stopped.
- The emergency screen and existing red/black border animation remain visual feedback only. No animation delays the stop command.

## 3. First-use manual

PRE-FLIGHT now requires the user to open the safety manual, scroll through the whole text, tick an acknowledgement and confirm before entering OPERATION. `ControllerService.arm()` checks the same persisted acknowledgement again; the UI gate is not the only guard.

The manual states the current limits: volume-key routing is experimental, volume keys are reserved while armed, reconnect never resumes output automatically, and APP acknowledgement is not proof of physical device stop.

## 4. Fail-safe layers added

### App / service layer

- APP disconnect, active-device loss, or a controller-side emergency latch while ARMED causes a local E-STOP latch.
- The 3-second stale-motion-input watchdog now latches E-STOP. A late prediction cannot silently resume output.
- Stopping the engine or destroying the service while ARMED performs a best-effort E-STOP before relay teardown.

### V4 controller lease

- ARMED enables a 600ms monotonic control lease.
- The service renews it from the control loop at its normal 100ms cadence.
- The V4 controller's own scheduled ticker checks expiry independently of that service coroutine. Expiry latches E-STOP and attempts the existing priority A/B-zero + clear command chain.
- Disarm and E-STOP disable the lease.

This lease protects against a stalled control coroutine while the V4 controller ticker and process are still alive. It **does not** survive process death, device reboot, kernel failure or loss of power. The phone cannot run its own watchdog after its process has disappeared.

## 5. What this still cannot guarantee

The V4 relay is in the phone process. If Android kills the process, the relay and its lease ticker disappear too. The existing `onDestroy` path is best-effort and is not guaranteed to run for process termination. After a phone/process crash, whether DG-LAB APP and the physical device independently stop on link loss must be verified with the actual device. There is currently no BLE-level physical stop acknowledgement exposed by this app.

Therefore:

- `COMMAND ISSUED`, queued frames and APP acknowledgement remain separate states.
- `DEVICE UNVERIFIED` remains mandatory when device-side confirmation is absent.
- Do not treat notification visibility, tile availability, vibration, local zero, websocket ACK, or lease expiry logs as proof of physical shutdown.
- Do not use this software-only mechanism as the sole physical safety measure.

## 6. Redmi / HyperOS validation checklist

Run first with no person connected to the device, in a controlled bench setup.

| Case | Expected result |
|---|---|
| Arm control | Remote-volume session becomes active; OPERATION labels routing as unverified |
| One short volume-up press | One short haptic; pending-first-press indicator appears, then clears after timeout |
| Release, then second short volume-up within 450ms | E-STOP latches; emergency page appears; distinct double haptic |
| Hold volume-up | Must not trigger E-STOP from repeated callbacks |
| Volume-key sound feedback enabled / disabled | Confirm whether an `ADJUST_SAME release marker received` log appears in both settings |
| Two presses without an observed release callback | No E-STOP; record the path as unsupported on this build/device |
| Volume-down between presses | Pending double-press sequence is cancelled |
| Disarm | MediaSession becomes inactive; ordinary phone volume controls return |
| Another media app active | Confirm whether it steals or changes volume-key routing |
| Armed with no audio | Confirm the labelled synthetic media card appears (or is suppressed) and no audio is emitted |
| Screen off + secure lock screen | Repeat single tap, double tap and long-hold cases |
| Disable/kill DG-LAB APP while ARMED | Local latch occurs; physical stop behavior must be observed separately |
| Remove device link / disconnect BLE | Verify what the actual device does; do not infer from APP state |
| Stall the service control loop while process remains alive | 600ms lease expires in V4 ticker and latches E-STOP |
| Force-stop / kill the phone process | Record whether the actual device stops on loss of link; app-side lease cannot run after process death |

After the first device pass, attach logs and the exact Android/HyperOS version. If the release marker is absent or another media session wins routing, classify the volume-key shortcut as unsupported rather than adding AccessibilityService or synthetic playback workarounds.
