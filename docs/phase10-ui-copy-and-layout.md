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
