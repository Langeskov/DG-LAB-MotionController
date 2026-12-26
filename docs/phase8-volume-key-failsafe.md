# Phase 8 — Volume-key E-STOP experiment and fail-safe behavior

> Status: implementation committed for device validation. **2026-12-26 AOSP emulator pass + Redmi K90 PM / HyperOS OS4.0 physical-device pass after two local fixes (§7–§8): hardware volume-up double-press latches E-STOP on the HyperOS lock screen; adb-injected volume keys on HyperOS keyguard are ignored by SystemUI and therefore cannot validate that path. Real DG-LAB APP/BLE and device-side stop confirmation remain unverified.**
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

## 7. AOSP emulator validation — 2026-12-26

> **Result: PASS on AOSP Android 17 emulator after two local code fixes; physical-device/HyperOS validation is still NOT DONE.**
> Environment: `sdk_gphone64_x86_64` (Pixel 10 Pro XL AVD), Android 17 / API 37, x86_64; app `1.7.0 / 261226` built as **R8 release** with `-Pmc.extraAbis=x86_64`, debug-keystore signed test copy (`build/perf/phase8-release-x86_64-test-signed.apk`, 78,562,789 bytes, SHA-256 `87295e03560eed6dad038864065d0c13cced0f56a06c481f15b0aca52be18e53`); Fake DG-LAB APP over `adb forward tcp:9998 tcp:9998`; secure PIN lock screen enabled. **No real DG-LAB APP/BLE, no physical phone, no audio hardware checks.**
> Screenshots: `docs/screenshots/phase8-emulator-2026-12-26/` (01–13, emulator only; safe to publish).

### 7.1 Build/routing blockers found and fixed before the pass

1. **Compile failure in committed source**: `ControllerService.kt` imported `android.media.MediaSession` (does not exist) instead of `android.media.session.MediaSession`; the initial `compileDebugKotlin` failed with unresolved `MediaSession`/`setPlaybackToRemote`/`setMetadata`/`setPlaybackState`/`setActive`. The pulled commits had not been compiled. Fixed the import.
2. **Volume-key callbacks silently dropped (missing MediaSession.Callback)**: after the import fix, the synthetic session became active (`dumpsys media_session`: `active=true`, `state=PLAYING(3)`, `playbackType=REMOTE`, `relative max=1`) and `MediaSessionService` logged `Adjusting com.motioncontroller/... by 1` / `by 0`; however `VolumeProvider.onAdjustVolume()` was **never invoked** (no `Svc: volume-key ...` logs, UI never showed pending). AOSP `MediaSession.postToCallbackDelayed()` only posts callback messages when `mCallback != null` (framework source `android.media/session/MediaSession.java`); with `setPlaybackToRemote(provider)` alone the remote-volume provider is registered but adjustments are discarded. Fixed by installing an empty `MediaSession.Callback()` (`setCallback(object : MediaSession.Callback() {})`) so `MSG_ADJUST_VOLUME` reaches `provider.onAdjustVolume()`. Transport actions remain absent; this callback is not used to start/arm control.
3. **JVM test flake observed**: on the first full run after the fixes, `V4ControllerEstopPhaseTest.resetAllIntensitiesQueuesBothChannelsInOnePriorityBatch` failed once (`expected:<2> but was:<3>` pending requests: `devices.get` resp had not been drained before the assertion). Immediate class rerun and subsequent full reruns passed; **333 tests / 50 suites / 0 failures** final. Not caused by the MediaSession fix (JVM-only), but the test has a timing race worth tightening later.

### 7.2 Verified cases (R8 release x86_64 on AOSP Android 17 emulator)

