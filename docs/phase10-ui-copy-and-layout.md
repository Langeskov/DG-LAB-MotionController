# Phase 10 — UI copy and layout refinement

## Motion semantics
The deployed model has three outputs: STATIONARY, WALKING and CYCLING. These describe the person's motion state, not the vehicle they are riding in. A passenger in a moving car or train remains STATIONARY for output mapping; the current 3-class ONNX cannot distinguish CAR from TRAIN.

Keep manual override at the same three human-motion classes. A future transport-context feature should be a separate, read-only estimate (for example CAR / TRAIN / NOT IN VEHICLE / UNKNOWN) with confidence and an UNKNOWN fallback. It must not alter the intensity class automatically. The current dataset has only two usable TRAIN sessions, so transport recognition is not ready to be presented as a reliable result. It needs additional varied TRAIN/CAR/stationary-in-vehicle sessions and a held-out evaluation.

## OPERATION
- Rename “motion mode” to “human state” / “人体状态”.
- Match the two top cards to a shared height and vertically center the human-state value in the right card.
- Remove the lower readiness panel because relay / APP / device status already appears in the top bar; detailed model/scaler/GNSS status remains in Engineering.
- Hide the volume-key status panel while disarmed. While armed, show a compact status and the two-press instruction only; detailed caveats remain in the first-use manual.
- Replace the repeated stale-speed warning panel with a one-line note. No-fix is already shown in the speed card and does not need a second warning block.

## PRE-FLIGHT
- Shorten connection-mode cards to name/status plus the useful local/LAN hint.
- Collapse the first-use manual status to a single row with its existing review action; the full acknowledgement dialog and scroll-to-end requirement remain unchanged.
- Reduce checklist density and suppress redundant detail for passing checks. Failed, waiting and disconnected items retain their explanation; GNSS retains its current fix/speed detail.
- Keep scroll as a fallback for expanded QR, warning notices and short displays; the default single-device layout should expose more of the checklist without requiring an initial scroll.

## Copy tone pass (2026-12-27)

After pulling `cccce7c`, the UI copy was reviewed for machine-sounding phrasing and repeated defensive caveats. The goal was not to hide limitations, but to state each one once, in plain language.

- **Safety manual**: rewritten as six short notes in plain user language. Removed jargon such as “experimental lock-screen entry”, `ADJUST_SAME` and “synthetic control-route state”; kept the facts that matter: volume-key E-STOP depends on the phone forwarding release + second press, test it on the device, volume keys are held while active, a media card may appear with no audio, disconnect/missing acknowledgement cannot prove physical stop, reset never auto-starts, and it is not the only stop method.
- **E-STOP screens**: replaced repeated legalistic disclaimers with shorter lines. One clear statement remains that the app cannot read BLE confirmation and an APP ACK only means the command was processed. Recovery and reset copy now say plainly “控制保持停止，不会自动开始” / “Control stays stopped and will not start by itself” instead of repeating `DISARMED`.
- **OPERATION**: trimmed duplicated caveats in the recognition-paused, output-layers, wave and authority descriptions; kept the distinction between computed, sent and app-reported values in one sentence.
- **ENGINEERING**: rewrote connection/routing, model, rest-rule, output and report notes to read like explanations rather than compliance text (e.g. no “UiState snapshot”, “never bypasses safety limits”, “not a device waveform” stacking). Technical facts and field names remain accurate.
- **Battery / lock-screen notes**: shortened HyperOS freeze guidance and removed repeated “must verify per device / unlock and use the app” warnings; one practical sentence remains in each relevant panel.
- **Media card**: the synthetic volume-key MediaSession now uses localised `volumeKeyMediaTitle` / `volumeKeyMediaArtist` (`运动控制器` / `音量键急停 · 无音频`; `Motion Controller` / `Volume-key E-STOP · silent`) instead of `EMERGENCY KEY ROUTE · NO AUDIO`.
- **Not changed**: safety behaviour, state machines, default thresholds, version `1.8.1 / 261227`, diagnostic log strings, README/technical reports. The `Buttons.kt` stray garbled comment left in the working tree was also removed.

Validation: `:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease` passed — **347 tests / 53 suites, 0 failures**; `verify_apk.py` and `zipalign -c -P 16` passed for the rebuilt arm64 packages. The real device was not attached during this copy pass, so no on-device visual re-check of the new wording was performed; the layout-affecting Phase 10 changes were compiled and JVM-checked only after this pass. The saved `build/perf/phase10_copy_build.log` records the build.