| Case | Observed result |
|---|---|
| First-use safety manual gate | Fresh/upgrade data without acknowledgement: PRE-FLIGHT shows `FIRST-USE SAFETY MANUAL` + required note; tapping `ENTER OPERATION` does nothing; dialog confirm is disabled before scrolling/checkbox. Scrolling manual to end + ticking checkbox + `ACKNOWLEDGE AND CONTINUE` → `SAFETY MANUAL ACKNOWLEDGED`, `ENTER OPERATION` enabled. Acknowledgement persisted across reinstall/restart. (Tested on the first fixed release build; same safety code in final build shows acknowledged state.) |
| Arm / synthetic session | START → `Svc: ARMED · V4 control lease active · volume-key session requested`; OPERATION shows `SYNTHETIC SESSION · UNVERIFIED`; `dumpsys media_session` shows session active, `STATE_PLAYING`, actions=0, remote relative volume max=1. No audio playback is started by this code. |
| One VOLUME_UP | `Svc: first VOLUME_UP received; waiting for release + second press`; `ADJUST_SAME release marker received`; OPERATION pending text (`FIRST VOLUME-UP RECEIVED · RELEASE, THEN PRESS AGAIN`) appears, then clears back to instruction after ~1 s; control remains RUNNING / not latched. |
| Long hold VOLUME_UP | `input keyevent --longpress` produces repeated RAISE (`Adjusting ... by 1` twice, ~407 ms apart) with no intervening release; second RAISE is ignored as held-key repeat; release logged; **no E-STOP**, UI remains RUNNING. |
| VOLUME_DOWN while pending | Routed to session (`by -1`); pending sequence cancelled/cleared; no E-STOP; RUNNING remains. |
| Two short VOLUME_UP presses | First press + release + second press at +~160 ms → `double VOLUME_UP received` → `EMERGENCY STOP` latch; emergency page (E-STOP LATCHED); V4 logs `急停下发 A/B 归零 + clear（targets=1，queued=3）`; Fake APP receives `device.op` t=7 c=0 v=0, `device.op` t=7 c=1 v=0, `device.op.clear` and all three receive responses (`reason=-`); synthetic MediaSession becomes inactive, `state=NONE`, and OPERATION shows listener inactive after reset. |
| E-STOP from nonzero output | Manual override → WALKING → `Map: manual=1 effective=1 target=10`; Fake APP receives `device.op` t=3 increments (slots.patch/fake log; up to +8 in samples); double VOLUME_UP → same A/B-zero + clear chain (reqId 18/19/20), all ACK, latch + emergency page; manual session cleared (`map manual=null, target=0`). |
| Secure lock screen | ARMED → screen off/on → keyguard (`mDreamingLockscreen=true`, focus NotificationShade; ML/Map kept running at ~1 Hz). Double VOLUME_UP while locked → first/release/double; E-STOP latch; A/B-zero + clear (reqId 7/8/9) ACK; lockscreen notification changed to `E-STOP LATCHED`; MediaSession inactive. After unlocking with PIN → E-STOP LATCHED emergency page. This is the key intended lock-screen route and it **works on stock AOSP Android 17**. |
| Normal STOP | STOP → `DISARMED`; Fake APP receives A/B t=7 zero; MediaSession inactive (`state=NONE`), OPERATION `CONTROL IS IDLE: PHYSICAL-KEY LISTENER IS INACTIVE`, STANDBY; normal key handling released by session. |
| STANDBY double press | Session inactive; double VOLUME_UP produces no volume-key logs and no E-STOP; stays STANDBY. |
| APP disconnect while ARMED | Killing Fake APP → `V4: APP 断开 ... code=1006`, `Svc: control link lost / device unavailable while ARMED → E-STOP latch`, `EMERGENCY STOP`; E-STOP LATCHED UI; notification `E-STOP LATCHED / WAITING FOR APP`; MediaSession inactive. RESET is shown as `RESET BLOCKED` (`DG-LAB APP is not connected; the stop command cannot be delivered or acknowledged…`). Reconnecting Fake APP does **not** resume output; latch remains. After reconnect, RESET re-issued A/B-zero + clear (reqId 11/12/13) and completed. |
| RESET / recovery | `E-STOP RESET REQUESTED` → `E-STOP RESET COMPLETE` (~1.1 s) → `E-STOP RECOVERY` banner → OPERATION STANDBY, `START CONTROL` visible; **not auto-started**, PID `10386` and targetId unchanged; MediaSession remains inactive. Reset re-issued stop commands when the previous stop was not ACKed (e.g. disconnect case). |
| JVM suite | **333 tests / 50 suites / 0 failures / 0 errors / 0 skipped**; new tests cover `VolumeKeyEstopPolicy` (double release window, long-press repeats, missing release marker fail-closed, outside-window, VOLUME_DOWN cancel), `ControlLease` (deadline/renew/inactive/expired no-reenable), and `V4LinkTest.controlLeaseExpiryLatchesEstopFromRelayTicker`. |

### 7.3 Observed side effects / not verified

- **SystemUI remote volume overlay**: every volume-key callback shows the system remote-volume panel with music/notification sliders over the right side of the app (visible in screenshots 03, 04, 07, 12). It can temporarily cover part of OPERATION/emergency UI; stop commands are dispatched before UI. It also appears while locked. This is consistent with the documented trade-off (volume keys reserved, synthetic remote session) but is a visible UX side effect.
- **Synthetic media-control card**: on this AOSP build the lockscreen showed the app's normal notification (`RUNNING…` / `E-STOP LATCHED…`) and the volume overlay, not a separate `MOTION CONTROLLER` media card in the captured screenshots. "SystemUI may show a media-control card" remains may, not guaranteed.
- **Haptic feedback** was not measured (emulator vibration hardware); code calls `Vibrator.vibrate` only if `hasVibrator()`. Don't claim haptic verification from this pass.
- **Stale-motion watchdog latch (>3 s) and 600 ms control-lease expiry were not fault-injected at runtime** on the emulator (release build is non-debuggable; no root/thread suspension). Lease expiry is covered by JVM/in-process relay tests; stale-prediction latch and onDestroy/process-death paths remain code-reviewed only. Active-device-only loss was not simulated (Fake APP always reports connected device; APP disconnection was tested instead).
- **Physical device / HyperOS still NOT TESTED**: no inference from AOSP volume-session routing to HyperOS/Redmi; the OEM may suppress callbacks or pick another session. `DEVICE UNVERIFIED` remains mandatory; this is not a certified hardware emergency stop.

## 8. Redmi K90 PM / HyperOS physical-device validation — 2026-12-26

> **Result: core volume-key E-STOP works on the real HyperOS lock screen with physical hardware keys, and works unlocked with both physical and adb-injected keys. Critical testing caveat: adb-injected volume keys on HyperOS keyguard are intercepted by SystemUI and ignored by the remote session — only real hardware key presses validate the lock-screen path.**
> Device: `Xiaomi 25102RKBEC` (Redmi K90 PM), HyperOS `OS4.0` / `OS4.0.8.0.XPMCNXM`, Android 17 / API 37, arm64-v8a. Build: R8 release arm64-only, debug-keystore signed test copy `build/perf/phase8-release-arm64-test-signed.apk` (37,598,454 bytes, SHA-256 `f6ec400071d78e2a5085e853d9588d7a515e8b101f5b822e3e52a4b3117c16f5`); Fake DG-LAB APP over `adb forward tcp:9998`; **not real DG-LAB APP/BLE**. Local evidence screenshots (real phone, private lock-screen/notification content, **not for repo**): `build/perf/phase8-real-2026-12-26/` (`01`, `02`, `03`, `06`, `07`, `12`–`18`; ignored build directory).

### 8.1 Verified on real device

| Case | Observed result |
|---|---|
| Build/install | Local fixes from §7.1 (correct `MediaSession` import + empty `MediaSession.Callback`) are required here too; arm64 R8 release builds, `verify_apk` + `zipalign -c -P 16` pass; installs over the prior debug-signed build preserving targetId `a606a91f` and settings. |
| First-use safety manual (Chinese UI) | Before acknowledgement PRE-FLIGHT shows 首次使用安全说明 + "请先阅读并确认安全说明，才能进入控制界面". In the manual dialog, 确认并继续 does nothing before scrolling to the end / ticking the checkbox. Checkbox checked + scroll to bottom + 确认并继续 → `安全说明已确认`, 就绪, 进入控制 works and enters OPERATION. (Actual "tap disabled ENTER before ack" was exercised on the emulator; real-device gate flow and dialog enforcement verified.) |
| ARMED session | 开始控制 → `Svc: ARMED · V4 control lease active · volume-key session requested`; UI `合成会话启用 · 待验证`; `dumpsys media_session`: `MotionController-VolumeKey-EStop/47 active=true`, `STATE_PLAYING`, actions=0, `REMOTE`, relative max=1. |
| One VOLUME_UP (physical/adb unlocked) | `Svc: first VOLUME_UP received; waiting for release + second press`, then `ADJUST_SAME release marker received`; pending Chinese text appears on OPERATION then clears; control remains 运行中, no latch. (Screenshot `03-first-volume-up-pending.png`.) |
| Long press VOLUME_UP (unlocked, `input keyevent --longpress`) | Repeated RAISE ~304 ms apart is ignored; release marker follows; no E-STOP; remains 运行中. |
| VOLUME_DOWN while pending (unlocked) | Routed to session (`Adjusting ... by -1`); pending cleared; no E-STOP; remains 运行中. |
| Double VOLUME_UP unlocked | First+release+second → `double VOLUME_UP received` → E-STOP latch; V4 A/B-zero + clear reqId 2/3/4 all `reason=-` ACK; notification `急停锁存`; emergency page; MediaSession inactive. |
| Manual WALKING active output | 接管控制 → ▶ → WALKING; 开始控制 → `Map: manual=1 effective=1 target=10`; actual V4 frames `t=3` both positive and negative increments (e.g. +4/−1/−3/−5/+4 in samples; notification `输出指令 4`); while output is active, double VOLUME_UP → E-STOP latch; A/B-zero + clear reqId 41/42/43 responses; notification `急停锁存`; emergency page; session inactive. |
| **Lock screen + physical hardware keys** | ARMED and screen locked (`mDreamingLockscreen=true`, focus NotificationShade). User manually pressed the physical volume-up key on the lock screen. MediaSessionService logged `dispatchVolumeKeyEvent, pkg=android, opPkg=android, pid=3371, uid=1000, asSystem=false, scanCode=115` followed by `Adjusting com.motioncontroller/MotionController-VolumeKey-EStop/47 by 1`; app logged `first VOLUME_UP received` + `ADJUST_SAME release marker received`. On the final pair (DOWN at 21:41:05.908, second DOWN at 21:41:06.244 = 334 ms apart) app logged `double VOLUME_UP received` → `EMERGENCY STOP`; V4 A/B-zero + clear reqId 5/6/7 ACK; notification `急停锁存`; screen remained locked. After unlock → emergency page `急停锁存`, APP 确认/设备确认 chain, 设备停机状态无法验证. **Physical hardware double-press E-STOP works on HyperOS OS4.0 lock screen.** |
| Lockscreen reset | 解除急停 → confirm 复位 → `E-STOP RESET REQUESTED` → `E-STOP RESET COMPLETE` (~1.1 s) → `急停恢复` banner + 待机; `开始控制` available (may require scrolling); not auto-started; MediaSession inactive. |
| Normal STOP | `DISARMED` → notification 停止中 → 待机; MediaSession inactive; UI 控制未启用：实体按键监听关闭; STANDBY. |
| APP disconnect while ARMED | Killing Fake APP → `V4: APP 断开 clientId=... code=1006`, `Svc: control link lost / device unavailable while ARMED → E-STOP latch`, `EMERGENCY STOP`; emergency page; notification `急停锁存 / 等待 APP · 设备未就绪`; MediaSession inactive. RESET blocked with `当前无法复位: DG-LAB APP 未连接，停止命令无法下发或确认；设备可能仍在输出，请先恢复连接。` Reconnecting does not resume output; latch remains. After reconnect RESET re-issued A/B-zero + clear (Fake APP reqId 47/48/49) then completed; 待机; no auto START. |

### 8.2 HyperOS keyguard routing caveat (important for testing and for the feature)

- **adb-injected volume keys while locked do NOT reach the remote session on HyperOS.** With `adb shell input keyevent VOLUME_UP` on the lock screen, `MediaSessionService` logged events as `pkg=com.android.systemui, opPkg=com.android.systemui, pid=5174, ... asSystem=true, scanCode=0`, followed by:
  `Ignoring session=com.motioncontroller/MotionController-VolumeKey-EStop/47 (userId=0) and adjusting suggestedStream=-2147483648 instead`
  and the app received no callback (no first press, no pending, no double). This is **not** evidence that physical keys fail: physical volume-up events arrived as `pkg=android ... asSystem=false, scanCode=115` and were routed to the app's session as shown in §8.1. Automated lock-screen validation on HyperOS must use physical key presses (or an equivalent system-level input path); adb `input keyevent` only validates the unlocked path.
- A `KEYCODE_VOLUME_DOWN` event observed while locked (`scanCode=114`, 21:41:03.373) was also logged as `pkg=com.android.systemui` and `Ignoring session=...`, i.e. not delivered to the app. Unlocked VOLUME_DOWN cancel works; **lock-screen VOLUME_DOWN cancel was not observed to work** and remains unverified on HyperOS. Do not rely on VOLUME_DOWN cancellation while locked.
- **450 ms double-press window is tight in real lockscreen use.** In this run the app logged first-press/release pairs at 21:40:46.597, 21:40:56.642, 21:40:57.657, 21:40:58.125 and finally 21:41:05.910; several pairs were followed by a second press ~1.0 s later or at 468 ms after the first DOWN (>450 ms), so they were treated as a new first press / expired instead of triggering. Only the 334 ms spacing triggered E-STOP. Recommendation: evaluate widening the window (e.g. 600–700 ms) while keeping the held-key-repeat rejection and fail-closed missing-release behavior; **not changed in this validation**.
- **System volume overlay on HyperOS**: pressing the volume keys shows HyperOS's system volume/control panel over the right side of the app (real screenshot `16-volume-estop-from-walking-output.png` shows it covering part of the emergency UI). Stop commands are dispatched before UI; the overlay is a system side effect of the remote volume route.

### 8.3 Still not verified on real device

- Real DG-LAB APP / Coyote BLE / physical output stop; all real-device runs here used Fake APP and `DEVICE UNVERIFIED` remains mandatory.
- Haptic feedback strength/feel (not instrumented or explicitly confirmed by user); physical long-hold on the lock screen; lock-screen VOLUME_DOWN cancel (see above); runtime fault injection of the 3 s stale watchdog and 600 ms control lease; active-device-only loss; onDestroy/process-kill best-effort path; persistence of safety acknowledgement/estop latch across real-device reboot; production signing.
- **HyperOS background freeze / occasional "unable to connect"**: separately diagnosed from a real DG-LAB APP diagnostic report — HyperOS freezes this app in the background unless 省电策略 is set to「无限制」, which can reset the WebSocket and even destroy the service. See [connection-reliability-hyperos-2026-12-26.md](connection-reliability-hyperos-2026-12-26.md) for evidence, the in-app battery-policy notice/entry, `onStart` service restart, process-stall logging and `devices.get` retry.
- Repo state: code fixes and validation records are included in this repository; real-device screenshots remain local under ignored `build/perf/` (no personal lock-screen content committed).
